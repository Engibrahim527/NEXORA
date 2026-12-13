package com.nexora.ai.data.brain

import android.content.Context
import android.util.Base64
import com.nexora.ai.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** What the prompt writer decided for an image request. */
data class ImagePlan(val prompt: String, val width: Int, val height: Int, val caption: String)

/**
 * The image half of the brain. A chat model turns the user's words (any language) into a detailed
 * English prompt; the picture comes from free image services, trying the next one if a service fails.
 */
class ImageGenerator(context: Context, private val settings: () -> AppSettings) {
    private val outDir = File(context.cacheDir, "generated").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.MINUTES)
        .build()

    /** Parses the writer's JSON answer, falling back to the user's own words. */
    fun parsePlan(raw: String?, userText: String): ImagePlan {
        val obj = raw?.let { r ->
            val start = r.indexOf('{'); val end = r.lastIndexOf('}')
            if (start >= 0 && end > start) runCatching { json.parseToJsonElement(r.substring(start, end + 1)).jsonObject }.getOrNull() else null
        }
        val prompt = obj?.get("prompt")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: userText
        val (w, h) = when (obj?.get("aspect")?.jsonPrimitive?.contentOrNull) {
            "portrait" -> 768 to 1344
            "landscape" -> 1344 to 768
            else -> 1024 to 1024
        }
        val caption = obj?.get("caption")?.jsonPrimitive?.contentOrNull.orEmpty()
        return ImagePlan(prompt.take(1500), w, h, caption)
    }

    /** Produces the image file, trying each free service in turn. */
    suspend fun render(plan: ImagePlan): File = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        val seed = Random.nextInt(1, 1_000_000)
        for (model in listOf("flux", "turbo", null)) {
            runCatching { pollinations(plan, seed, model) }
                .onSuccess { return@withContext it }
                .onFailure { errors += "pollinations${model?.let { "/$it" } ?: ""}: ${it.message}" }
        }
        val geminiKey = settings().geminiKey
        if (geminiKey.isNotBlank()) {
            for (model in GEMINI_IMAGE_MODELS) {
                runCatching { gemini(plan, geminiKey, model) }
                    .onSuccess { return@withContext it }
                    .onFailure { errors += "$model: ${it.message}" }
            }
        }
        throw IllegalStateException(errors.joinToString("\n"))
    }

    private fun pollinations(plan: ImagePlan, seed: Int, model: String?): File {
        val encoded = URLEncoder.encode(plan.prompt, "UTF-8").replace("+", "%20")
        val url = buildString {
            append("https://image.pollinations.ai/prompt/").append(encoded)
            append("?width=${plan.width}&height=${plan.height}&seed=$seed&nologo=true&private=true")
            model?.let { append("&model=").append(it) }
        }
        val req = Request.Builder().url(url).header("User-Agent", "NEXORA-Android")
        settings().pollinationsKey.takeIf { it.isNotBlank() }?.let { req.header("Authorization", "Bearer $it") }
        http.newCall(req.build()).execute().use { resp ->
            val type = resp.header("Content-Type").orEmpty()
            if (!resp.isSuccessful || !type.startsWith("image/")) {
                throw IllegalStateException("HTTP ${resp.code} ${resp.body?.string()?.take(200).orEmpty()}")
            }
            return save(resp.body!!.bytes(), if (type.contains("png")) "png" else "jpg")
        }
    }

    private fun gemini(plan: ImagePlan, key: String, model: String): File {
        val body = buildJsonObject {
            putJsonArray("contents") { addJsonObject { putJsonArray("parts") { addJsonObject { put("text", plan.prompt) } } } }
            putJsonObject("generationConfig") { putJsonArray("responseModalities") { add("TEXT"); add("IMAGE") } }
        }.toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", key).post(body).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} ${text.take(200)}")
            val parts = (json.parseToJsonElement(text).jsonObject["candidates"] as? JsonArray)
                ?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts") as? JsonArray
            val data = parts?.firstNotNullOfOrNull { p ->
                ((p as? JsonObject)?.get("inlineData") ?: (p as? JsonObject)?.get("inline_data"))
                    ?.jsonObject?.get("data")?.jsonPrimitive?.contentOrNull
            } ?: throw IllegalStateException("no image in response")
            return save(Base64.decode(data, Base64.DEFAULT), "png")
        }
    }

    private fun save(bytes: ByteArray, ext: String): File {
        require(bytes.size > 1000) { "empty image" }
        outDir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        return File(outDir, "nexora_${System.currentTimeMillis()}.$ext").apply { writeBytes(bytes) }
    }

    companion object {
        private val GEMINI_IMAGE_MODELS = listOf("gemini-2.5-flash-image", "gemini-2.0-flash-preview-image-generation")

        const val WRITER_PROMPT = """You turn a user's image request (any language) into a prompt for a text-to-image model.
Reply with ONLY a JSON object, no other text:
{"prompt": "<detailed English prompt: subject, composition, setting, lighting, colours, style, camera/lens or art medium, mood; put any text that must appear in the image in quotes>",
 "aspect": "square" | "portrait" | "landscape",
 "caption": "<one short friendly sentence in the user's language describing what you are drawing>"}
Use "portrait" for phone wallpapers, posters and stories; "landscape" for banners, covers and scenery; otherwise "square".
If a previous image prompt is given and the user asks for a change, rewrite that prompt with the change applied, keeping everything else."""
    }
}
