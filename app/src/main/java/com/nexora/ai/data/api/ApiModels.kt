package com.nexora.ai.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ModelInfo(
    val id: String,
    val name: String = id,
    val contextLength: Int? = null,
    val vision: Boolean = false,
    val video: Boolean = false,
    val free: Boolean = false,
    val reasoning: Boolean = false,
) {
    val shortName: String get() = name.substringAfter(": ").ifBlank { modelLabel(id) }
    val provider: String get() = id.substringAfter("::").substringBefore('/', "")
    /** Which configured provider serves this model ("bazaarlink" for unprefixed ids). */
    val providerKey: String get() = providerOf(id)
}

/** Model ids of extra providers are stored as "provider::model"; BazaarLink ids stay unprefixed. */
fun providerOf(id: String): String = if ("::" in id) id.substringBefore("::") else "bazaarlink"
fun rawModelId(id: String): String = id.substringAfter("::")
/** Short, human label for any model id. */
fun modelLabel(id: String): String = rawModelId(id).substringAfterLast('/').removeSuffix(":free")

/** One piece of a multimodal message, mapped to the OpenAI-compatible content array. */
sealed interface ContentPart {
    data class Text(val text: String) : ContentPart
    data class Image(val dataUrl: String) : ContentPart
}

data class ApiMessage(val role: String, val parts: List<ContentPart>) {
    constructor(role: String, text: String) : this(role, listOf(ContentPart.Text(text)))
    val hasImages get() = parts.any { it is ContentPart.Image }
}

sealed interface StreamEvent {
    data class Content(val text: String) : StreamEvent
    data class Reasoning(val text: String) : StreamEvent
    data class Usage(val promptTokens: Int, val completionTokens: Int) : StreamEvent
    /** Internal: carries a stream error across threads; never reaches callers of [LlmApi.stream]. */
    data class Failure(val error: Throwable) : StreamEvent
}

class ApiException(val code: Int, message: String, retryAfter: Int? = null) : Exception(message) {
    /** Seconds the server asked us to wait, from the Retry-After header or the error text. */
    val retryAfterSeconds: Int? = retryAfter ?: RETRY_IN.find(message.lowercase())?.groupValues?.get(1)?.toIntOrNull()

    /** The service is temporarily full or rate limited (not a personal, long-term limit). */
    val isBusy: Boolean get() {
        val m = (message ?: "").lowercase()
        return code == 503 || code == 529 || BUSY_WORDS.any { it in m } ||
            (code == 429 && DAILY_WORDS.none { it in m })
    }

    /** A personal daily/monthly quota is used up. */
    val isDailyLimit: Boolean get() {
        val m = (message ?: "").lowercase()
        return (code == 429 || code == 402 || code == 403) && DAILY_WORDS.any { it in m } && BUSY_WORDS.none { it in m }
    }

    private companion object {
        val RETRY_IN = Regex("(?:retry|try again)\\D{0,20}?(\\d{1,4})\\s*(?:s\\b|sec)")
        val BUSY_WORDS = listOf("capacity", "currently full", "overloaded", "busy", "temporarily", "try again", "retry after", "upstream")
        val DAILY_WORDS = listOf("per day", "per-day", "daily", "free-models-per-day", "rpd", "tokens per day", "monthly")
    }
}

@Serializable
internal data class ErrorBody(val error: ErrorDetail? = null, val message: String? = null)

@Serializable
internal data class ErrorDetail(val message: String? = null, val code: kotlinx.serialization.json.JsonElement? = null, @SerialName("type") val type: String? = null)
