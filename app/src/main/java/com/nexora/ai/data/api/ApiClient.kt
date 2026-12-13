package com.nexora.ai.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

/** OpenAI-compatible client (works with BazaarLink, OpenRouter and similar gateways). */
class ApiClient(
    private val baseUrl: () -> String,
    private val apiKey: () -> String,
) : LlmApi {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(5, TimeUnit.MINUTES)
        .retryOnConnectionFailure(true)
        .build()

    private fun request(path: String) = Request.Builder()
        .url(baseUrl().trimEnd('/') + path)
        .header("Authorization", "Bearer ${apiKey()}")
        .header("HTTP-Referer", "https://github.com/Engibrahim527/NEXORA")
        .header("X-Title", "NEXORA")

    suspend fun listModels(): List<ModelInfo> = withContext(Dispatchers.IO) {
        http.newCall(request("/models").get().build()).execute().use { resp ->
            ensureOk(resp)
            val root = json.parseToJsonElement(resp.body!!.string())
            val arr = (root as? JsonObject)?.get("data")?.jsonArray ?: (root as? JsonArray) ?: JsonArray(emptyList())
            arr.mapNotNull { el -> (el as? JsonObject)?.let(::parseModel) }
        }
    }

    private fun parseModel(o: JsonObject): ModelInfo? {
        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val name = o["name"]?.jsonPrimitive?.contentOrNull ?: id
        val ctx = (o["context_length"] ?: o["context_window"])?.jsonPrimitive?.intOrNull
            ?: (o["top_provider"] as? JsonObject)?.get("context_length")?.jsonPrimitive?.intOrNull
        val arch = o["architecture"] as? JsonObject
        val inputs = (arch?.get("input_modalities") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val modality = arch?.get("modality")?.jsonPrimitive?.contentOrNull.orEmpty()
        val lower = id.lowercase()
        val vision = "image" in inputs || modality.substringBefore("->").contains("image") ||
            VISION_HINTS.any { lower.contains(it) }
        val video = "video" in inputs || modality.substringBefore("->").contains("video")
        val pricing = o["pricing"] as? JsonObject
        val zeroPrice = pricing != null && listOf("prompt", "completion").all {
            pricing[it]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() == 0.0
        }
        val free = lower.endsWith(":free") || zeroPrice
        val params = (o["supported_parameters"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val reasoning = "reasoning" in params || REASONING_HINTS.any { lower.contains(it) }
        return ModelInfo(id, name, ctx, vision, video, free, reasoning)
    }

    private fun buildBody(model: String, messages: List<ApiMessage>, temperature: Float, stream: Boolean) =
        buildJsonObject {
            put("model", model)
            put("stream", stream)
            put("temperature", temperature)
            putJsonArray("messages") {
                messages.forEach { m ->
                    addJsonObject {
                        put("role", m.role)
                        if (!m.hasImages) {
                            put("content", m.parts.joinToString("\n\n") { (it as ContentPart.Text).text })
                        } else {
                            putJsonArray("content") {
                                m.parts.forEach { p ->
                                    addJsonObject {
                                        when (p) {
                                            is ContentPart.Text -> { put("type", "text"); put("text", p.text) }
                                            is ContentPart.Image -> {
                                                put("type", "image_url")
                                                putJsonObject("image_url") { put("url", p.dataUrl); put("detail", "high") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (stream) putJsonObject("stream_options") { put("include_usage", true) }
        }.toString().toRequestBody(JSON)

    /** Streams tokens as they arrive. Cancelling the collector cancels the HTTP call. */
    override fun stream(model: String, messages: List<ApiMessage>, temperature: Float): Flow<StreamEvent> = flow {
        val call = http.newCall(
            request("/chat/completions").header("Accept", "text/event-stream")
                .post(buildBody(model, messages, temperature, true)).build()
        )
        currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        // Failures travel as a value through the IO hop and are re-thrown on the collector's side, so an
        // error never cancels text that was already received (see the transform below).
        try { call.execute().use { resp ->
            ensureOk(resp)
            val contentType = resp.header("Content-Type").orEmpty()
            val source = resp.body!!.source()
            if (!contentType.contains("event-stream")) {
                // Gateway ignored stream=true: treat as a normal response.
                emitAll(parseCompletion(source.readUtf8()))
                return@use
            }
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                if (data.isEmpty()) continue
                val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                (obj["error"] as? JsonObject)?.let { err ->
                    val code = (err["code"] as? JsonPrimitive)?.intOrNull ?: 500
                    throw ApiException(code, err["message"]?.jsonPrimitive?.contentOrNull ?: err.toString())
                }
                val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                val delta = choice?.get("delta") as? JsonObject
                if (delta != null) {
                    val reasoning = (delta["reasoning"] ?: delta["reasoning_content"])
                    (reasoning as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                        ?.let { emit(StreamEvent.Reasoning(it)) }
                    (delta["content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                        ?.let { emit(StreamEvent.Content(it)) }
                }
                usageOf(obj)?.let { emit(it) }
            }
        } } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            emit(StreamEvent.Failure(e))
        }
    }.flowOn(Dispatchers.IO).transform { if (it is StreamEvent.Failure) throw it.error else emit(it) }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<StreamEvent>.emitAll(events: List<StreamEvent>) =
        events.forEach { emit(it) }

    private fun parseCompletion(body: String): List<StreamEvent> {
        val obj = json.parseToJsonElement(body).jsonObject
        val msg = ((obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        val out = mutableListOf<StreamEvent>()
        ((msg?.get("reasoning") ?: msg?.get("reasoning_content")) as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }?.let { out += StreamEvent.Reasoning(it) }
        (msg?.get("content") as? JsonPrimitive)?.contentOrNull?.let { out += StreamEvent.Content(it) }
        usageOf(obj)?.let { out += it }
        return out
    }

    private fun usageOf(obj: JsonObject): StreamEvent.Usage? {
        val u = obj["usage"] as? JsonObject ?: return null
        return StreamEvent.Usage(
            u["prompt_tokens"]?.jsonPrimitive?.intOrNull ?: 0,
            u["completion_tokens"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    /** Non-streaming call returning the full answer text. */
    override suspend fun complete(model: String, messages: List<ApiMessage>, temperature: Float): String =
        withContext(Dispatchers.IO) {
            http.newCall(request("/chat/completions").post(buildBody(model, messages, temperature, false)).build())
                .execute().use { resp ->
                    ensureOk(resp)
                    parseCompletion(resp.body!!.string()).filterIsInstance<StreamEvent.Content>()
                        .joinToString("") { it.text }
                }
        }

    private fun ensureOk(resp: Response) {
        if (resp.isSuccessful) return
        val raw = resp.body?.string().orEmpty()
        val parsed = runCatching { json.decodeFromString(ErrorBody.serializer(), raw) }.getOrNull()
        val msg = parsed?.error?.message ?: parsed?.message ?: raw.take(400).ifBlank { resp.message }
        throw ApiException(resp.code, msg, resp.header("Retry-After")?.trim()?.toIntOrNull())
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val VISION_HINTS = listOf(
            "vision", "-vl", "vl-", "llava", "pixtral", "gemma-3", "gemma3", "llama-4", "llama-3.2-11b",
            "llama-3.2-90b", "gpt-4o", "gemini", "claude-3", "claude-4", "kimi-vl", "glm-4.5v", "qvq", "omni",
        )
        private val REASONING_HINTS = listOf("r1", "qwq", "thinking", "reason", "qwen3", "deepseek-v3.1")
    }
}
