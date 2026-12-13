package com.nexora.ai.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import com.nexora.ai.data.api.ContentPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

class UnsupportedAttachmentException(name: String) : Exception("Unsupported file: $name")

/**
 * Turns any picked Uri into model-ready parts:
 *  - images  -> one high-resolution, EXIF-corrected JPEG
 *  - video   -> evenly spaced key frames with timestamps + metadata
 *  - PDF     -> every page rendered as an image (scans, charts and tables stay readable)
 *  - DOCX/XLSX/PPTX/ODT -> extracted text with structure
 *  - text/code/CSV/JSON/... -> full text
 */
class AttachmentProcessor(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; classDiscriminator = "t" }
    private val root = File(context.filesDir, "att").apply { mkdirs() }
    private val partsSerializer = ListSerializer(StoredPart.serializer())

    fun dir(id: String) = File(root, id)

    suspend fun process(uri: Uri, videoFrames: Int, maxPdfPages: Int): AttachmentMeta = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = "file"
        var size = 0L
        resolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
            }
        }
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = resolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"

        val id = UUID.randomUUID().toString()
        val dir = dir(id).apply { mkdirs() }
        try {
            val (kind, parts, detail) = when {
                mime.startsWith("image/") -> image(uri, dir, name)
                mime.startsWith("video/") -> video(uri, dir, name, videoFrames)
                mime == "application/pdf" || ext == "pdf" -> pdf(uri, dir, name, maxPdfPages)
                ext in OFFICE -> office(uri, name, ext)
                mime.startsWith("audio/") -> audio(uri, name)
                isTextual(mime, ext) -> text(uri, name)
                else -> sniffText(uri, name)
            }
            File(dir, "parts.json").writeText(json.encodeToString(partsSerializer, parts))
            val thumb = parts.filterIsInstance<StoredPart.Image>().firstOrNull()?.let { File(dir, it.file).absolutePath }
            AttachmentMeta(id, kind, name, mime, size, thumb, detail)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    // ---------- images ----------
    /** Stores an image file produced by the app itself (e.g. a generated picture) as an attachment. */
    suspend fun importImage(file: File, name: String): AttachmentMeta = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = dir(id).apply { mkdirs() }
        try {
            val (kind, parts, detail) = image(Uri.fromFile(file), dir, name)
            File(dir, "parts.json").writeText(json.encodeToString(partsSerializer, parts))
            val thumb = parts.filterIsInstance<StoredPart.Image>().firstOrNull()?.let { File(dir, it.file).absolutePath }
            AttachmentMeta(id, kind, name, "image/jpeg", file.length(), thumb, detail)
        } catch (e: Throwable) {
            dir.deleteRecursively(); throw e
        } finally {
            file.delete()
        }
    }

    private fun image(uri: Uri, dir: File, name: String): Triple<AttachmentKind, List<StoredPart>, String> {
        val bmp = decodeSampled(uri, MAX_IMAGE_SIDE) ?: throw UnsupportedAttachmentException(name)
        val rotated = applyExif(uri, bmp)
        saveJpeg(rotated, File(dir, "img.jpg"), 90)
        val detail = "${rotated.width}×${rotated.height}"
        return Triple(
            AttachmentKind.IMAGE,
            listOf(StoredPart.Text("[Image: $name — $detail]"), StoredPart.Image("img.jpg")),
            detail,
        )
    }

    private fun decodeSampled(uri: Uri, maxSide: Int): Bitmap? {
        val r = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        return scaleDown(bmp, maxSide)
    }

    private fun applyExif(uri: Uri, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: return bmp
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
    }

    // ---------- video ----------
    private fun video(uri: Uri, dir: File, name: String, frames: Int): Triple<AttachmentKind, List<StoredPart>, String> {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) ?: "?"
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) ?: "?"
            val rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: "0"
            val hasAudio = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val fps = if (Build.VERSION.SDK_INT >= 28)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE) else null
            val location = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
            val date = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)

            // Longer videos get more frames (bounded), so nothing important is skipped.
            val count = when {
                durationMs <= 0 -> 1
                else -> (frames * (1 + durationMs / 120_000.0).coerceAtMost(2.0)).roundToInt()
                    .coerceIn(4, 48).coerceAtMost(max(1, (durationMs / 250).toInt()))
            }
            val parts = mutableListOf<StoredPart>()
            val header = buildString {
                append("[Video: $name | duration ${fmt(durationMs)} | resolution ${w}×$h")
                if (rotation != "0") append(" (rotated $rotation°)")
                fps?.let { append(" | ${it}fps") }
                append(" | audio track: ${if (hasAudio) "yes (not transcribed)" else "no"}")
                date?.let { append(" | recorded $it") }
                location?.let { append(" | location $it") }
                append(" | $count frames sampled evenly in chronological order. Analyse motion, actions, ")
                append("on-screen text, people and changes across frames as one continuous video.]")
            }
            parts += StoredPart.Text(header)
            for (i in 0 until count) {
                val tMs = if (count == 1) 0L else (durationMs * (i + 0.5) / count).toLong()
                val frame = grabFrame(mmr, tMs * 1000) ?: continue
                val file = "f%03d.jpg".format(i)
                saveJpeg(frame, File(dir, file), 82)
                parts += StoredPart.Text("Frame ${i + 1}/$count @ ${fmt(tMs)}")
                parts += StoredPart.Image(file)
            }
            if (parts.none { it is StoredPart.Image }) throw UnsupportedAttachmentException(name)
            return Triple(AttachmentKind.VIDEO, parts, "$count frames · ${fmt(durationMs)} · ${w}×$h")
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun grabFrame(mmr: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        val opt = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val bmp = if (Build.VERSION.SDK_INT >= 27) {
            mmr.getScaledFrameAtTime(timeUs, opt, MAX_FRAME_SIDE, MAX_FRAME_SIDE)
        } else mmr.getFrameAtTime(timeUs, opt)
        return bmp?.let { scaleDown(it, MAX_FRAME_SIDE) }
    }

    // ---------- PDF ----------
    private fun pdf(uri: Uri, dir: File, name: String, maxPages: Int): Triple<AttachmentKind, List<StoredPart>, String> {
        val tmp = File(context.cacheDir, "tmp_${System.nanoTime()}.pdf")
        try {
            context.contentResolver.openInputStream(uri)!!.use { input -> FileOutputStream(tmp).use { input.copyTo(it) } }
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount
                    val n = total.coerceAtMost(maxPages)
                    val parts = mutableListOf<StoredPart>(
                        StoredPart.Text("[PDF: $name | $total pages${if (n < total) ", first $n rendered" else ""}. Read every page fully, including tables, figures and small print.]")
                    )
                    for (i in 0 until n) {
                        renderer.openPage(i).use { page ->
                            val scale = PDF_WIDTH.toFloat() / page.width
                            val bmp = Bitmap.createBitmap(PDF_WIDTH, (page.height * scale).toInt().coerceAtMost(PDF_WIDTH * 2), Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val file = "p%03d.jpg".format(i)
                            saveJpeg(bmp, File(dir, file), 85)
                            parts += StoredPart.Text("Page ${i + 1}/$total")
                            parts += StoredPart.Image(file)
                        }
                    }
                    return Triple(AttachmentKind.PDF, parts, "$total pages")
                }
            }
        } finally {
            tmp.delete()
        }
    }

    // ---------- Office documents ----------
    private fun office(uri: Uri, name: String, ext: String): Triple<AttachmentKind, List<StoredPart>, String> {
        val chunks = sortedMapOf<String, String>()
        context.contentResolver.openInputStream(uri)!!.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val n = e.name
                    val wanted = when (ext) {
                        "docx" -> n == "word/document.xml" || n.startsWith("word/footnotes") || n.startsWith("word/header")
                        "pptx" -> n.startsWith("ppt/slides/slide") && n.endsWith(".xml") || n.startsWith("ppt/notesSlides/")
                        "xlsx" -> n == "xl/sharedStrings.xml" || (n.startsWith("xl/worksheets/sheet") && n.endsWith(".xml"))
                        else -> n == "content.xml" // odt / ods / odp
                    }
                    if (wanted) chunks[n] = zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        val text = when (ext) {
            "xlsx" -> xlsxText(chunks)
            else -> chunks.entries.joinToString("\n\n") { (k, v) ->
                val label = Regex("slide(\\d+)\\.xml").find(k)?.let { "--- Slide ${it.groupValues[1]} ---\n" } ?: ""
                label + xmlToText(v)
            }
        }.trim()
        if (text.isBlank()) throw UnsupportedAttachmentException(name)
        val clipped = clip(text)
        return Triple(
            AttachmentKind.DOCUMENT,
            listOf(StoredPart.Text("[Document: $name]\n$clipped")),
            "${text.length} chars",
        )
    }

    private fun xlsxText(chunks: Map<String, String>): String {
        val shared = chunks["xl/sharedStrings.xml"]?.let { xml ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                .map { m -> Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[1]).joinToString("") { unescape(it.groupValues[1]) } }
                .toList()
        }.orEmpty()
        return chunks.filterKeys { it.startsWith("xl/worksheets/") }.entries.joinToString("\n\n") { (k, xml) ->
            val sheet = k.substringAfterLast('/').removeSuffix(".xml")
            val rows = Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { row ->
                Regex("<c ([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).map { c ->
                    val attrs = c.groupValues[1]
                    val body = c.groupValues[2]
                    val v = Regex("<v>(.*?)</v>").find(body)?.groupValues?.get(1)
                        ?: Regex("<t[^>]*>(.*?)</t>").find(body)?.groupValues?.get(1) ?: ""
                    if (attrs.contains("t=\"s\"")) shared.getOrNull(v.toIntOrNull() ?: -1) ?: "" else unescape(v)
                }.joinToString(" | ")
            }.joinToString("\n")
            "--- $sheet ---\n$rows"
        }
    }

    private fun xmlToText(xml: String) = unescape(
        xml.replace(Regex("</(w:p|a:p|text:p|text:h)>"), "\n")
            .replace(Regex("<(w:tab|text:tab)/>"), "\t")
            .replace(Regex("<(w:br|text:line-break)/>"), "\n")
            .replace(Regex("</w:tc>"), " | ")
            .replace(Regex("<[^>]+>"), "")
    ).replace(Regex("\n{3,}"), "\n\n")

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    // ---------- text ----------
    private fun text(uri: Uri, name: String): Triple<AttachmentKind, List<StoredPart>, String> {
        val raw = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val text = raw.toString(Charsets.UTF_8)
        val lang = name.substringAfterLast('.', "")
        val lines = text.count { it == '\n' } + 1
        return Triple(
            AttachmentKind.TEXT,
            listOf(StoredPart.Text("[File: $name | $lines lines]\n```$lang\n${clip(text)}\n```")),
            "$lines lines",
        )
    }

    private fun sniffText(uri: Uri, name: String): Triple<AttachmentKind, List<StoredPart>, String> {
        val head = context.contentResolver.openInputStream(uri)!!.use { s -> ByteArray(4096).let { b -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
        val binary = head.count { it == 0.toByte() } > 0
        if (binary || head.isEmpty()) throw UnsupportedAttachmentException(name)
        return text(uri, name)
    }

    private fun audio(uri: Uri, name: String): Triple<AttachmentKind, List<StoredPart>, String> {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            fun m(k: Int) = mmr.extractMetadata(k)
            val d = m(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val info = listOfNotNull(
                "duration ${fmt(d)}",
                m(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { "title $it" },
                m(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { "artist $it" },
                m(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { "album $it" },
                m(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.let { "bitrate $it" },
            ).joinToString(" | ")
            return Triple(
                AttachmentKind.AUDIO,
                listOf(StoredPart.Text("[Audio file: $name | $info. The audio content itself cannot be sent to text models; only its metadata is available.]")),
                fmt(d),
            )
        } finally {
            runCatching { mmr.release() }
        }
    }

    // ---------- loading for the API ----------
    fun loadParts(meta: AttachmentMeta): List<ContentPart> {
        val dir = dir(meta.id)
        val file = File(dir, "parts.json")
        if (!file.exists()) return listOf(ContentPart.Text("[Attachment ${meta.name} is no longer available]"))
        return json.decodeFromString(partsSerializer, file.readText()).mapNotNull { p ->
            when (p) {
                is StoredPart.Text -> ContentPart.Text(p.text)
                is StoredPart.Image -> File(dir, p.file).takeIf { it.exists() }?.let {
                    ContentPart.Image("data:image/jpeg;base64," + Base64.encodeToString(it.readBytes(), Base64.NO_WRAP))
                }
            }
        }
    }

    /** Cached detailed description produced by a vision model (used for text-only models). */
    fun cachedDescription(meta: AttachmentMeta): String? =
        File(dir(meta.id), "description.txt").takeIf { it.exists() }?.readText()

    fun saveDescription(meta: AttachmentMeta, text: String) = File(dir(meta.id), "description.txt").writeText(text)

    fun delete(id: String) = dir(id).deleteRecursively()

    fun cleanup(keep: Set<String>) {
        root.listFiles()?.filter { it.isDirectory && it.name !in keep }?.forEach { it.deleteRecursively() }
    }

    // ---------- helpers ----------
    private fun scaleDown(bmp: Bitmap, maxSide: Int): Bitmap {
        val m = max(bmp.width, bmp.height)
        if (m <= maxSide) return bmp
        val s = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt(), (bmp.height * s).roundToInt(), true)
    }

    private fun saveJpeg(bmp: Bitmap, file: File, quality: Int) =
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }

    private fun clip(text: String) = if (text.length <= MAX_TEXT) text
    else text.take(MAX_TEXT) + "\n\n[... truncated, ${text.length - MAX_TEXT} more characters]"

    private fun isTextual(mime: String, ext: String) =
        mime.startsWith("text/") || ext in TEXT_EXT ||
            mime in setOf("application/json", "application/xml", "application/javascript", "application/x-sh", "application/sql")

    companion object {
        private const val MAX_IMAGE_SIDE = 2048
        private const val MAX_FRAME_SIDE = 896
        private const val PDF_WIDTH = 1400
        private const val MAX_TEXT = 200_000
        private val OFFICE = setOf("docx", "pptx", "xlsx", "odt", "ods", "odp")
        private val TEXT_EXT = setOf(
            "txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "css", "js", "ts", "tsx", "jsx",
            "kt", "kts", "java", "py", "rb", "go", "rs", "c", "h", "cpp", "hpp", "cs", "swift", "dart", "php",
            "sh", "bat", "ps1", "yml", "yaml", "toml", "ini", "cfg", "conf", "sql", "log", "srt", "vtt", "tex",
            "gradle", "properties", "r", "m", "lua", "pl", "scala", "vue", "svelte", "ipynb", "env", "gitignore",
        )

        fun fmt(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
        }
    }
}
