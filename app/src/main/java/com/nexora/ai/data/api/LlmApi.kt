package com.nexora.ai.data.api

import kotlinx.coroutines.flow.Flow

/** What the app needs from a chat model backend: a single provider or the multi-provider gateway. */
interface LlmApi {
    fun stream(model: String, messages: List<ApiMessage>, temperature: Float): Flow<StreamEvent>
    suspend fun complete(model: String, messages: List<ApiMessage>, temperature: Float = 0.2f): String
}
