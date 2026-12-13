package com.nexora.ai.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.GenerationManager
import com.nexora.ai.data.StreamingMessage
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

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(val repo: ChatRepository, private val generator: GenerationManager) : ViewModel() {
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

    /** The answer being written for the open chat (generation itself lives in [GenerationManager]). */
    val streaming: StateFlow<StreamingMessage?> = kotlinx.coroutines.flow.combine(generator.active, _conversationId) { a, id ->
        a?.takeIf { it.conversationId == id }?.message
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _pending = MutableStateFlow<List<PendingAttachment>>(emptyList())
    val pending: StateFlow<List<PendingAttachment>> = _pending.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _modelsLoading = MutableStateFlow(false)
    val modelsLoading: StateFlow<Boolean> = _modelsLoading.asStateFlow()

    val isGenerating get() = generator.isRunning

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
        _conversationId.value = null
        _pending.value.forEach { p -> p.meta?.let { repo.processor.delete(it.id) } }
        _pending.value = emptyList()
    }

    fun openChat(id: Long) {
        if (id == _conversationId.value) return
        _conversationId.value = id
        viewModelScope.launch {
            repo.dao.conversation(id)?.model?.takeIf { it.isNotBlank() }?.let { m ->
                repo.settings.update { it.copy(selectedModel = m) }
            }
        }
    }

    fun deleteChat(id: Long) = viewModelScope.launch {
        if (generator.active.value?.conversationId == id) generator.stop()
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
    private fun busy(): Boolean {
        if (!isGenerating) return false
        _toast.value = "⏳ " + (generator.active.value?.message?.model?.let { com.nexora.ai.data.api.modelLabel(it) } ?: "")
        return true
    }

    fun send(text: String): Boolean {
        if (busy()) return false
        val ready = _pending.value
        if (ready.any { it.processing }) { _toast.value = "⏳"; return false }
        val atts = ready.mapNotNull { it.meta }
        if (text.isBlank() && atts.isEmpty()) return false
        val s = repo.settings.current
        if (repo.models.value.isEmpty()) refreshModels(silent = true)
        val model = s.selectedModel.ifBlank { repo.models.value.firstOrNull()?.id.orEmpty() }
        if (model.isBlank() && !s.autoMode) { _toast.value = "⚠️ No model"; refreshModels(); return false }
        _pending.value = emptyList()
        val existing = _conversationId.value
        return generator.start(prepare = {
            val cid = existing ?: repo.dao.insert(ConversationEntity(title = titleFrom(text, atts), model = model))
                .also { _conversationId.value = it }
            repo.dao.insert(
                MessageEntity(conversationId = cid, role = "user", content = text.trim(), attachments = repo.encodeAttachments(atts))
            )
            cid
        }, model = model)
    }

    /** Re-asks the last question, optionally with a different model. */
    fun regenerate(modelOverride: String? = null) {
        if (busy()) return
        val cid = _conversationId.value ?: return
        generator.start(prepare = {
            val lastUser = repo.dao.messagesOnce(cid).lastOrNull { it.role == "user" }
            lastUser?.let { repo.dao.deleteMessagesFrom(cid, it.id + 1); cid }
        }, model = modelOverride ?: repo.settings.current.selectedModel)
    }

    /** Edits a previous user message and continues the conversation from there. */
    fun editAndResend(messageId: Long, newText: String) {
        if (busy()) return
        val cid = _conversationId.value ?: return
        generator.start(prepare = {
            repo.dao.messagesOnce(cid).firstOrNull { it.id == messageId }?.let { msg ->
                repo.dao.deleteMessagesFrom(cid, messageId + 1)
                repo.dao.update(msg.copy(content = newText.trim()))
                cid
            }
        }, model = repo.settings.current.selectedModel)
    }

    fun stop() = generator.stop()

    private fun titleFrom(text: String, atts: List<AttachmentMeta>): String {
        val t = text.trim().lineSequence().firstOrNull().orEmpty()
        return when {
            t.isNotBlank() -> t.take(48)
            atts.isNotEmpty() -> "📎 " + atts.first().name.take(40)
            else -> "…"
        }
    }

}
