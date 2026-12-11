package com.nexora.ai.media

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class AttachmentKind { IMAGE, VIDEO, PDF, DOCUMENT, TEXT, AUDIO }

/** Lightweight description stored in the database; processed parts live under filesDir/att/<id>/. */
@Serializable
data class AttachmentMeta(
    val id: String,
    val kind: AttachmentKind,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val thumbnail: String? = null,
    /** Human readable detail, e.g. "16 frames · 01:23 · 1920×1080". */
    val detail: String = "",
)

/** Model-ready pieces of an attachment, persisted as parts.json. */
@Serializable
sealed interface StoredPart {
    @Serializable @SerialName("text") data class Text(val text: String) : StoredPart
    /** [file] is relative to the attachment folder. */
    @Serializable @SerialName("image") data class Image(val file: String) : StoredPart
}
