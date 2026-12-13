package com.nexora.ai.data.brain

/**
 * OpenAI-compatible providers whose free tiers feed the brain. Each one only needs an API key;
 * the brain decides which model answers.
 */
enum class Provider(
    val key: String,
    val label: String,
    val baseUrl: String,
    val keyPage: String,
    /** When true every chat model listed by the provider is usable on its free tier. */
    val allFree: Boolean,
) {
    BAZAARLINK("bazaarlink", "BazaarLink", "https://api.bazaarlink.ai/v1", "https://bazaarlink.ai", false),
    GEMINI("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey", true),
    GROQ("groq", "Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/keys", true),
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys", false),
    ;

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: BAZAARLINK

        /** Ids that are not chat models (speech, embeddings, image/video generators, guards…). */
        private val NON_CHAT = listOf(
            "whisper", "tts", "embed", "guard", "imagen", "veo", "aqa", "native-audio", "-audio", "playai",
            "orpheus", "image-generation", "-image", "learnlm", "-live", "transcribe", "moderation", "rerank",
        )
        fun isChatModel(id: String) = NON_CHAT.none { id.lowercase().contains(it) }
    }
}
