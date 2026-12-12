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
) {
    val isConfigured get() = apiKey.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://api.bazaarlink.ai/v1"
        const val DEFAULT_SYSTEM_PROMPT =
            "You are NEXORA, a world-class AI assistant. Always answer in the user's language " +
                "(Arabic when the user writes Arabic). Be accurate, structured and thorough; use Markdown " +
                "headings, lists, tables and code blocks when they help. When files, images or video frames " +
                "are attached, examine every detail: text, numbers, people, objects, colours, layout, " +
                "timestamps and changes between frames, and reference them precisely."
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
        systemPrompt = prefs.getString("system_prompt", AppSettings.DEFAULT_SYSTEM_PROMPT)
            ?: AppSettings.DEFAULT_SYSTEM_PROMPT,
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
            .apply()
        _state.value = s.copy(apiKey = s.apiKey.trim(), baseUrl = s.baseUrl.trim().trimEnd('/'))
    }
}
