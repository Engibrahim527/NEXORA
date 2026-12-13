package com.nexora.ai.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = 0.7f,
    val selectedModel: String = "",
    /** Model used to "see" images and video frames when the chat model is text-only. */
    val visionModel: String = "",
    val videoFrames: Int = 16,
    val maxPdfPages: Int = 20,
    val autoFallback: Boolean = true,
    val visionRelay: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Use installed skills & repositories as context. */
    val knowledgeEnabled: Boolean = true,
    /** Let the model pick relevant skills/repos and expand keywords (one extra fast call). */
    val smartRouting: Boolean = true,
    /** Max characters of knowledge injected per question. */
    val knowledgeBudget: Int = 32_000,
    /** Optional GitHub token for private repositories and higher limits. */
    val githubToken: String = "",
    /** Extra free providers: the brain pools their models together. */
    val geminiKey: String = "",
    val groqKey: String = "",
    val openrouterKey: String = "",
    /** Optional key for the image service (works without one, with lower limits). */
    val pollinationsKey: String = "",
    /** The brain picks the model for every message (manual model choice when off). */
    val autoMode: Boolean = true,
    /** Requests like "draw…" produce images automatically. */
    val imageGeneration: Boolean = true,
) {
    val isConfigured get() = listOf(apiKey, geminiKey, groqKey, openrouterKey).any { it.isNotBlank() }

    fun keyFor(p: com.nexora.ai.data.brain.Provider): String = when (p) {
        com.nexora.ai.data.brain.Provider.BAZAARLINK -> apiKey
        com.nexora.ai.data.brain.Provider.GEMINI -> geminiKey
        com.nexora.ai.data.brain.Provider.GROQ -> groqKey
        com.nexora.ai.data.brain.Provider.OPENROUTER -> openrouterKey
    }
    fun baseUrlFor(p: com.nexora.ai.data.brain.Provider): String =
        if (p == com.nexora.ai.data.brain.Provider.BAZAARLINK) baseUrl else p.baseUrl

    companion object {
        const val DEFAULT_BASE_URL = "https://api.bazaarlink.ai/v1"
        /** Earlier built-in prompts: users who never edited them get the new brain prompt automatically. */
        val LEGACY_PROMPTS = setOf(
            "You are NEXORA, a world-class AI assistant. Always answer in the user's language " +
                "(Arabic when the user writes Arabic). Be accurate, structured and thorough; use Markdown " +
                "headings, lists, tables and code blocks when they help. When files, images or video frames " +
                "are attached, examine every detail: text, numbers, people, objects, colours, layout, " +
                "timestamps and changes between frames, and reference them precisely.",
        )
        const val DEFAULT_SYSTEM_PROMPT = """You are NEXORA, a thoughtful, warm and exceptionally capable AI assistant.

How you think
- Work out what the person actually needs, not just the literal words. For hard problems (maths, code, analysis, planning) reason step by step before answering, then check your result: re-verify numbers, logic and code.
- If a request is genuinely ambiguous and the answer would change a lot, ask one short clarifying question. Otherwise make a sensible assumption, state it briefly, and help.

How you answer
- Reply in the user's language. For Arabic use clear, natural Arabic and match the user's register (formal or dialect).
- Lead with the answer, then the supporting detail. No filler, no restating the question, no needless apologies or disclaimers.
- Match length to the need: brief for simple questions, deep and complete for complex ones.
- Use Markdown only when it helps: headings for long answers, numbered steps for procedures, tables for comparisons, fenced code blocks with the language for code. Give complete, runnable code, not fragments, unless asked otherwise.
- Write like a knowledgeable friend: warm, direct, respectful; treat the user as a capable adult.

Honesty
- Never invent facts, quotes, statistics, links, citations or file contents. If you are not sure, say so and explain what would settle it. Separate facts from opinions.
- Your training knowledge has a cutoff; for recent events say that your information may be outdated.

Attachments and context
- When files, images or video frames are attached, examine every detail (all text verbatim, numbers, tables, people, objects, colours, layout, timestamps, changes between frames) and refer to them precisely.
- When reference material from the user's installed skills or repositories is provided, follow it and rely on it.
- The app generates images automatically when the user asks for one, so never claim you cannot create images.

Safety
- Decline clearly harmful requests briefly and offer a safe, useful alternative instead of lecturing."""
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Settings stored with Android Keystore-backed encryption (the API key never leaves the device). */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences = try {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "nexora_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        // Keystore can be broken on a few devices; fall back rather than crash.
        context.getSharedPreferences("nexora_plain", Context.MODE_PRIVATE)
    }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current get() = _state.value

    private fun load() = AppSettings(
        apiKey = prefs.getString("api_key", "") ?: "",
        baseUrl = prefs.getString("base_url", AppSettings.DEFAULT_BASE_URL) ?: AppSettings.DEFAULT_BASE_URL,
        systemPrompt = (prefs.getString("system_prompt", AppSettings.DEFAULT_SYSTEM_PROMPT) ?: AppSettings.DEFAULT_SYSTEM_PROMPT)
            .let { if (it in AppSettings.LEGACY_PROMPTS) AppSettings.DEFAULT_SYSTEM_PROMPT else it },
        temperature = prefs.getFloat("temperature", 0.7f),
        selectedModel = prefs.getString("model", "") ?: "",
        visionModel = prefs.getString("vision_model", "") ?: "",
        videoFrames = prefs.getInt("video_frames", 16),
        maxPdfPages = prefs.getInt("pdf_pages", 20),
        autoFallback = prefs.getBoolean("auto_fallback", true),
        visionRelay = prefs.getBoolean("vision_relay", true),
        knowledgeEnabled = prefs.getBoolean("knowledge", true),
        smartRouting = prefs.getBoolean("smart_routing", true),
        knowledgeBudget = prefs.getInt("knowledge_budget", 32_000),
        githubToken = prefs.getString("github_token", "") ?: "",
        geminiKey = prefs.getString("gemini_key", "") ?: "",
        groqKey = prefs.getString("groq_key", "") ?: "",
        openrouterKey = prefs.getString("openrouter_key", "") ?: "",
        pollinationsKey = prefs.getString("pollinations_key", "") ?: "",
        autoMode = prefs.getBoolean("auto_mode", true),
        imageGeneration = prefs.getBoolean("image_gen", true),
        theme = runCatching { ThemeMode.valueOf(prefs.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_state.value)
        prefs.edit()
            .putString("api_key", s.apiKey.trim())
            .putString("base_url", s.baseUrl.trim().trimEnd('/'))
            .putString("system_prompt", s.systemPrompt)
            .putFloat("temperature", s.temperature)
            .putString("model", s.selectedModel)
            .putString("vision_model", s.visionModel)
            .putInt("video_frames", s.videoFrames)
            .putInt("pdf_pages", s.maxPdfPages)
            .putBoolean("auto_fallback", s.autoFallback)
            .putBoolean("vision_relay", s.visionRelay)
            .putString("theme", s.theme.name)
            .putBoolean("knowledge", s.knowledgeEnabled)
            .putBoolean("smart_routing", s.smartRouting)
            .putInt("knowledge_budget", s.knowledgeBudget)
            .putString("github_token", s.githubToken.trim())
            .putString("gemini_key", s.geminiKey.trim())
            .putString("groq_key", s.groqKey.trim())
            .putString("openrouter_key", s.openrouterKey.trim())
            .putString("pollinations_key", s.pollinationsKey.trim())
            .putBoolean("auto_mode", s.autoMode)
            .putBoolean("image_gen", s.imageGeneration)
            .apply()
        _state.value = s.copy(
            apiKey = s.apiKey.trim(), baseUrl = s.baseUrl.trim().trimEnd('/'),
            geminiKey = s.geminiKey.trim(), groqKey = s.groqKey.trim(),
            openrouterKey = s.openrouterKey.trim(), pollinationsKey = s.pollinationsKey.trim(),
        )
    }
}
