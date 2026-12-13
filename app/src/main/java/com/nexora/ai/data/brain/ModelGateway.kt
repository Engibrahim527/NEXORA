package com.nexora.ai.data.brain

import com.nexora.ai.data.AppSettings
import com.nexora.ai.data.api.ApiClient
import com.nexora.ai.data.api.ApiMessage
import com.nexora.ai.data.api.LlmApi
import com.nexora.ai.data.api.ModelInfo
import com.nexora.ai.data.api.StreamEvent
import com.nexora.ai.data.api.providerOf
import com.nexora.ai.data.api.rawModelId
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow

/**
 * One front door for every configured provider. Model ids are "provider::model" (BazaarLink ids stay
 * unprefixed), so the rest of the app can treat all models as a single pool.
 */
class ModelGateway(private val settings: () -> AppSettings) : LlmApi {
    private val clients = Provider.entries.associateWith { p ->
        ApiClient({ settings().baseUrlFor(p) }, { settings().keyFor(p) })
    }

    fun configured(): List<Provider> = Provider.entries.filter { settings().keyFor(it).isNotBlank() }

    private fun clientFor(id: String) = clients.getValue(Provider.of(providerOf(id)))

    override fun stream(model: String, messages: List<ApiMessage>, temperature: Float): Flow<StreamEvent> =
        clientFor(model).stream(rawModelId(model), messages, temperature)

    override suspend fun complete(model: String, messages: List<ApiMessage>, temperature: Float): String =
        clientFor(model).complete(rawModelId(model), messages, temperature)

    /**
     * Lists usable models from every configured provider in parallel. A provider that fails is skipped;
     * the call only fails when all of them do.
     */
    suspend fun listAll(onlyFree: Boolean): List<ModelInfo> = coroutineScope {
        val providers = configured()
        val results = providers.map { p -> p to async { runCatching { clients.getValue(p).listModels() } } }
            .map { (p, d) -> p to d.await() }
        val errors = results.mapNotNull { it.second.exceptionOrNull() }
        if (results.isNotEmpty() && results.all { it.second.isFailure }) throw errors.first()
        results.flatMap { (p, r) ->
            val list = r.getOrDefault(emptyList())
                .map { it.copy(id = it.id.removePrefix("models/"), name = it.name.removePrefix("models/")) }
                .filter { Provider.isChatModel(it.id) }
            val usable = when {
                p.allFree -> list.map { it.copy(free = true) }
                onlyFree -> list.filter { it.free }.ifEmpty { if (p == Provider.BAZAARLINK) list else emptyList() }
                else -> list
            }
            if (p == Provider.BAZAARLINK) usable else usable.map { it.copy(id = "${p.key}::${it.id}") }
        }
    }
}
