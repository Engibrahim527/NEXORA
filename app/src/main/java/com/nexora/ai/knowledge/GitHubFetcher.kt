package com.nexora.ai.knowledge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

data class RepoFile(val path: String, val text: String)

class GitHubException(message: String) : IOException(message)

/**
 * Downloads a repository once as a single zip archive (no API rate limit for public repos)
 * and keeps only readable text files.
 */
class GitHubFetcher(
    private val token: () -> String = { "" },
    private val webBase: String = "https://github.com",
    private val apiBase: String = "https://api.github.com",
    private val rawBase: String = "https://raw.githubusercontent.com",
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.MINUTES)
        .followRedirects(true)
        .build()

    data class Limits(
        val maxFileBytes: Int = 400_000,
        val maxTotalBytes: Long = 30_000_000,
        val maxFiles: Int = 4000,
        val maxDownloadBytes: Long = 250_000_000,
    )

    private fun req(url: String): Request.Builder {
        val b = Request.Builder().url(url).header("User-Agent", "NEXORA-Android")
        token().takeIf { it.isNotBlank() }?.let { b.header("Authorization", "Bearer $it") }
        return b
    }

    suspend fun fetchFile(ref: GitHubRef): RepoFile = withContext(Dispatchers.IO) {
        val url = "$rawBase/${ref.owner}/${ref.repo}/${ref.ref ?: "HEAD"}/${ref.path}"
        http.newCall(req(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw GitHubException(httpMessage(r.code, ref))
            RepoFile(ref.path, r.body!!.string())
        }
    }

    /**
     * Streams the repository archive, calling [onProgress] with the number of kept files.
     * Only files under [GitHubRef.path] are kept. Paths are relative to the repository root.
     */
    suspend fun fetchRepo(ref: GitHubRef, limits: Limits = Limits(), onProgress: (Int) -> Unit = {}): List<RepoFile> =
        withContext(Dispatchers.IO) {
            val url = if (token().isNotBlank())
                "$apiBase/repos/${ref.owner}/${ref.repo}/zipball" + (ref.ref?.let { "/$it" } ?: "")
            else "$webBase/${ref.owner}/${ref.repo}/archive/${ref.ref ?: "HEAD"}.zip"
            val call = http.newCall(req(url).build())
            coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { call.cancel() }
            call.execute().use { r ->
                if (!r.isSuccessful) throw GitHubException(httpMessage(r.code, ref))
                val files = ArrayList<RepoFile>()
                var total = 0L
                val prefix = ref.path.trim('/')
                ZipInputStream(CappedStream(r.body!!.byteStream(), limits.maxDownloadBytes)).use { zip ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val e = zip.nextEntry ?: break
                        if (e.isDirectory) continue
                        val path = e.name.substringAfter('/') // strip "repo-branch/" root folder
                        if (prefix.isNotEmpty() && path != prefix && !path.startsWith("$prefix/")) continue
                        if (!isWanted(path)) continue
                        val bytes = readLimited(zip, limits.maxFileBytes) ?: continue
                        if (looksBinary(bytes)) continue
                        total += bytes.size
                        if (total > limits.maxTotalBytes || files.size >= limits.maxFiles) break
                        files += RepoFile(path, bytes.toString(Charsets.UTF_8))
                        if (files.size % 25 == 0) onProgress(files.size)
                    }
                }
                onProgress(files.size)
                files
            }
        }

    private fun httpMessage(code: Int, ref: GitHubRef) = when (code) {
        404 -> "404: ${ref.slug} not found (private repos need a GitHub token in Knowledge settings)"
        401, 403 -> "$code: access denied or rate limited for ${ref.slug} — add a GitHub token"
        else -> "HTTP $code while downloading ${ref.slug}"
    }

    private fun readLimited(input: InputStream, max: Int): ByteArray? {
        val buf = java.io.ByteArrayOutputStream()
        val tmp = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(tmp)
            if (n < 0) break
            buf.write(tmp, 0, n)
            if (buf.size() > max) return null
        }
        return buf.toByteArray()
    }

    private class CappedStream(input: InputStream, private val max: Long) : FilterInputStream(input) {
        private var read = 0L
        private fun count(n: Int): Int {
            if (n > 0) read += n
            if (read > max) throw GitHubException("Repository archive is larger than ${max / 1_000_000} MB")
            return n
        }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
    }

    companion object {
        private val SKIP_DIRS = setOf(
            "node_modules", ".git", "build", "dist", "out", "target", "vendor", ".gradle", ".idea", ".vscode",
            "__pycache__", ".next", ".nuxt", "coverage", "venv", ".venv", "env", "Pods", "DerivedData", ".dart_tool",
            "bin", "obj", ".cache", "third_party", "external",
        )
        private val TEXT_EXT = setOf(
            "md", "mdx", "markdown", "txt", "rst", "adoc", "org",
            "kt", "kts", "java", "scala", "groovy", "gradle", "py", "pyi", "ipynb", "rb", "go", "rs", "c", "h", "cc",
            "cpp", "hpp", "cs", "fs", "swift", "m", "mm", "dart", "php", "js", "jsx", "mjs", "cjs", "ts", "tsx",
            "vue", "svelte", "astro", "html", "htm", "css", "scss", "sass", "less", "sql", "graphql", "proto",
            "sh", "bash", "zsh", "fish", "ps1", "bat", "lua", "pl", "r", "jl", "ex", "exs", "erl", "hs", "clj",
            "elm", "nim", "zig", "sol", "tf", "hcl", "nix", "json", "jsonc", "yaml", "yml", "toml", "ini", "cfg",
            "conf", "xml", "csv", "tsv", "env", "properties", "tex", "cmake", "dockerfile", "mk",
        )
        private val TEXT_NAMES = setOf(
            "readme", "license", "dockerfile", "makefile", "gemfile", "rakefile", "procfile", "cmakelists.txt",
            "skill.md", "agents.md", "claude.md", "contributing", "changelog",
        )
        private val SKIP_NAMES = setOf("package-lock.json", "yarn.lock", "pnpm-lock.yaml", "poetry.lock", "cargo.lock", "gradlew", "gradlew.bat")

        fun isWanted(path: String): Boolean {
            val segments = path.split('/')
            if (segments.dropLast(1).any { it in SKIP_DIRS || (it.startsWith(".") && it != ".github") }) return false
            val name = segments.last().lowercase()
            if (name in SKIP_NAMES || name.endsWith(".min.js") || name.endsWith(".min.css") || name.endsWith(".map")) return false
            val ext = name.substringAfterLast('.', "")
            return ext in TEXT_EXT || name in TEXT_NAMES || name.substringBefore('.') in TEXT_NAMES
        }

        fun looksBinary(bytes: ByteArray): Boolean {
            val n = minOf(bytes.size, 8000)
            for (i in 0 until n) if (bytes[i] == 0.toByte()) return true
            return false
        }

        fun isMarkdown(path: String) = path.lowercase().let { it.endsWith(".md") || it.endsWith(".mdx") || it.endsWith(".markdown") || it.endsWith(".rst") }
    }
}
