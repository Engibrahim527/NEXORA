package com.nexora.ai.data

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.nexora.ai.R
import com.nexora.ai.data.api.ApiException
import com.nexora.ai.data.api.StreamEvent
import com.nexora.ai.data.db.MessageEntity
import com.nexora.ai.knowledge.SourceRef
import com.nexora.ai.service.GenerationService
import com.nexora.ai.service.KeepAlive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StreamingMessage(
    val model: String,
    val content: String = "",
    val reasoning: String = "",
    val status: String = "",
    val switchedFrom: String? = null,
    val sources: List<SourceRef> = emptyList(),
    val images: List<com.nexora.ai.media.AttachmentMeta> = emptyList(),
    val task: com.nexora.ai.data.brain.Task? = null,
    val startedAt: Long = System.currentTimeMillis(),
)

data class ActiveGeneration(val conversationId: Long, val message: StreamingMessage)

/**
 * Runs answers in the application scope (not tied to any screen) and holds a foreground service
 * while working, so generation keeps going when the user leaves the app or switches chats.
 */
class GenerationManager(
    private val context: Context,
    private val repo: ChatRepository,
    private val scope: CoroutineScope,
) {
    private val _active = MutableStateFlow<ActiveGeneration?>(null)
    val active: StateFlow<ActiveGeneration?> = _active.asStateFlow()
    private var job: Job? = null

    val isRunning get() = job?.isActive == true

    /** Runs [prepare] (e.g. saving the user message) and then generates. Returns false if busy. */
    fun start(prepare: suspend () -> Long?, model: String): Boolean {
        if (isRunning) return false
        KeepAlive.acquire(context, TAG, context.getString(R.string.generating))
        job = scope.launch(Dispatchers.Main.immediate) {
            try {
                val cid = prepare() ?: return@launch
                run(cid, model)
            } finally {
                KeepAlive.release(TAG)
            }
        }
        return true
    }

    fun stop() { job?.cancel(); job = null }

    private suspend fun run(cid: Long, model: String) {
        val history = repo.dao.messagesOnce(cid)
        var current = StreamingMessage(model = model)
        _active.value = ActiveGeneration(cid, current)
        var usage: StreamEvent.Usage? = null
        var error: String? = null
        try {
            repo.generate(history, model).collect { ev ->
                current = when (ev) {
                    is GenEvent.Status -> current.copy(status = ev.text)
                    is GenEvent.Sources -> current.copy(sources = ev.sources)
                    is GenEvent.Routed -> current.copy(model = ev.model, task = ev.task)
                    is GenEvent.Switched -> if (ev.continuing) current.copy(model = ev.model, switchedFrom = current.model)
                        else current.copy(model = ev.model, switchedFrom = current.model, content = "", reasoning = "")
                    is GenEvent.Image -> current.copy(
                        images = current.images + ev.meta, status = "",
                        content = ev.plan.caption.ifBlank { "🎨" },
                        reasoning = ChatRepository.PROMPT_TAG + " " + ev.plan.prompt,
                    )
                    is GenEvent.Token -> when (val t = ev.event) {
                        is StreamEvent.Content -> current.copy(content = current.content + t.text, status = "")
                        is StreamEvent.Reasoning -> current.copy(reasoning = current.reasoning + t.text)
                        is StreamEvent.Usage -> { usage = t; current }
                        is StreamEvent.Failure -> current
                    }
                }
                _active.value = ActiveGeneration(cid, current)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Stopped by the user: keep whatever was produced.
        } catch (e: Throwable) {
            error = friendlyError(e)
        } finally {
            val final = current
            withContext(NonCancellable) {
                val failed = error != null && final.content.isBlank()
                val firstAnswer = repo.dao.messagesOnce(cid).count { it.role == "assistant" } == 0
                if (final.content.isNotBlank() || final.reasoning.isNotBlank() || error != null) {
                    repo.dao.insert(
                        MessageEntity(
                            conversationId = cid,
                            role = "assistant",
                            content = if (failed) error!! else final.content,
                            reasoning = final.reasoning,
                            model = final.model,
                            isError = failed,
                            promptTokens = usage?.promptTokens ?: 0,
                            completionTokens = usage?.completionTokens ?: 0,
                            durationMs = System.currentTimeMillis() - final.startedAt,
                            sources = repo.encodeSources(final.sources),
                            attachments = repo.encodeAttachments(final.images),
                        )
                    )
                }
                if (firstAnswer && !failed && final.content.isNotBlank()) {
                    val question = history.lastOrNull { it.role == "user" }?.content.orEmpty()
                    scope.launch {
                        repo.suggestTitle(question.ifBlank { final.content }, final.content)?.let { t ->
                            repo.dao.conversation(cid)?.let { repo.dao.update(it.copy(title = t)) }
                        }
                    }
                }
                val conv = repo.dao.conversation(cid)
                conv?.let { repo.dao.update(it.copy(updatedAt = System.currentTimeMillis(), model = final.model)) }
                _active.value = null
                if (!appInForeground() && (final.content.isNotBlank() || failed)) {
                    GenerationService.notifyDone(
                        context, cid.toInt(),
                        if (failed) context.getString(R.string.notif_failed) else (conv?.title ?: context.getString(R.string.notif_ready)),
                        (if (failed) error!! else final.content).take(300),
                    )
                }
            }
        }
    }

    private fun appInForeground() =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private fun friendlyError(e: Throwable): String = when {
        e is ApiException && e.code == 401 -> "🔑 401 — API key invalid or revoked. Open Settings and paste a valid key.\n\n${e.message}"
        e is ApiException && e.code == 429 -> "⏱ 429 — All available free models are at their limit right now. Wait a few minutes, or add another free provider key in Settings.\n\n${e.message}"
        e is ApiException && e.code == 402 -> "💳 402 — Insufficient credits for this model. Choose a :free model.\n\n${e.message}"
        e is ApiException -> "⚠️ ${e.code}: ${e.message}"
        e is java.net.UnknownHostException -> "📡 No internet connection."
        e is java.net.SocketTimeoutException -> "⏳ The server took too long to respond. Try again."
        e is java.io.IOException -> "📡 ${context.getString(R.string.connection_lost)}\n\n(${e.message})"
        else -> "⚠️ ${e.message ?: e.javaClass.simpleName}"
    }

    companion object { private const val TAG = "chat" }
}
