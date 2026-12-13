package com.nexora.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.GenEvent
import com.nexora.ai.data.SettingsStore
import com.nexora.ai.data.api.StreamEvent
import com.nexora.ai.data.db.AppDatabase
import com.nexora.ai.data.db.MessageEntity
import com.nexora.ai.media.AttachmentProcessor
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** A dropped connection in the middle of an answer must reconnect and continue, not fail. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ReconnectTest {
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var repo: ChatRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        server = MockWebServer().apply { start() }
        val settings = SettingsStore(ctx)
        settings.update { it.copy(apiKey = "k", baseUrl = server.url("/v1").toString(), autoFallback = false, knowledgeEnabled = false, systemPrompt = "") }
        repo = ChatRepository(ctx, settings, db.dao(), AttachmentProcessor(ctx), db.knowledge())
    }

    @After fun tearDown() { db.close(); server.shutdown() }

    private fun sse(vararg parts: String) =
        parts.joinToString("") { "data: {\"choices\":[{\"delta\":{\"content\":\"$it\"}}]}\n\n" }

    @Test fun continuesAfterConnectionAbort() = runBlocking {
        // First response: one full event, then the socket is cut halfway through the body.
        val first = sse("Hello, ") + "data: {\"choices\":[{\"delta\":{\"content\":\"" + "x".repeat(400) + "\"}}]}\n\n"
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(first)
            .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(sse("world!") + "data: [DONE]\n\n"))

        val history = listOf(MessageEntity(id = 1, conversationId = 1, role = "user", content = "Say hello"))
        val events = repo.generate(history, "m").toList()
        val text = events.filterIsInstance<GenEvent.Token>().map { it.event }.filterIsInstance<StreamEvent.Content>().joinToString("") { it.text }

        assertEquals("Hello, world!", text)
        assertTrue(events.any { it is GenEvent.Status && it.text.startsWith("↻") })
        server.takeRequest()
        val retry = server.takeRequest().body.readUtf8()
        assertTrue(retry, retry.contains("\"role\":\"assistant\",\"content\":\"Hello, \""))
        assertTrue(retry, retry.contains("Continue your previous answer"))
    }

    @Test fun switchesModelMidAnswerAndContinues() = runBlocking {
        server.enqueue(MockResponse().setBody(
            "{\"data\":[{\"id\":\"a/strong-70b:free\"},{\"id\":\"b/small-8b:free\"}]}"
        ))
        repo.refreshModels().getOrThrow()
        // The first model writes part of the answer, then runs out of quota.
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
            .setBody(sse("Hello, ") + "data: {\"error\":{\"message\":\"quota exceeded for today\"}}\n\n"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(sse("world!") + "data: [DONE]\n\n"))

        val history = listOf(MessageEntity(id = 1, conversationId = 1, role = "user", content = "Say hello"))
        val events = repo.generate(history, "").toList()
        val text = events.filterIsInstance<GenEvent.Token>().map { it.event }.filterIsInstance<StreamEvent.Content>().joinToString("") { it.text }

        assertEquals("Hello, world!", text)
        val switched = events.filterIsInstance<GenEvent.Switched>().single()
        assertTrue(switched.continuing)
        server.takeRequest() // models
        val first = server.takeRequest().body.readUtf8()
        val second = server.takeRequest().body.readUtf8()
        assertTrue(first, first.contains("a/strong-70b:free")) // the stronger model is tried first
        assertTrue(second, second.contains("b/small-8b:free"))
        assertTrue(second, second.contains("\"role\":\"assistant\",\"content\":\"Hello, \""))
    }

    @Test fun waitsAndRetriesWhenEveryModelIsBusy() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"data\":[{\"id\":\"a/strong-70b:free\"},{\"id\":\"b/small-8b:free\"}]}"))
        repo.refreshModels().getOrThrow()
        val busy = "{\"error\":{\"message\":\"Free models share a limited site-wide capacity and it is currently full - this is not your personal quota. Retry after 30 seconds\"}}"
        repeat(2) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "5").setBody(busy)) }
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(sse("Done") + "data: [DONE]\n\n"))

        val history = listOf(MessageEntity(id = 1, conversationId = 1, role = "user", content = "hi"))
        val events = repo.generate(history, "").toList()
        val text = events.filterIsInstance<GenEvent.Token>().map { it.event }.filterIsInstance<StreamEvent.Content>().joinToString("") { it.text }
        assertEquals("Done", text)
        assertTrue(events.any { it is GenEvent.Waiting })
        assertEquals(4, server.requestCount)
    }

    @Test fun busyAndDailyLimitsAreTellApart() {
        val busy = com.nexora.ai.data.api.ApiException(429, "Free models share a limited site-wide capacity and it is currently full. Retry after 30 seconds")
        assertTrue(busy.isBusy); assertEquals(30, busy.retryAfterSeconds)
        val daily = com.nexora.ai.data.api.ApiException(429, "Rate limit exceeded: free-models-per-day")
        assertTrue(daily.isDailyLimit); assertTrue(!daily.isBusy)
    }

    @Test fun apiErrorsAreNotRetried() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":{\"message\":\"bad key\"}}"))
        val history = listOf(MessageEntity(id = 1, conversationId = 1, role = "user", content = "hi"))
        val result = runCatching { repo.generate(history, "m").toList() }
        assertTrue(result.exceptionOrNull()?.message == "bad key")
        assertEquals(1, server.requestCount)
    }
}
