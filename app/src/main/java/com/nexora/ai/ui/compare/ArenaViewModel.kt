package com.nexora.ai.ui.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.api.ApiMessage
import com.nexora.ai.data.api.StreamEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ArenaResult(
    val model: String,
    val content: String = "",
    val reasoning: String = "",
    val error: String? = null,
    val done: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val firstTokenMs: Long? = null,
    val totalMs: Long? = null,
)

/**
 * Arena: one prompt answered by several models in parallel, then optionally merged by a
 * "judge" model into a single best answer that takes the strongest points of each.
 */
class ArenaViewModel(val repo: ChatRepository, private val appContext: android.content.Context) : ViewModel() {
    val models = repo.models
    val selected = MutableStateFlow<Set<String>>(emptySet())
    val prompt = MutableStateFlow("")

    private val _results = MutableStateFlow<List<ArenaResult>>(emptyList())
    val results: StateFlow<List<ArenaResult>> = _results.asStateFlow()

    private val _synthesis = MutableStateFlow<ArenaResult?>(null)
    val synthesis: StateFlow<ArenaResult?> = _synthesis.asStateFlow()

    private val jobs = mutableListOf<Job>()
    val running get() = jobs.any { it.isActive }

    /** Default: up to 6 models so every free model gets used. */
    fun ensureDefaults() {
        if (selected.value.isEmpty()) selected.value = repo.models.value.take(6).map { it.id }.toSet()
    }

    fun toggle(id: String) = selected.update { if (id in it) it - id else it + id }
    fun selectAll() { selected.value = repo.models.value.map { it.id }.toSet() }

    fun run() {
        val q = prompt.value.trim()
        if (q.isBlank() || selected.value.isEmpty()) return
        stop()
        _synthesis.value = null
        val models = selected.value.toList()
        _results.value = models.map { ArenaResult(it) }
        keepAlive()
        jobs += viewModelScope.launch {
            // Same knowledge (skills + repo excerpts) for every model, retrieved once.
            val k = repo.retrieveKnowledge(q, "", repo.settings.current.selectedModel.ifBlank { models.first() })
            val system = listOfNotNull(repo.settings.current.systemPrompt.takeIf { it.isNotBlank() }, k?.context).joinToString("\n\n")
            val msgs = listOfNotNull(system.takeIf { it.isNotBlank() }?.let { ApiMessage("system", it) }, ApiMessage("user", q))
            models.forEach { id -> launchModel(id, msgs) }
        }
    }

    private fun launchModel(id: String, msgs: List<ApiMessage>) {
        jobs += viewModelScope.launch {
            try {
                repo.api.stream(id, msgs, repo.settings.current.temperature).collect { ev -> patch(id) { r ->
                    when (ev) {
                        is StreamEvent.Content -> r.copy(content = r.content + ev.text, firstTokenMs = r.firstTokenMs ?: (System.currentTimeMillis() - r.startedAt))
                        is StreamEvent.Reasoning -> r.copy(reasoning = r.reasoning + ev.text)
                        is StreamEvent.Usage, is StreamEvent.Failure -> r
                    }
                } }
                patch(id) { it.copy(done = true, totalMs = System.currentTimeMillis() - it.startedAt) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                patch(id) { it.copy(done = true) }
            } catch (e: Throwable) {
                patch(id) { it.copy(done = true, error = e.message ?: "error") }
            }
        }
    }

    private fun patch(id: String, f: (ArenaResult) -> ArenaResult) =
        _results.update { list -> list.map { if (it.model == id) f(it) else it } }

    /** Merges all successful answers into one superior answer using [judge]. */
    fun synthesize(judge: String) {
        val answers = _results.value.filter { it.error == null && it.content.isNotBlank() }
        if (answers.isEmpty()) return
        val q = prompt.value.trim()
        val body = buildString {
            append("Question:\n").append(q).append("\n\n")
            answers.forEachIndexed { i, r -> append("### Answer ${i + 1} (model: ${r.model})\n").append(r.content).append("\n\n") }
        }
        val msgs = listOf(
            ApiMessage(
                "system",
                "You are an expert judge. Several AI models answered the same question. Verify each answer, " +
                    "discard mistakes, combine the correct and most insightful points, and write ONE definitive, " +
                    "well-structured answer in the question's language. Finish with a short line rating which " +
                    "answer was best and why.",
            ),
            ApiMessage("user", body),
        )
        _synthesis.value = ArenaResult(judge)
        keepAlive()
        jobs += viewModelScope.launch {
            try {
                repo.api.stream(judge, msgs, 0.3f).collect { ev ->
                    if (ev is StreamEvent.Content) _synthesis.update { it?.copy(content = it.content + ev.text) }
                }
                _synthesis.update { it?.copy(done = true, totalMs = System.currentTimeMillis() - it.startedAt) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _synthesis.update { it?.copy(done = true) }
            } catch (e: Throwable) {
                _synthesis.update { it?.copy(done = true, error = e.message) }
            }
        }
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs.clear(); com.nexora.ai.service.KeepAlive.release(TAG) }

    /** Holds the foreground service until every running arena stream has finished. */
    private fun keepAlive() {
        com.nexora.ai.service.KeepAlive.acquire(appContext, TAG, "⚔️ " + prompt.value.take(40))
        viewModelScope.launch {
            kotlinx.coroutines.delay(500)
            while (jobs.any { it.isActive }) kotlinx.coroutines.delay(500)
            com.nexora.ai.service.KeepAlive.release(TAG)
        }
    }

    override fun onCleared() { stop() }

    private companion object { const val TAG = "arena" }
}
