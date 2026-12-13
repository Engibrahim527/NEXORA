package com.nexora.ai

import com.nexora.ai.data.api.ApiException
import com.nexora.ai.data.api.ModelInfo
import com.nexora.ai.data.api.modelLabel
import com.nexora.ai.data.api.providerOf
import com.nexora.ai.data.api.rawModelId
import com.nexora.ai.data.brain.Brain
import com.nexora.ai.data.brain.Provider
import com.nexora.ai.data.brain.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainTest {
    private val brain = Brain()
    private fun task(text: String, visual: Boolean = false, lastImage: Boolean = false) =
        brain.detect(text, visual, 0, lastImage, imageGenerationOn = true)

    @Test fun detectsImageRequestsInArabicAndEnglish() {
        listOf(
            "ارسم قطة تلعب في الحديقة", "ارسملي شعار لمطعم", "صمم لي صورة لغروب الشمس",
            "اريد صورة لسيارة حمراء", "ولد صورة رائد فضاء", "اعمل لي خلفية للجوال",
            "draw a cat", "Generate an image of a red car", "make me a logo for my shop", "picture of a mountain at night",
        ).forEach { assertEquals(it, Task.IMAGE, task(it)) }
    }

    @Test fun doesNotTreatImageQuestionsAsGeneration() {
        assertEquals(Task.VISION, task("حلل هذه الصورة واستخرج النص", visual = true))
        assertEquals(Task.VISION, task("ما هذا؟", visual = true))
        assertEquals(Task.VISION, task("describe this picture", visual = true))
        assertFalse(task("ما هي عاصمة فرنسا؟") == Task.IMAGE)
    }

    @Test fun followUpEditsAfterAnImageStayImages() {
        assertEquals(Task.IMAGE, task("اجعلها في الليل", lastImage = true))
        assertEquals(Task.IMAGE, task("make it blue", lastImage = true))
        assertFalse(task("اجعلها في الليل", lastImage = false) == Task.IMAGE)
    }

    @Test fun detectsCodeAndReasoning() {
        assertEquals(Task.CODE, task("اكتب دالة بايثون لترتيب قائمة"))
        assertEquals(Task.CODE, task("fix this kotlin exception"))
        assertEquals(Task.REASONING, task("احسب مساحة دائرة نصف قطرها 5"))
        assertEquals(Task.CHAT, task("مرحبا كيف حالك"))
    }

    private val pool = listOf(
        ModelInfo("meta/llama-3.1-8b:free"),
        ModelInfo("qwen/qwen3-coder:free", reasoning = false),
        ModelInfo("gemini::gemini-2.5-flash", vision = true, contextLength = 1_000_000),
        ModelInfo("groq::deepseek-r1-distill-llama-70b", reasoning = true),
        ModelInfo("groq::llama-4-scout", vision = true),
    )

    @Test fun ranksStrongModelsFirstAndRespectsVision() {
        val code = brain.rank(pool, Task.CODE, false, 100)
        assertEquals("qwen/qwen3-coder:free", code.first().id)
        assertEquals("meta/llama-3.1-8b:free", code.last().id)
        assertTrue(brain.rank(pool, Task.VISION, true, 100).first().vision)
        assertEquals("gemini::gemini-2.5-flash", brain.rank(pool, Task.LONG, false, 200_000).first().id)
    }

    @Test fun modelOutOfQuotaRestsAndOthersTakeOver() {
        val b = Brain()
        val first = b.rank(pool, Task.CODE, false, 100).first()
        b.health.failed(first.id, ApiException(429, "Rate limit exceeded: free-models-per-day"))
        val ranked = b.rank(pool, Task.CODE, false, 100)
        assertTrue(ranked.first().id != first.id)
        assertEquals(first.id, ranked.last().id) // still available as a last resort
        b.health.ok(first.id)
        assertEquals(first.id, b.rank(pool, Task.CODE, false, 100).first().id)
    }

    @Test fun providerIdsAndLabels() {
        assertEquals("groq", providerOf("groq::llama-3.3-70b-versatile"))
        assertEquals("bazaarlink", providerOf("qwen/qwen3.7-flash:free"))
        assertEquals("llama-3.3-70b-versatile", rawModelId("groq::llama-3.3-70b-versatile"))
        assertEquals("qwen3.7-flash", modelLabel("qwen/qwen3.7-flash:free"))
        assertFalse(Provider.isChatModel("whisper-large-v3"))
        assertFalse(Provider.isChatModel("text-embedding-004"))
        assertTrue(Provider.isChatModel("gemini-2.5-flash"))
    }
}
