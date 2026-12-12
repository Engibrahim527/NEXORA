package com.nexora.ai.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.GenEvent
import com.nexora.ai.data.api.ApiException
import com.nexora.ai.data.api.StreamEvent
import com.nexora.ai.data.db.ConversationEntity
import com.nexora.ai.data.db.MessageEntity
import com.nexora.ai.media.AttachmentMeta
import com.nexora.ai.media.UnsupportedAttachmentException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PendingAttachment(
    val key: String = UUID.randomUUID().toString(),
    val name: String,
    val meta: AttachmentMeta? = null,
    val error: String? = null,
) {
    val processing get() = meta == null && error == null
}

data class StreamingMessage(
    val model: String,
    val content: String = "",
    val reasoning: String = "",
    val status: String = "",
    val switchedFrom: String? = null,
    val sources: List<com.nexora.ai.knowledge.SourceRef> = emptyList(),
    val startedAt: Long = System.currentTimeMillis(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(val repo: ChatRepository) : ViewModel() {
    val settings = repo.settings.state
    val models = repo.models

    private val _conversationId = MutableStateFlow<Long?>(null)
    val conversationId: StateFlow<Long?> = _conversationId.asStateFlow()

    val searchQuery = MutableStateFlow("")
    val draft = MutableStateFlow("")
    val conversations: StateFlow<List<ConversationEntity>> = searchQuery
        .flatMapLatest { q -> if (q.isBlank()) repo.dao.conversations() else repo.dao.search(q.trim()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<MessageEntity>> = _conversationId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repo.dao.messages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _streaming = MutableStateFlow<StreamingMessage?>(null)
    val streaming: StateFlow<StreamingMessage?> = _streaming.asStateFlow()

    private val _pending = MutableStateFlow<List<PendingAttachment>>(emptyList())
    val pending: StateFlow<List<PendingAttachment>> = _pending.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _modelsLoading = MutableStateFlow(false)
    val modelsLoading: StateFlow<Boolean> = _modelsLoading.asStateFlow()

    private var genJob: Job? = null
    val isGenerating get() = genJob?.isActive == true

    private val _update = MutableStateFlow<com.nexora.ai.data.UpdateInfo?>(null)
    val update: StateFlow<com.nexora.ai.data.UpdateInfo?> = _update.asStateFlow()
    fun dismissUpdate() { _update.value = null }

    init {
        if (repo.settings.current.isConfigured) refreshModels(silent = true)
        viewModelScope.launch { _update.value = com.nexora.ai.data.UpdateChecker.check() }
    }

    fun consumeToast() { _toast.value = null }

    fun refreshModels(silent: Boolean = false) = viewModelScope.launch {
        _modelsLoading.value = true
        repo.refreshModels().onFailure { if (!silent || repo.models.value.isEmpty()) _toast.value = "⚠️ ${it.message}" }
        _modelsLoading.value = false
    }

    fun selectModel(id: String) {
        repo.settings.update { it.copy(selectedModel = id) }
        _conversationId.value?.let { cid ->
            viewModelScope.launch { repo.dao.conversation(cid)?.let { repo.dao.update(it.copy(model = id)) } }
        }
    }

    fun newChat() {
        stop()
        _conversationId.value = null
        _pending.value.forEach { p -> p.meta?.let { repo.processor.delete(it.id) } }
        _pending.value = emptyList()
    }

    fun openChat(id: Long) {
        if (id == _conversationId.value) return
        stop()
        _conversationId.value = id
        viewModelScope.launch {
            repo.dao.conversation(id)?.model?.takeIf { it.isNotBlank() }?.let { m ->
                repo.settings.update { it.copy(selectedModel = m) }
            }
        }
    }

    fun deleteChat(id: Long) = viewModelScope.launch {
        if (_conversationId.value == id) newChat()
        repo.dao.messagesOnce(id).flatMap { repo.decodeAttachments(it.attachments) }.forEach { repo.processor.delete(it.id) }
        repo.dao.deleteMessages(id)
        repo.dao.deleteConversation(id)
    }

    fun renameChat(id: Long, title: String) = viewModelScope.launch {
        repo.dao.conversation(id)?.let { repo.dao.update(it.copy(title = title.trim().ifBlank { it.title })) }
    }

    fun togglePin(id: Long) = viewModelScope.launch {
        repo.dao.conversation(id)?.let { repo.dao.update(it.copy(pinned = !it.pinned)) }
    }

    // ---------------- attachments ----------------
    fun addAttachments(uris: List<Uri>) {
        val s = repo.settings.current
        uris.forEach { uri ->
            val p = PendingAttachment(name = uri.lastPathSegment ?: "file")
            _pending.update { it + p }
            viewModelScope.launch {
                val result = runCatching { repo.processor.process(uri, s.videoFrames, s.maxPdfPages) }
                _pending.update { list ->
                    list.map { x ->
                        if (x.key != p.key) x else result.fold(
                            { meta -> x.copy(name = meta.name, meta = meta) },
                            { e ->
                                x.copy(error = if (e is UnsupportedAttachmentException) "unsupported" else (e.message ?: "error"))
                            },
                        )
                    }
                }
                result.exceptionOrNull()?.let { _toast.value = "⚠️ ${it.message}" }
            }
        }
    }

    fun removeAttachment(key: String) {
        _pending.value.firstOrNull { it.key == key }?.meta?.let { repo.processor.delete(it.id) }
        _pending.update { list -> list.filterNot { it.key == key } }
    }

    // ---------------- sending ----------------
    fun send(text: String): Boolean {
        if (isGenerating) return false
        val ready = _pending.value
        if (ready.any { it.processing }) { _toast.value = "⏳"; return false }
        val atts = ready.mapNotNull { it.meta }
        if (text.isBlank() && atts.isEmpty()) return false
        val model = repo.settings.current.selectedModel
        if (model.isBlank()) { _toast.value = "⚠️ No model"; refreshModels(); return false }
        _pending.value = emptyList()

        genJob = viewModelScope.launch {
            val cid = _conversationId.value ?: repo.dao.insert(
                ConversationEntity(title = titleFrom(text, atts), model = model)
            ).also { _conversationId.value = it }
            repo.dao.insert(
                MessageEntity(conversationId = cid, role = "user", content = text.trim(), attachments = repo.encodeAttachments(atts))
            )
            runGeneration(cid, model)
        }
        return true
    }

    /** Re-asks the last question, optionally with a different model. */
    fun regenerate(modelOverride: String? = null) {
        if (isGenerating) return
        val cid = _conversationId.value ?: return
        genJob = viewModelScope.launch {
            val all = repo.dao.messagesOnce(cid)
            val lastUser = all.lastOrNull { it.role == "user" } ?: return@launch
            repo.dao.deleteMessagesFrom(cid, lastUser.id + 1)
            runGeneration(cid, modelOverride ?: repo.settings.current.selectedModel)
        }
    }

    /** Edits a previous user message and continues the conversation from there. */
    fun editAndResend(messageId: Long, newText: String) {
        if (isGenerating) return
        val cid = _conversationId.value ?: return
        genJob = viewModelScope.launch {
            val msg = repo.dao.messagesOnce(cid).firstOrNull { it.id == messageId } ?: return@launch
            repo.dao.deleteMessagesFrom(cid, messageId + 1)
            repo.dao.update(msg.copy(content = newText.trim()))
            runGeneration(cid, repo.settings.current.selectedModel)
        }
    }

    private suspend fun runGeneration(cid: Long, model: String) {
        val history = repo.dao.messagesOnce(cid)
        var current = StreamingMessage(model = model)
        _streaming.value = current
        var usage: StreamEvent.Usage? = null
        var error: String? = null
        try {
            repo.generate(history, model).collect { ev ->
                current = when (ev) {
                    is GenEvent.Status -> current.copy(status = ev.text)
                    is GenEvent.Sources -> current.copy(sources = ev.sources)
                    is GenEvent.Switched -> current.copy(model = ev.model, switchedFrom = current.model, content = "", reasoning = "")
                    is GenEvent.Token -> when (val t = ev.event) {
                        is StreamEvent.Content -> current.copy(content = current.content + t.text, status = "")
                        is StreamEvent.Reasoning -> current.copy(reasoning = current.reasoning + t.text)
                        is StreamEvent.Usage -> { usage = t; current }
                    }
                }
                _streaming.value = current
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Stopped by the user: keep whatever was produced.
        } catch (e: Throwable) {
            error = friendlyError(e)
        } finally {
            val final = current
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                if (final.content.isNotBlank() || final.reasoning.isNotBlank() || error != null) {
                    repo.dao.insert(
                        MessageEntity(
                            conversationId = cid,
                            role = "assistant",
                            content = if (error != null && final.content.isBlank()) error!! else final.content,
                            reasoning = final.reasoning,
                            model = final.model,
                            isError = error != null && final.content.isBlank(),
                            promptTokens = usage?.promptTokens ?: 0,
                            completionTokens = usage?.completionTokens ?: 0,
                            durationMs = System.currentTimeMillis() - final.startedAt,
                            sources = repo.encodeSources(final.sources),
                        )
                    )
                }
                repo.dao.conversation(cid)?.let { repo.dao.update(it.copy(updatedAt = System.currentTimeMillis(), model = final.model)) }
                _streaming.value = null
            }
        }
    }

    fun stop() {
        genJob?.cancel()
        genJob = null
    }

    private fun friendlyError(e: Throwable): String = when {
        e is ApiException && e.code == 401 -> "🔑 401 — API key invalid or revoked. Open Settings and paste a valid key.\n\n${e.message}"
        e is ApiException && e.code == 429 -> "⏱ 429 — Rate limit reached for free models. Wait a moment or pick another model.\n\n${e.message}"
        e is ApiException && e.code == 402 -> "💳 402 — Insufficient credits for this model. Choose a :free model.\n\n${e.message}"
        e is ApiException -> "⚠️ ${e.code}: ${e.message}"
        e is java.net.UnknownHostException -> "📡 No internet connection."
        e is java.net.SocketTimeoutException -> "⏳ The server took too long to respond. Try again."
        else -> "⚠️ ${e.message ?: e.javaClass.simpleName}"
    }

    private fun titleFrom(text: String, atts: List<AttachmentMeta>): String {
        val t = text.trim().lineSequence().firstOrNull().orEmpty()
        return when {
            t.isNotBlank() -> t.take(48)
            atts.isNotEmpty() -> "📎 " + atts.first().name.take(40)
            else -> "…"
        }
    }

    override fun onCleared() { genJob?.cancel() }
}
