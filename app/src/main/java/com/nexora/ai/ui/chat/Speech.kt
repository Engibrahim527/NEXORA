package com.nexora.ai.ui.chat

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Reads answers aloud with the phone's own (free, offline-capable) text-to-speech engine. */
object Speech {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val _speaking = MutableStateFlow<String?>(null)
    /** The message currently being read, so its button can show "stop". */
    val speakingText: StateFlow<String?> = _speaking.asStateFlow()

    fun speak(context: Context, text: String) {
        stop()
        _speaking.value = text
        val engine = tts
        if (engine != null && ready) { queue(engine, text); return }
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            val t = tts
            if (ready && t != null) {
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) { if (id == LAST) _speaking.value = null }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { _speaking.value = null }
                })
                _speaking.value?.let { queue(t, it) }
            } else _speaking.value = null
        }
    }

    fun stop() {
        tts?.stop()
        _speaking.value = null
    }

    private fun queue(engine: TextToSpeech, text: String) {
        val clean = plain(text)
        engine.language = if (clean.any { it in '؀'..'ۿ' }) Locale("ar") else Locale.getDefault()
        val chunks = chunk(clean, 3000)
        chunks.forEachIndexed { i, c ->
            engine.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == chunks.lastIndex) LAST else "p$i")
        }
        if (chunks.isEmpty()) _speaking.value = null
    }

    /** Strips Markdown and code so the voice reads prose only. */
    private fun plain(md: String): String = md
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("`([^`]*)`"), "$1")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^\\s{0,3}(#{1,6}|[-*+>]|\\d+\\.)\\s+"), "")
        .replace(Regex("[*_~|]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun chunk(text: String, max: Int): List<String> {
        if (text.isBlank()) return emptyList()
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        text.split(Regex("(?<=[.!?؟。\\n])\\s+")).forEach { sentence ->
            if (sb.length + sentence.length > max && sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
            sb.append(sentence.take(max)).append(' ')
        }
        if (sb.isNotBlank()) out += sb.toString()
        return out
    }

    private const val LAST = "last"
}
