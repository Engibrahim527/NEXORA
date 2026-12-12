package com.nexora.ai

import com.nexora.ai.knowledge.Bm25
import com.nexora.ai.knowledge.Chunker
import com.nexora.ai.knowledge.GitHubFetcher
import com.nexora.ai.knowledge.GitHubRef
import com.nexora.ai.knowledge.SkillParser
import com.nexora.ai.knowledge.Tokenizer
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KnowledgeCoreTest {
    @Test fun parsesGitHubUrls() {
        assertEquals(GitHubRef("anthropics", "skills"), GitHubRef.parse("https://github.com/anthropics/skills"))
        assertEquals(GitHubRef("anthropics", "skills"), GitHubRef.parse("anthropics/skills"))
        assertEquals(GitHubRef("a", "b"), GitHubRef.parse("github.com/a/b.git/"))
        assertEquals(GitHubRef("a", "b", "main", "skills/pdf"), GitHubRef.parse("https://github.com/a/b/tree/main/skills/pdf"))
        assertEquals(GitHubRef("a", "b", "dev", "x/SKILL.md", true), GitHubRef.parse("https://github.com/a/b/blob/dev/x/SKILL.md"))
        assertEquals(GitHubRef("a", "b", "main", "README.md", true), GitHubRef.parse("https://raw.githubusercontent.com/a/b/main/README.md"))
        assertNull(GitHubRef.parse("hello"))
        assertNull(GitHubRef.parse("https://github.com/only"))
    }

    @Test fun tokenizerHandlesArabicAndCode() {
        // Diacritics, alef forms, ta marbuta and the "ال" prefix are normalised.
        assertEquals(Tokenizer.tokens("المَكتبة"), Tokenizer.tokens("مكتبه"))
        assertTrue("أحمد" .let { Tokenizer.tokens(it) } == Tokenizer.tokens("احمد"))
        val code = Tokenizer.tokens("fun mergePdfFiles(input_path: String)")
        assertTrue(code.toString(), code.containsAll(listOf("merge", "pdf", "file", "mergepdffiles", "input", "path")))
        assertFalse(Tokenizer.tokens("the and of").isNotEmpty())
    }

    @Test fun chunkerSplitsMarkdownOnHeadings() {
        val md = (1..5).joinToString("\n") { "# Section $it\n" + "text line ".repeat(60) }
        val chunks = Chunker.chunk(md, markdown = true, target = 900)
        assertTrue(chunks.size >= 5)
        assertTrue(chunks.all { it.text.isNotBlank() })
        assertEquals(1, chunks.first().startLine)
    }

    @Test fun parsesSkillFrontmatter() {
        val s = SkillParser.parse("---\nname: pdf\ndescription: >\n  Use for PDF work:\n  merge, split.\nlicense: MIT\n---\n\n# Guide\nBody", "x")
        assertEquals("pdf", s.name)
        assertEquals("Use for PDF work: merge, split.", s.description)
        assertTrue(s.body.startsWith("# Guide"))
        val plain = SkillParser.parse("# Title\n\nThis paragraph describes the skill in detail.", "fallback-name")
        assertEquals("fallback-name", plain.name)
        assertEquals("This paragraph describes the skill in detail.", plain.description)
    }

    @Test fun bm25RanksRelevantDocsFirst() {
        val docs = listOf("merge pdf files together", "resize images quickly", "pdf pdf rotate pages").map { Tokenizer.tokens(it) }
        val df = docs.flatMap { it.toSet() }.groupingBy { it }.eachCount()
        val bm = Bm25(docs.size, docs.map { it.size }.average()) { df[it] ?: 0 }
        val q = Tokenizer.tokens("merge pdf")
        val scores = docs.map { bm.score(q, it) }
        assertTrue(scores[0] > scores[2] && scores[2] > scores[1])
    }

    @Test fun fetcherKeepsOnlyReadableFilesUnderPath() = runBlocking {
        val zip = zipOf(
            "repo-main/README.md" to "# Repo\n\nA demo repository for tests.",
            "repo-main/skills/pdf/SKILL.md" to "---\nname: pdf\ndescription: PDF things\n---\nbody",
            "repo-main/skills/pdf/scripts/merge.py" to "def merge(): pass",
            "repo-main/node_modules/x/index.js" to "ignored",
            "repo-main/skills/pdf/logo.png" to "\u0000PNG",
            "repo-main/other/a.kt" to "fun a() = 1",
        )
        val server = MockWebServer().apply { enqueue(MockResponse().setBody(Buffer().write(zip))); start() }
        val f = GitHubFetcher(webBase = server.url("").toString().trimEnd('/'))
        val all = f.fetchRepo(GitHubRef("o", "repo")).map { it.path }.sorted()
        assertEquals(listOf("README.md", "other/a.kt", "skills/pdf/SKILL.md", "skills/pdf/scripts/merge.py"), all)
        assertEquals("/o/repo/archive/HEAD.zip", server.takeRequest().path)

        server.enqueue(MockResponse().setBody(Buffer().write(zip)))
        val sub = f.fetchRepo(GitHubRef("o", "repo", "main", "skills/pdf")).map { it.path }.sorted()
        assertEquals(listOf("skills/pdf/SKILL.md", "skills/pdf/scripts/merge.py"), sub)
        server.shutdown()
    }

    companion object {
        fun zipOf(vararg files: Pair<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { z ->
                files.forEach { (name, text) -> z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            }
            return out.toByteArray()
        }
    }
}
