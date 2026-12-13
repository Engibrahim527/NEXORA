package com.nexora.ai.data.brain

import com.nexora.ai.data.api.ApiException
import com.nexora.ai.data.api.ModelInfo
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/** What a message is asking for; decides which kind of model should handle it. */
enum class Task { CHAT, CODE, REASONING, VISION, LONG, IMAGE }

/**
 * The routing half of the brain: reads the request, ranks every available model for it and keeps
 * track of models that ran out of quota, so the next best one takes over automatically.
 */
class Brain {
    val health = ModelHealth()

    // ------------------------------------------------------------------ task detection

    fun detect(
        text: String,
        hasVisualAttachment: Boolean,
        attachmentChars: Int,
        lastAnswerWasImage: Boolean,
        imageGenerationOn: Boolean,
    ): Task {
        val t = text.lowercase().trim()
        if (imageGenerationOn && wantsImage(t, hasVisualAttachment, lastAnswerWasImage)) return Task.IMAGE
        if (hasVisualAttachment) return Task.VISION
        if (attachmentChars > 60_000 || t.length > 20_000) return Task.LONG
        if (CODE.containsMatchIn(t) || t.contains("```")) return Task.CODE
        if (REASON.containsMatchIn(t)) return Task.REASONING
        return Task.CHAT
    }

    fun wantsImage(t: String, hasVisualAttachment: Boolean, lastAnswerWasImage: Boolean): Boolean {
        if (NOT_IMAGE.containsMatchIn(t)) return false
        if (IMAGE_DIRECT.containsMatchIn(t)) return true
        // "make it at night" right after an image: treat as an edit of that image.
        if (lastAnswerWasImage && !hasVisualAttachment && t.length < 200 && IMAGE_EDIT.containsMatchIn(t)) return true
        return false
    }

    // ------------------------------------------------------------------ ranking

    /** Best models first. Models resting after a quota error go last, in case nothing else works. */
    fun rank(models: List<ModelInfo>, task: Task, needsVision: Boolean, approxTokens: Int): List<ModelInfo> {
        val now = System.currentTimeMillis()
        val (ready, resting) = models.partition { health.readyAt(it.id) <= now }
        val scored = ready.sortedByDescending { score(it, task, needsVision, approxTokens) }
        return scored + resting.sortedBy { health.readyAt(it.id) }
    }

    fun score(m: ModelInfo, task: Task, needsVision: Boolean, approxTokens: Int): Double {
        val id = m.id.lowercase()
        var s = quality(id)
        when (task) {
            Task.CODE -> if (CODER.containsMatchIn(id)) s += 12
            Task.REASONING -> if (m.reasoning || THINKER.containsMatchIn(id)) s += 12
            Task.LONG -> s += when {
                (m.contextLength ?: 0) >= 500_000 || id.contains("gemini") -> 15
                (m.contextLength ?: 0) >= 128_000 -> 8
                else -> -10
            }
            Task.CHAT -> if (FAST.containsMatchIn(id)) s += 4
            else -> Unit
        }
        if (needsVision) s += if (m.vision) 30 else -40
        val ctx = m.contextLength
        if (ctx != null && approxTokens > ctx * 0.8) s -= 50
        s -= health.failures(m.id) * 8
        return s
    }

    /** Rough capability prior from the model's family and size. */
    private fun quality(id: String): Double {
        QUALITY.firstOrNull { it.first.containsMatchIn(id) }?.let { return it.second }
        val size = SIZE.find(id)?.groupValues?.get(1)?.toDoubleOrNull()
        return if (size != null) 40 + minOf(40.0, ln(size) / ln(2.0) * 6) else 60.0
    }

    companion object {
        private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

        private val QUALITY: List<Pair<Regex, Double>> = listOf(
            r("distill") to 72.0,
            r("gemini-3.*pro|gemini-2\\.5-pro") to 95.0,
            r("gemini-3") to 91.0,
            r("deepseek-(r1|v3|chat|reasoner)|deepseek-v4") to 89.0,
            r("kimi-k2|qwen3.*(235b|480b|max)|qwen3-coder(?!.*30b)") to 88.0,
            r("glm-4\\.[5-9]|glm-[5-9]") to 87.0,
            r("gpt-oss-120b") to 86.0,
            r("gemini-2\\.5-flash(?!-lite)") to 85.0,
            r("llama-4-maverick|grok") to 81.0,
            r("mistral-(large|medium)|qwen3.*(32b|30b)|minimax") to 79.0,
            r("llama-3\\.3-70b|gemini-2\\.0-flash(?!-lite)|qwq") to 76.0,
            r("llama-4-scout|gemini-.*flash-lite") to 73.0,
            r("gpt-oss-20b|gemma-3-27b|gemma-3n") to 70.0,
            r("mistral-small|qwen3.*(14b|8b)") to 66.0,
            r("llama-3\\.1-8b|gemma-3-(4b|1b)|llama-3\\.2-(1b|3b)") to 48.0,
        )
        private val SIZE = r("(\\d{1,4})b\\b")
        private val CODER = r("coder|codestral|devstral|kimi|glm|gpt-oss|deepseek|qwen3")
        private val THINKER = r("r1|thinking|reason|qwq|gpt-oss|gemini-2\\.5|gemini-3|deepseek")
        private val FAST = r("flash|groq::|8b|scout|mini")

        private val CODE = r(
            "\\b(code|kotlin|java|python|javascript|typescript|react|sql|bug|error|exception|function|class|api|regex|html|css|android|compile|stack ?trace)\\b" +
                "|كود|برمج|دالة|خطأ برمجي|سكربت|تطبيق|بايثون|جافا|كوتلن|قاعدة بيانات"
        )
        private val REASON = r(
            "\\b(prove|solve|calculate|equation|math|why|analy[sz]e|compare|strategy|plan)\\b" +
                "|احسب|حل المسألة|معادلة|رياضيات|برهن|لماذا|حلل|قارن|خطة|استراتيجية|اشرح بالتفصيل"
        )
        private val NOT_IMAGE = r(
            "حلل|اشرح|اقرأ|استخرج|صف |وصف|ماذا (في|يوجد)|ما (هذه|هذا)|في (هذه|الصورة المرفقة)|" +
                "\\b(describe|analy[sz]e|what is in|what's in|read|extract|explain)\\b"
        )
        private val IMAGE_DIRECT = r(
            "^(ارسم|ارسملي|ارسم لي)|" +
                "(ارسم|صمم|صمّم|ولد|ولّد|توليد|انشئ|أنشئ|إنشاء|انشاء|اعمل|اعملي|سوي|سوّي|اصنع|جيب|هات|اريد|أريد|ابي|ابغى|بدي)\\s*(لي\\s*)?" +
                "(صوره|صورة|رسمة|رسمه|لوحة|لوحه|شعار|لوجو|خلفية|خلفيه|غلاف|بوستر|ملصق|أيقونة|ايقونة|صور)|" +
                "(صورة|صوره|رسمة) (ل|عن|فيها|تعبر|تظهر)|" +
                "\\b(draw|paint|sketch|illustrate)\\b|" +
                "\\b(generate|create|make|design|render|give me|show me)\\b.{0,25}\\b(image|picture|photo|drawing|illustration|logo|wallpaper|poster|icon|artwork)s?\\b|" +
                "\\b(image|picture|photo) of\\b"
        )
        private val IMAGE_EDIT = r(
            "اجعل|خلي|خليها|خليه|غير|غيّر|بدل|أضف|اضف|احذف|نفس الصورة|مرة ثانية|مره ثانيه|بشكل|بأسلوب|باسلوب|" +
                "\\b(make it|change|add|remove|again|another|same|style|more|less|but)\\b"
        )
    }
}

/** Remembers models that failed recently, so a model out of quota rests while others answer. */
class ModelHealth {
    private val restUntil = ConcurrentHashMap<String, Long>()
    private val fails = ConcurrentHashMap<String, Int>()

    fun readyAt(id: String): Long = restUntil[id] ?: 0L
    fun failures(id: String): Int = fails[id] ?: 0

    fun ok(id: String) { fails.remove(id); restUntil.remove(id) }

    fun failed(id: String, e: Throwable) {
        fails.merge(id, 1, Int::plus)
        val api = e as? ApiException
        val rest = when {
            api == null -> 60_000L
            api.isDailyLimit -> 6 * 60 * 60_000L
            api.retryAfterSeconds != null -> api.retryAfterSeconds.coerceIn(5, 3600) * 1000L
            api.isBusy -> 30_000L
            api.code == 401 -> 10 * 60_000L // key not valid for this provider
            api.code == 402 || api.code == 403 -> 30 * 60_000L
            api.code in listOf(400, 404, 422) -> 30 * 60_000L // model refuses this input / gone
            else -> 60_000L
        }
        restUntil[id] = System.currentTimeMillis() + rest
    }

    /** When the soonest resting model is ready again (0 if one is ready now). */
    fun soonestReady(ids: Collection<String>): Long = ids.minOfOrNull { readyAt(it) } ?: 0L
}
