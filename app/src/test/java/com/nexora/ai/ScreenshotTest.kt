package com.nexora.ai

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.GenerationManager
import com.nexora.ai.data.SettingsStore
import com.nexora.ai.data.ThemeMode
import com.nexora.ai.data.db.AppDatabase
import com.nexora.ai.data.db.ConversationEntity
import com.nexora.ai.data.db.MessageEntity
import com.nexora.ai.media.AttachmentProcessor
import com.nexora.ai.ui.chat.ChatScreen
import com.nexora.ai.ui.chat.ChatViewModel
import com.nexora.ai.ui.theme.NexoraTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File

/** Renders the main screens to PNG files (build/screenshots) so the design can be reviewed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun shoot(name: String, dark: Boolean, locale: String, fill: suspend (AppDatabase) -> Long?) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val res = ctx.resources
        val cfg = android.content.res.Configuration(res.configuration).apply { setLocale(java.util.Locale(locale)) }
        @Suppress("DEPRECATION") res.updateConfiguration(cfg, res.displayMetrics)
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsStore(ctx).apply { update { it.copy(apiKey = "k", baseUrl = "http://127.0.0.1:9/v1") } }
        val repo = ChatRepository(ctx, settings, db.dao(), AttachmentProcessor(ctx), db.knowledge())
        val vm = ChatViewModel(repo, GenerationManager(ctx, repo, CoroutineScope(SupervisorJob() + Dispatchers.Main)))
        val cid = runBlocking { fill(db) }
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (locale == "ar") androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                NexoraTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) { ChatScreen(vm, {}, {}, {}) }
            }
        }
        cid?.let { compose.runOnIdle { vm.openChat(it) } }
        compose.waitForIdle()
        Thread.sleep(300); compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        db.close()
    }

    @Test fun home() = shoot("home_light_ar", dark = false, locale = "ar") { null }

    @Test fun homeDark() = shoot("home_dark_en", dark = true, locale = "en") { null }

    @Test fun conversation() = shoot("chat_light_ar", dark = false, locale = "ar") { db ->
        val cid = db.dao().insert(ConversationEntity(title = "خطة تعلم البرمجة", model = ""))
        db.dao().insert(MessageEntity(conversationId = cid, role = "user", content = "كيف أبدأ تعلم البرمجة من الصفر؟"))
        db.dao().insert(MessageEntity(
            conversationId = cid, role = "assistant", model = "gemini::gemini-2.5-flash", durationMs = 4200, completionTokens = 310,
            content = "أفضل بداية هي **لغة واحدة ومشروع صغير**.\n\n## الخطوات\n1. ابدأ بـ **Python**: سهلة القراءة ومطلوبة.\n2. تعلّم الأساسيات: المتغيرات، الشروط، الحلقات، الدوال.\n3. ابنِ مشروعاً صغيراً كل أسبوع.\n\n```python\nprint(\"مرحباً بالعالم\")\n```",
        ))
        cid
    }
}
