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
    val shortName: String get() = name.substringAfter(": ").ifBlank { id.substringAfter('/') }
    val provider: String get() = id.substringBefore('/', "")
}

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
}

class ApiException(val code: Int, message: String) : Exception(message)

@Serializable
internal data class ErrorBody(val error: ErrorDetail? = null, val message: String? = null)

@Serializable
internal data class ErrorDetail(val message: String? = null, val code: kotlinx.serialization.json.JsonElement? = null, @SerialName("type") val type: String? = null)
