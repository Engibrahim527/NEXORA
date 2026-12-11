package com.nexora.ai

import com.nexora.ai.data.api.ApiClient
import com.nexora.ai.data.api.ApiException
import com.nexora.ai.data.api.ApiMessage
import com.nexora.ai.data.api.ContentPart
import com.nexora.ai.data.api.StreamEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ApiClient

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = ApiClient({ server.url("/v1").toString() }, { "sk-test" })
    }

    @After fun tearDown() = server.shutdown()

    @Test fun parsesModelsAndDetectsCapabilities() = runBlocking {
        server.enqueue(MockResponse().setBody("""
            {"data":[
              {"id":"qwen/qwen3.7-flash:free","name":"Qwen: Qwen3.7 Flash (free)","context_length":131072,
               "architecture":{"input_modalities":["text"]}},
              {"id":"google/gemma-3-27b-it:free","architecture":{"modality":"text+image->text"},
               "pricing":{"prompt":"0","completion":"0"}},
              {"id":"paid/model","pricing":{"prompt":"0.001","completion":"0.002"}}
            ]}""".trimIndent()))
        val models = api.listModels()
        assertEquals(3, models.size)
        val qwen = models[0]
        assertTrue(qwen.free); assertFalse(qwen.vision); assertTrue(qwen.reasoning)
        assertEquals(131072, qwen.contextLength)
        assertTrue(models[1].vision); assertTrue(models[1].free)
        assertFalse(models[2].free)
        assertEquals("Bearer sk-test", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun streamsContentReasoningAndUsage() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
            "data: {\"choices\":[{\"delta\":{\"reasoning\":\"hmm\"}}]}\n\n" +
                ": keep-alive comment\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"مرح\"}}]}\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"باً\"}}]}\n\n" +
                "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2}}\n\n" +
                "data: [DONE]\n\n"
        ))
        val events = api.stream("m", listOf(ApiMessage("user", "hi")), 0.5f).toList()
        assertEquals("مرحباً", events.filterIsInstance<StreamEvent.Content>().joinToString("") { it.text })
        assertEquals("hmm", events.filterIsInstance<StreamEvent.Reasoning>().single().text)
        assertEquals(2, events.filterIsInstance<StreamEvent.Usage>().single().completionTokens)
    }

    @Test fun sendsMultimodalContentArray() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val reply = api.complete("v", listOf(ApiMessage("user", listOf(ContentPart.Text("what"), ContentPart.Image("data:image/jpeg;base64,AAA")))))
        assertEquals("ok", reply)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"type\":\"image_url\""))
        assertTrue(body, body.contains("data:image/jpeg;base64,AAA"))
    }

    @Test fun nonStreamingFallbackWhenGatewayIgnoresStream() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
            .setBody("""{"choices":[{"message":{"content":"full answer"}}]}"""))
        val events = api.stream("m", listOf(ApiMessage("user", "hi")), 0.5f).toList()
        assertEquals("full answer", (events.first() as StreamEvent.Content).text)
    }

    @Test fun surfacesApiErrors() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"Rate limit exceeded"}}"""))
        try {
            api.stream("m", listOf(ApiMessage("user", "hi")), 0.5f).toList()
            fail("expected error")
        } catch (e: ApiException) {
            assertEquals(429, e.code)
            assertEquals("Rate limit exceeded", e.message)
        }
    }

    @Test fun surfacesErrorsInsideStream() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
            .setBody("data: {\"error\":{\"message\":\"Provider down\"}}\n\n"))
        try {
            api.stream("m", listOf(ApiMessage("user", "hi")), 0.5f).toList()
            fail("expected error")
        } catch (e: ApiException) {
            assertEquals("Provider down", e.message)
        }
    }
}
