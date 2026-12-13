package com.nexora.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nexora.ai.data.api.ApiClient
import com.nexora.ai.data.db.AppDatabase
import com.nexora.ai.knowledge.GitHubFetcher
import com.nexora.ai.knowledge.GitHubRef
import com.nexora.ai.knowledge.InstallKind
import com.nexora.ai.knowledge.KnowledgeEngine
import com.nexora.ai.knowledge.KnowledgeInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Installs skills + a repo into a real Room/FTS database and checks that retrieval picks the right ones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class KnowledgeEndToEndTest {
    private lateinit var db: AppDatabase
    private lateinit var github: MockWebServer
    private lateinit var llm: MockWebServer
    private lateinit var installer: KnowledgeInstaller
    private lateinit var engine: KnowledgeEngine

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        github = MockWebServer().apply { start() }
        llm = MockWebServer().apply { start() }
        installer = KnowledgeInstaller(db, GitHubFetcher(webBase = github.url("").toString().trimEnd('/')), CoroutineScope(Dispatchers.IO))
        engine = KnowledgeEngine(db.knowledge(), ApiClient({ llm.url("/v1").toString() }, { "k" }))
    }

    @After fun tearDown() { db.close(); github.shutdown(); llm.shutdown() }

    private fun serveZip(bytes: ByteArray) = github.enqueue(MockResponse().setBody(Buffer().write(bytes)))

    /** Uses a real clone of anthropics/skills when SKILLS_DIR is set, otherwise a small synthetic pack. */
    private fun skillsZip(): ByteArray {
        val dir = System.getenv("SKILLS_DIR")?.let(::File)?.takeIf { it.isDirectory }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            if (dir != null) {
                dir.walkTopDown().filter { it.isFile && !it.path.contains("/.git/") }.forEach { f ->
                    z.putNextEntry(ZipEntry("skills-main/" + f.relativeTo(dir).path)); z.write(f.readBytes()); z.closeEntry()
                }
            } else {
                mapOf(
                    "skills/pdf/SKILL.md" to "---\nname: pdf\ndescription: Use this skill whenever the user wants to do anything with PDF files: merging, splitting, extracting text and tables, filling forms.\n---\n# PDF Processing Guide\nUse pypdf to merge PDF files:\n```python\nwriter.append(reader)\n```",
                    "skills/pdf/REFERENCE.md" to "# Advanced\nTo merge many PDF documents use PdfWriter and loop over the input files.",
                    "skills/xlsx/SKILL.md" to "---\nname: xlsx\ndescription: Use this skill for spreadsheets, Excel files, formulas, charts and pivot tables.\n---\n# Excel guide\nUse openpyxl.",
                    "skills/frontend-design/SKILL.md" to "---\nname: frontend-design\ndescription: Create distinctive, production-grade frontend interfaces, web pages and UI components with high design quality.\n---\n# Design\nAvoid generic layouts.",
                    "template/SKILL.md" to "---\nname: template-skill\ndescription: Replace with description\n---\n",
                ).forEach { (p, t) -> z.putNextEntry(ZipEntry("skills-main/$p")); z.write(t.toByteArray()); z.closeEntry() }
            }
        }
        return out.toByteArray()
    }

    private fun repoZip() = KnowledgeCoreTest.zipOf(
        "app-main/README.md" to "# Weather App\n\nAn Android weather application written in Kotlin with offline caching.",
        "app-main/src/WeatherRepository.kt" to "class WeatherRepository(private val api: WeatherApi, private val cache: ForecastCache) {\n" +
            "    suspend fun forecast(city: String): Forecast {\n        return cache.get(city) ?: api.fetchForecast(city).also { cache.put(city, it) }\n    }\n}",
        "app-main/src/ForecastCache.kt" to "class ForecastCache { private val map = HashMap<String, Forecast>()\n fun get(c: String) = map[c]\n fun put(c: String, f: Forecast) { map[c] = f } }",
        "app-main/src/LoginScreen.kt" to "@Composable fun LoginScreen(onLogin: (String, String) -> Unit) { /* email password form */ }",
    )

    @Test fun installsSkillsAndRepoThenRetrievesByTopic() = runBlocking {
        serveZip(skillsZip())
        val skillsResult = installer.installNow(GitHubRef("anthropics", "skills"), InstallKind.AUTO)
        assertTrue(skillsResult, skillsResult.startsWith("skills:"))
        val skills = db.knowledge().enabledSkills()
        assertTrue(skills.any { it.name == "pdf" })
        assertTrue("template skipped", skills.none { it.name == "template-skill" })

        serveZip(repoZip())
        val repoResult = installer.installNow(GitHubRef("me", "weather-app"), InstallKind.AUTO)
        assertTrue(repoResult, repoResult.startsWith("repo:4"))

        // Lexical routing (no model): English question → pdf skill + its reference file.
        val r1 = engine.retrieve("How can I merge several PDF files into one?", "", null, 30_000)
        assertNotNull(r1)
        assertEquals("pdf", r1!!.skills.first().name)
        assertTrue(r1.context.contains("## Skill: pdf"))

        // Code question → the right repository files, cited with line numbers.
        val r2 = engine.retrieve("How does the forecast cache work in the weather repository?", "", null, 30_000)!!
        assertTrue(r2.chunks.map { it.path }.toString(), r2.chunks.first().path.let { it.endsWith("ForecastCache.kt") || it.endsWith("WeatherRepository.kt") })
        assertTrue(r2.sources.any { it.url.contains("/blob/HEAD/src/") && it.url.contains("#L1-L") })
        assertTrue(r2.skills.none { it.name == "pdf" })

        // Arabic question + smart router (model returns English keywords and the skill name).
        llm.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"Here: {\"skills\":[\"pdf\"],\"repos\":[],\"keywords\":[\"merge\",\"pdf\",\"PdfWriter\"]}"}}]}"""))
        val r3 = engine.retrieve("كيف أدمج ملفات بي دي اف في ملف واحد؟", "", "router-model", 30_000)!!
        assertTrue(r3.routedByModel)
        assertEquals("pdf", r3.skills.single().name)
        val routerBody = llm.takeRequest().body.readUtf8()
        assertTrue(routerBody.contains("Installed skills"))

        // @mention forces a repo; unrelated small talk returns nothing.
        val r4 = engine.retrieve("@weather-app explain the login screen", "", null, 30_000)!!
        assertTrue(r4.chunks.any { it.path.endsWith("LoginScreen.kt") })
        assertNull(engine.retrieve("hello", "", null, 30_000))

        // Disabling the skill pack removes it from retrieval; reinstall keeps the source id (update).
        val pack = db.knowledge().enabledSources().first { it.kind == "skills" }
        db.knowledge().update(pack.copy(enabled = false))
        assertTrue(engine.retrieve("merge PDF files", "", null, 30_000)?.skills.orEmpty().isEmpty())
        db.knowledge().update(pack.copy(enabled = true))
        serveZip(skillsZip())
        installer.installNow(GitHubRef("anthropics", "skills"), InstallKind.AUTO, existingId = pack.id)
        assertEquals(2, db.knowledge().enabledSources().size)
    }
}
