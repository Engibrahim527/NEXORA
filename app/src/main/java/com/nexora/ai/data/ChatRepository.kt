package com.nexora.ai.data

import android.content.Context
import com.nexora.ai.data.api.ApiClient
import com.nexora.ai.data.api.ApiMessage
import com.nexora.ai.data.api.ContentPart
import com.nexora.ai.data.api.ModelInfo
import com.nexora.ai.data.api.StreamEvent
import com.nexora.ai.data.db.ChatDao
import com.nexora.ai.data.db.MessageEntity
import com.nexora.ai.data.db.KnowledgeDao
import com.nexora.ai.knowledge.KnowledgeEngine
import com.nexora.ai.knowledge.Retrieval
import com.nexora.ai.knowledge.SourceRef
import com.nexora.ai.media.AttachmentMeta
import com.nexora.ai.media.AttachmentProcessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Progress signals the UI can show while an answer is being produced. */
sealed interface GenEvent {
    data class Status(val text: String) : GenEvent
    data class Switched(val model: String, val reason: String) : GenEvent
    data class Token(val event: StreamEvent) : GenEvent
    data class Sources(val sources: List<SourceRef>) : GenEvent
}

class ChatRepository(
    context: Context,
    val settings: SettingsStore,
    val dao: ChatDao,
    val processor: AttachmentProcessor,
    val knowledgeDao: KnowledgeDao,
) {
    val api = ApiClient({ settings.current.baseUrl }, { settings.current.apiKey })
    val knowledge = KnowledgeEngine(knowledgeDao, api)
    private val sourceList = ListSerializer(SourceRef.serializer())

    fun encodeSources(list: List<SourceRef>): String = json.encodeToString(sourceList, list)
    fun decodeSources(raw: String): List<SourceRef> =
        runCatching { json.decodeFromString(sourceList, raw) }.getOrDefault(emptyList())

    /** Retrieves relevant skills/repo excerpts for [query]; null when nothing applies or knowledge is off. */
    suspend fun retrieveKnowledge(query: String, previous: String, model: String, onStatus: suspend (String) -> Unit = {}): Retrieval? {
        val s = settings.current
        if (!s.knowledgeEnabled || !knowledge.hasKnowledge()) return null
        return runCatching {
            knowledge.retrieve(query, previous, model.takeIf { s.smartRouting }, s.knowledgeBudget, onStatus)
        }.getOrNull()
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheFile = File(context.filesDir, "models.json")
    private val metaList = ListSerializer(AttachmentMeta.serializer())

    private val _models = MutableStateFlow(loadCachedModels())
    val models: StateFlow<List<ModelInfo>> = _models.asStateFlow()

    private fun loadCachedModels(): List<ModelInfo> = runCatching {
        json.decodeFromString(ListSerializer(ModelInfo.serializer()), cacheFile.readText())
    }.getOrDefault(emptyList())

    /** Fetches the catalogue. Free models come first, vision-capable ones are flagged. */
    suspend fun refreshModels(onlyFree: Boolean = true): Result<List<ModelInfo>> = runCatching {
        val all = api.listModels()
        val free = all.filter { it.free }
        val list = (if (onlyFree && free.isNotEmpty()) free else all)
            .sortedWith(compareByDescending<ModelInfo> { it.vision }.thenBy { it.id })
        cacheFile.writeText(json.encodeToString(ListSerializer(ModelInfo.serializer()), list))
        _models.value = list
        val s = settings.current
        if (s.selectedModel.isBlank() || list.none { it.id == s.selectedModel }) {
            list.firstOrNull()?.let { m -> settings.update { it.copy(selectedModel = m.id) } }
        }
        list
    }

    fun model(id: String): ModelInfo = _models.value.firstOrNull { it.id == id } ?: ModelInfo(id)

    fun visionModel(): ModelInfo? {
        val s = settings.current
        return _models.value.firstOrNull { it.id == s.visionModel && it.vision }
            ?: _models.value.firstOrNull { it.vision }
    }

    fun decodeAttachments(raw: String): List<AttachmentMeta> =
        runCatching { json.decodeFromString(metaList, raw) }.getOrDefault(emptyList())

    fun encodeAttachments(list: List<AttachmentMeta>): String = json.encodeToString(metaList, list)

    /**
     * Builds the API payload for [history]. If [target] cannot see images, every attachment with images is
     * first described in exhaustive detail by a vision model ("vision relay"), and the description is cached.
     */
    private suspend fun buildMessages(
        history: List<MessageEntity>,
        target: ModelInfo,
        knowledgeContext: String?,
        onStatus: suspend (String) -> Unit,
    ): List<ApiMessage> {
        val s = settings.current
        val out = mutableListOf<ApiMessage>()
        val system = listOfNotNull(s.systemPrompt.takeIf { it.isNotBlank() }, knowledgeContext).joinToString("\n\n")
        if (system.isNotBlank()) out += ApiMessage("system", system)
        val relay = if (!target.vision && s.visionRelay) visionModel()?.takeIf { it.id != target.id } else null

        for (m in history) {
            if (m.isError) continue
            if (m.role == "assistant") {
                if (m.content.isNotBlank()) out += ApiMessage("assistant", m.content)
                continue
            }
            val parts = mutableListOf<ContentPart>()
            for (att in decodeAttachments(m.attachments)) {
                val loaded = processor.loadParts(att)
                val hasImages = loaded.any { it is ContentPart.Image }
                when {
                    !hasImages || target.vision -> parts += loaded
                    relay != null -> {
                        val desc = processor.cachedDescription(att) ?: run {
                            onStatus("👁 ${att.name} → ${relay.shortName}")
                            val d = api.complete(
                                relay.id,
                                listOf(
                                    ApiMessage("system", DESCRIBE_PROMPT),
                                    ApiMessage("user", loaded + ContentPart.Text("Describe this ${att.kind.name.lowercase()} now.")),
                                ),
                            )
                            processor.saveDescription(att, d); d
                        }
                        parts += ContentPart.Text("[Attachment \"${att.name}\" — detailed analysis by vision model ${relay.id}]\n$desc")
                    }
                    else -> parts += loaded.filterIsInstance<ContentPart.Text>() +
                        ContentPart.Text("[Note: images of ${att.name} omitted — no vision model available]")
                }
            }
            if (m.content.isNotBlank()) parts += ContentPart.Text(m.content)
            if (parts.isNotEmpty()) out += ApiMessage("user", parts)
        }
        return out
    }

    /**
     * Streams an answer. When [allowFallback] is on and the model fails before producing any text
     * (rate limit, outage, unsupported input), the next suitable free model takes over automatically.
     */
    fun generate(history: List<MessageEntity>, modelId: String, allowFallback: Boolean = settings.current.autoFallback): Flow<GenEvent> = flow {
        val needsVision = history.any { m -> decodeAttachments(m.attachments).any { it.thumbnail != null } }
        val primary = model(modelId)
        val candidates = buildList {
            add(primary)
            if (allowFallback) {
                val rest = _models.value.filter { it.id != primary.id }
                addAll(rest.filter { !needsVision || it.vision } + rest.filter { needsVision && !it.vision })
            }
        }.take(if (allowFallback) 4 else 1)

        // Knowledge: pick relevant skills & repository excerpts once, before trying models.
        val users = history.filter { it.role == "user" }
        val last = users.lastOrNull()
        val query = listOfNotNull(last?.content, last?.let { decodeAttachments(it.attachments).joinToString(" ") { a -> a.name } })
            .joinToString(" ").trim()
        val retrieval = if (query.isNotBlank()) {
            retrieveKnowledge(query, users.dropLast(1).lastOrNull()?.content.orEmpty(), primary.id) { st ->
                emit(GenEvent.Status(if (st == "🧭") "🧭 …" else "📚 …"))
            }
        } else null
        retrieval?.let { emit(GenEvent.Sources(it.sources)) }

        var lastError: Throwable? = null
        for ((index, candidate) in candidates.withIndex()) {
            if (index > 0) emit(GenEvent.Switched(candidate.id, lastError?.message ?: ""))
            var produced = false
            try {
                val messages = buildMessages(history, candidate, retrieval?.context) { emit(GenEvent.Status(it)) }
                emit(GenEvent.Status(""))
                val partial = StringBuilder()
                var reconnects = 0
                while (true) {
                    try {
                        // After a dropped connection, ask the same model to continue its own partial answer.
                        val request = if (partial.isEmpty()) messages
                        else messages + ApiMessage("assistant", partial.toString()) + ApiMessage("user", CONTINUE_PROMPT)
                        api.stream(candidate.id, request, settings.current.temperature).collect {
                            if (it is StreamEvent.Content) partial.append(it.text)
                            if (it is StreamEvent.Content || it is StreamEvent.Reasoning) produced = true
                            emit(GenEvent.Token(it))
                        }
                        return@flow
                    } catch (e: java.io.IOException) {
                        if (e is kotlinx.coroutines.CancellationException || !produced || ++reconnects > MAX_RECONNECTS) throw e
                        emit(GenEvent.Status("↻ $reconnects/$MAX_RECONNECTS"))
                        kotlinx.coroutines.delay(1500L * reconnects)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (produced) throw e // partial answer: don't silently restart with another model
            }
        }
        throw lastError ?: IllegalStateException("No model available")
    }

    companion object {
        private const val MAX_RECONNECTS = 3
        const val CONTINUE_PROMPT =
            "The connection dropped. Continue your previous answer exactly where it stopped, without repeating " +
                "anything already written and without any preamble."
        const val DESCRIBE_PROMPT =
            "You are a meticulous visual analyst. Describe the attached content so completely that someone who " +
                "cannot see it could answer ANY question about it. Transcribe ALL visible text verbatim (keep the " +
                "original language), every number, table (as Markdown), chart values and axes, UI elements, " +
                "people (appearance, expressions, actions), objects, colours, positions, brand names and setting. " +
                "For video frames, go frame by frame with timestamps, then summarise the events, motion and " +
                "changes over time. For document pages, reproduce the content page by page. Do not omit details."
    }
}
