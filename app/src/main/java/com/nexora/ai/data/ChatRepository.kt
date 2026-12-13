package com.nexora.ai.data

import android.content.Context
import com.nexora.ai.data.brain.Brain
import com.nexora.ai.data.brain.ImageGenerator
import com.nexora.ai.data.brain.ImagePlan
import com.nexora.ai.data.brain.ModelGateway
import com.nexora.ai.data.brain.Task
import com.nexora.ai.media.AttachmentKind
import com.nexora.ai.data.api.ApiException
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
import kotlinx.coroutines.flow.emitAll
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Progress signals the UI can show while an answer is being produced. */
sealed interface GenEvent {
    data class Status(val text: String) : GenEvent
    /** Another model took over; when [continuing] it carries on the partial answer instead of restarting. */
    data class Switched(val model: String, val reason: String, val continuing: Boolean = false) : GenEvent
    /** The brain decided what the message needs and which model starts. */
    data class Routed(val task: Task, val model: String) : GenEvent
    /** Every model is busy right now; the brain waits [seconds] and tries again. */
    data class Waiting(val seconds: Int, val round: Int, val maxRounds: Int) : GenEvent
    /** A generated picture, already stored as an attachment. */
    data class Image(val meta: AttachmentMeta, val plan: ImagePlan) : GenEvent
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
    val api = ModelGateway { settings.current }
    val brain = Brain()
    val images = ImageGenerator(context) { settings.current }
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
        val list = api.listAll(onlyFree)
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
            ?: brain.rank(_models.value.filter { it.vision }, Task.VISION, true, 0).firstOrNull()
    }

    /** Best available model for a quick helper job (titles, image prompts, routing). */
    fun helperModels(n: Int = 3): List<ModelInfo> = brain.rank(_models.value, Task.CHAT, false, 500).take(n)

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
        val today = "Current date: " + java.time.LocalDate.now() + "."
        val system = listOfNotNull(s.systemPrompt.takeIf { it.isNotBlank() }, today, knowledgeContext).joinToString("\n\n")
        out += ApiMessage("system", system)
        val relay = if (!target.vision && s.visionRelay) visionModel()?.takeIf { it.id != target.id } else null

        for (m in history) {
            if (m.isError) continue
            if (m.role == "assistant") {
                val generated = decodeAttachments(m.attachments).isNotEmpty()
                val text = if (generated) m.content + "\n\n[You generated an image for this request. " + m.reasoning.take(600) + "]" else m.content
                if (text.isNotBlank()) out += ApiMessage("assistant", text)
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
        return fitToContext(out, target)
    }

    /** Drops the oldest turns when the conversation would not fit the model's context window. */
    private fun fitToContext(messages: List<ApiMessage>, target: ModelInfo): List<ApiMessage> {
        fun size(m: ApiMessage) = m.parts.sumOf { p -> if (p is ContentPart.Text) p.text.length else IMAGE_CHARS }
        val budget = maxOf(12_000, (((target.contextLength ?: 32_768) - ANSWER_TOKENS) * CHARS_PER_TOKEN).toInt())
        val system = messages.first()
        val turns = messages.drop(1).toMutableList()
        var total = messages.sumOf(::size)
        var dropped = 0
        while (total > budget && turns.size > 1) {
            total -= size(turns.removeAt(0)); dropped++
        }
        while (turns.firstOrNull()?.role == "assistant") { turns.removeAt(0); dropped++ }
        if (dropped == 0) return messages
        val note = ContentPart.Text("(Note: the $dropped oldest messages of this long conversation were left out to fit your context window.)")
        return listOf(system.copy(parts = system.parts + note)) + turns
    }

    /**
     * The brain: works out what the message needs (chat, code, reasoning, vision, long documents or an
     * image), ranks every available model for it and streams the answer. If a model runs out of quota or
     * fails, even mid-answer, the next one takes over and continues where the previous one stopped.
     */
    fun generate(history: List<MessageEntity>, modelId: String, allowFallback: Boolean = settings.current.autoFallback): Flow<GenEvent> = flow {
        val s = settings.current
        val users = history.filter { it.role == "user" }
        val last = users.lastOrNull()
        val lastAtts = last?.let { decodeAttachments(it.attachments) }.orEmpty()
        val lastAssistant = history.lastOrNull { it.role == "assistant" && !it.isError }
        val needsVision = history.any { m -> m.role == "user" && decodeAttachments(m.attachments).any { it.thumbnail != null } }
        val attChars = history.flatMap { decodeAttachments(it.attachments) }
            .filter { it.kind != AttachmentKind.IMAGE && it.kind != AttachmentKind.VIDEO }.sumOf { it.sizeBytes }.toInt()
        val approxTokens = ((history.sumOf { it.content.length } + attChars) / CHARS_PER_TOKEN).toInt()

        val task = if (s.autoMode) brain.detect(
            text = last?.content.orEmpty(),
            hasVisualAttachment = lastAtts.any { it.thumbnail != null },
            attachmentChars = attChars,
            lastAnswerWasImage = lastAssistant?.let { decodeAttachments(it.attachments).isNotEmpty() } == true,
            imageGenerationOn = s.imageGeneration,
        ) else Task.CHAT

        if (task == Task.IMAGE) {
            emitAll(imageFlow(last?.content.orEmpty(), lastAssistant))
            return@flow
        }

        fun pick(): List<ModelInfo> {
            val pool = _models.value
            return when {
                s.autoMode -> brain.rank(pool, task, needsVision, approxTokens).take(MAX_CANDIDATES)
                !allowFallback -> listOf(model(modelId))
                else -> {
                    val primary = model(modelId)
                    listOf(primary) + brain.rank(pool.filter { it.id != primary.id }, task, needsVision, approxTokens).take(MAX_CANDIDATES - 1)
                }
            }.ifEmpty { listOf(model(modelId)) }
        }
        var candidates = pick()
        emit(GenEvent.Routed(task, candidates.first().id))

        // Knowledge: pick relevant skills & repository excerpts once, before trying models.
        val query = listOfNotNull(last?.content, lastAtts.joinToString(" ") { a -> a.name }.takeIf { it.isNotBlank() })
            .joinToString(" ").trim()
        val retrieval = if (query.isNotBlank()) {
            retrieveKnowledge(query, users.dropLast(1).lastOrNull()?.content.orEmpty(), helperModels(1).firstOrNull()?.id ?: candidates.first().id) { st ->
                emit(GenEvent.Status(if (st == "🧭") "🧭 …" else "📚 …"))
            }
        } else null
        retrieval?.let { emit(GenEvent.Sources(it.sources)) }

        var lastError: Throwable? = null
        val partial = StringBuilder()
        var round = 0
        var previous: String? = null
        while (true) {
        for (candidate in candidates) {
            // Within a retry round, skip models that are still resting unless nothing else is left.
            if (round > 0 && brain.health.readyAt(candidate.id) > System.currentTimeMillis() && candidate != candidates.last()) continue
            if (previous != null && previous != candidate.id) emit(GenEvent.Switched(candidate.id, lastError?.message ?: "", continuing = partial.isNotEmpty()))
            previous = candidate.id
            try {
                val messages = buildMessages(history, candidate, retrieval?.context) { emit(GenEvent.Status(it)) }
                emit(GenEvent.Status(""))
                var reconnects = 0
                while (true) {
                    try {
                        // After a dropped connection or a model switch, continue the partial answer.
                        val request = if (partial.isEmpty()) messages
                        else messages + ApiMessage("assistant", partial.toString()) + ApiMessage("user", CONTINUE_PROMPT)
                        api.stream(candidate.id, request, s.temperature).collect {
                            if (it is StreamEvent.Content) partial.append(it.text)
                            emit(GenEvent.Token(it))
                        }
                        brain.health.ok(candidate.id)
                        return@flow
                    } catch (e: java.io.IOException) {
                        if (partial.isEmpty() || ++reconnects > MAX_RECONNECTS) throw e
                        emit(GenEvent.Status("↻ $reconnects/$MAX_RECONNECTS"))
                        kotlinx.coroutines.delay(1500L * reconnects)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.net.UnknownHostException) {
                throw e // offline: every model would fail the same way
            } catch (e: Throwable) {
                lastError = e
                brain.health.failed(candidate.id, e)
            }
        }
            // Every model failed. If they are only busy (shared capacity, rate limit), wait and try again.
            val busy = (lastError as? ApiException)?.isBusy == true || lastError is java.net.SocketTimeoutException
            if (!busy || round >= MAX_WAIT_ROUNDS) break
            round++
            val waitMs = (brain.health.soonestReady(candidates.map { it.id }) - System.currentTimeMillis())
                .coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
            var left = (waitMs / 1000).toInt()
            while (left > 0) {
                emit(GenEvent.Waiting(left, round, MAX_WAIT_ROUNDS))
                val step = minOf(left, 5)
                kotlinx.coroutines.delay(step * 1000L)
                left -= step
            }
            candidates = pick()
        }
        throw lastError ?: IllegalStateException("No model available")
    }

    /** Image requests: a chat model writes the prompt, a free image service draws it. */
    private fun imageFlow(request: String, lastAssistant: MessageEntity?): Flow<GenEvent> = flow {
        emit(GenEvent.Routed(Task.IMAGE, IMAGE_MODEL))
        emit(GenEvent.Status("🎨 …"))
        val previousPrompt = lastAssistant?.takeIf { decodeAttachments(it.attachments).isNotEmpty() }
            ?.reasoning?.substringAfter(PROMPT_TAG, "")?.trim()?.takeIf { it.isNotBlank() }
        val ask = buildString {
            previousPrompt?.let { append("Previous image prompt: ").append(it).append("\n\n") }
            append("User request: ").append(request)
        }
        var raw: String? = null
        for (w in helperModels(3)) {
            raw = runCatching {
                kotlinx.coroutines.withTimeout(30_000) {
                    api.complete(w.id, listOf(ApiMessage("system", ImageGenerator.WRITER_PROMPT), ApiMessage("user", ask)), 0.7f)
                }
            }.onFailure { if (it !is kotlinx.coroutines.TimeoutCancellationException) brain.health.failed(w.id, it) }.getOrNull()
            if (!raw.isNullOrBlank()) break
        }
        val plan = images.parsePlan(raw, previousPrompt?.let { "$it, $request" } ?: request)
        emit(GenEvent.Status("🎨 " + plan.caption.ifBlank { "…" }))
        val file = images.render(plan)
        emit(GenEvent.Image(processor.importImage(file, "nexora-image-${System.currentTimeMillis() / 1000}.jpg"), plan))
    }

    /** Short title for a new chat, written by a fast model. */
    suspend fun suggestTitle(question: String, answer: String): String? {
        val prompt = "Write a short title (2-6 words) for this conversation, in the same language as the user. " +
            "Reply with the title only, no quotes or punctuation at the end.\n\nUser: ${question.take(600)}\n\nAssistant: ${answer.take(600)}"
        for (m in helperModels(2)) {
            val t = runCatching {
                kotlinx.coroutines.withTimeout(20_000) { api.complete(m.id, listOf(ApiMessage("user", prompt)), 0.3f) }
            }.getOrNull()?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.trim('"', '«', '»', '*', '#', ' ')
            if (!t.isNullOrBlank() && t.length <= 60) return t
        }
        return null
    }

    companion object {
        private const val MAX_RECONNECTS = 3
        private const val MAX_CANDIDATES = 8
        private const val MAX_WAIT_ROUNDS = 4
        private const val MIN_WAIT_MS = 10_000L
        private const val MAX_WAIT_MS = 45_000L
        private const val CHARS_PER_TOKEN = 2.6
        private const val ANSWER_TOKENS = 6_000
        private const val IMAGE_CHARS = 3_000
        const val IMAGE_MODEL = "NEXORA Image"
        const val PROMPT_TAG = "🎨 Prompt:"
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
