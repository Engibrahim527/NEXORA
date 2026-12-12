package com.nexora.ai.knowledge

import kotlin.math.ln

/** Parsed GitHub location. [path] may point to a folder or a single file. */
data class GitHubRef(
    val owner: String,
    val repo: String,
    val ref: String? = null,
    val path: String = "",
    val isFile: Boolean = false,
) {
    val slug get() = "$owner/$repo"
    val webUrl get() = "https://github.com/$owner/$repo" + if (ref != null || path.isNotEmpty()) "/tree/${ref ?: "HEAD"}/$path".trimEnd('/') else ""
    fun blobUrl(file: String, start: Int? = null, end: Int? = null) =
        "https://github.com/$owner/$repo/blob/${ref ?: "HEAD"}/$file" + if (start != null) "#L$start-L${end ?: start}" else ""
    fun treeUrl(dir: String) = "https://github.com/$owner/$repo/tree/${ref ?: "HEAD"}/$dir"

    companion object {
        private val NAME = Regex("^[A-Za-z0-9_.-]+$")

        /** Accepts github.com URLs (repo, /tree/, /blob/), raw.githubusercontent.com URLs and "owner/repo". */
        fun parse(input: String): GitHubRef? {
            var s = input.trim().removeSuffix("/")
            if (s.isEmpty()) return null
            s = s.substringBefore('#').substringBefore('?')
            s = s.replace(Regex("^(https?://)?(www\\.)?"), "")
            val raw = s.startsWith("raw.githubusercontent.com/")
            s = s.removePrefix("github.com/").removePrefix("raw.githubusercontent.com/")
            val parts = s.split('/').filter { it.isNotEmpty() }
            if (parts.size < 2) return null
            val owner = parts[0]
            val repo = parts[1].removeSuffix(".git")
            if (!NAME.matches(owner) || !NAME.matches(repo)) return null
            if (raw) {
                if (parts.size < 4) return null
                return GitHubRef(owner, repo, parts[2], parts.drop(3).joinToString("/"), isFile = true)
            }
            if (parts.size >= 4 && (parts[2] == "tree" || parts[2] == "blob")) {
                return GitHubRef(owner, repo, parts[3], parts.drop(4).joinToString("/"), isFile = parts[2] == "blob")
            }
            return GitHubRef(owner, repo)
        }
    }
}

/** Arabic + English aware tokenizer used for indexing and querying. */
object Tokenizer {
    private val WORD = Regex("[\\p{L}\\p{N}_]+")
    private val CAMEL = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
    private val DIACRITICS = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
    private val AR_PREFIXES = listOf("وال", "بال", "كال", "فال", "لل", "ال")
    private val AR_SUFFIXES = listOf("ات", "ون", "ين", "ها", "هم")
    private val STOP = setOf(
        // English
        "the", "and", "for", "are", "but", "not", "you", "all", "any", "can", "had", "her", "was", "one", "our", "out",
        "has", "have", "this", "that", "with", "from", "they", "will", "would", "there", "their", "what", "about",
        "which", "when", "make", "like", "how", "into", "than", "then", "them", "these", "some", "its", "also", "use",
        "using", "used", "your", "just", "please", "want", "need", "help", "tell", "give", "show", "does", "do",
        "is", "it", "in", "on", "of", "to", "be", "as", "at", "by", "or", "an", "if", "me", "my", "we", "so", "no",
        // Arabic (normalised forms)
        "في", "من", "علي", "الي", "عن", "مع", "هذا", "هذه", "ذلك", "تلك", "التي", "الذي", "الذين", "هو", "هي", "انا",
        "انت", "نحن", "هم", "كان", "كانت", "يكون", "ان", "او", "ثم", "لا", "ما", "ماذا", "كيف", "لماذا", "متي", "اين",
        "هل", "قد", "لقد", "كل", "بعض", "اي", "اريد", "ابغي", "ابي", "اعمل", "لي", "لك", "عند", "عندي", "يا", "و",
        "به", "بها", "فيه", "فيها", "حتي", "اذا", "لو", "بين", "لكن", "ايضا", "جدا", "شي", "شيء",
    )

    fun normalize(s: String) = s.lowercase()
        .replace(DIACRITICS, "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        .replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')

    private fun stem(t: String): String {
        if (t.first() in '؀'..'ۿ') {
            var w = t
            AR_PREFIXES.firstOrNull { w.startsWith(it) && w.length - it.length >= 3 }?.let { w = w.removePrefix(it) }
            AR_SUFFIXES.firstOrNull { w.endsWith(it) && w.length - it.length >= 3 }?.let { w = w.removeSuffix(it) }
            return w
        }
        return when {
            t.length > 5 && t.endsWith("ing") -> t.dropLast(3)
            t.length > 4 && t.endsWith("ies") -> t.dropLast(3) + "y"
            t.length > 4 && t.endsWith("ed") -> t.dropLast(2)
            t.length > 3 && t.endsWith("s") && !t.endsWith("ss") && !t.endsWith("us") -> t.dropLast(1)
            else -> t
        }
    }

    /** Tokens with camelCase / snake_case parts expanded, stop words removed and light stemming applied. */
    fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        // Strip Arabic diacritics/tatweel first: they are not letters and would otherwise split words.
        for (m in WORD.findAll(text.replace(DIACRITICS, ""))) {
            val word = m.value
            val pieces = word.split('_').flatMap { it.split(CAMEL) }.filter { it.isNotEmpty() }
            val norm = normalize(word.replace("_", ""))
            if (pieces.size > 1 && norm.length in 2..40) out += norm
            for (p in pieces) {
                val n = normalize(p)
                if (n.length < 2 || n.length > 40 || n in STOP) continue
                if (n.all { it.isDigit() } && n.length > 4) continue
                out += stem(n)
            }
        }
        return out
    }

    fun termSet(text: String) = tokens(text).toSet()
}

data class Chunk(val startLine: Int, val endLine: Int, val text: String)

/** Splits text into overlapping, roughly equal chunks; Markdown is split on headings when possible. */
object Chunker {
    fun chunk(text: String, markdown: Boolean, target: Int = 1800, overlapLines: Int = 6): List<Chunk> {
        val lines = text.replace("\r\n", "\n").split('\n')
        val chunks = ArrayList<Chunk>()
        var start = 0
        var size = 0
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val headingBreak = markdown && line.startsWith("#") && size > target / 3
            if ((size + line.length > target && size > 0) || headingBreak) {
                chunks += Chunk(start + 1, i, lines.subList(start, i).joinToString("\n"))
                val back = if (headingBreak) 0 else overlapLines.coerceAtMost(i - start - 1).coerceAtLeast(0)
                start = i - back
                size = lines.subList(start, i).sumOf { it.length + 1 }
            }
            size += line.length + 1
            i++
        }
        if (start < lines.size) {
            val tail = lines.subList(start, lines.size).joinToString("\n")
            if (tail.isNotBlank()) chunks += Chunk(start + 1, lines.size, tail)
        }
        return chunks.filter { it.text.isNotBlank() }
    }
}

/** Okapi BM25 over pre-tokenised documents. */
class Bm25(private val totalDocs: Int, private val avgLen: Double, private val df: (String) -> Int) {
    private val idfCache = HashMap<String, Double>()

    fun idf(term: String) = idfCache.getOrPut(term) {
        val d = df(term).toDouble()
        ln(1 + (totalDocs - d + 0.5) / (d + 0.5))
    }

    fun score(query: Collection<String>, docTokens: List<String>, k1: Double = 1.2, b: Double = 0.75): Double {
        if (docTokens.isEmpty()) return 0.0
        val tf = HashMap<String, Int>()
        for (t in docTokens) tf[t] = (tf[t] ?: 0) + 1
        val len = docTokens.size.toDouble()
        var s = 0.0
        for (q in query) {
            val f = tf[q] ?: continue
            s += idf(q) * f * (k1 + 1) / (f + k1 * (1 - b + b * len / avgLen.coerceAtLeast(1.0)))
        }
        return s
    }
}

data class ParsedSkill(val name: String, val description: String, val body: String)

object SkillParser {
    /** Reads Agent-Skills style frontmatter (name/description); falls back to the file name and first paragraph. */
    fun parse(content: String, fallbackName: String): ParsedSkill {
        val text = content.replace("\r\n", "\n").removePrefix("﻿")
        var name = ""
        var description = ""
        var body = text
        if (text.startsWith("---\n")) {
            val end = text.indexOf("\n---", 4)
            if (end > 0) {
                val front = text.substring(4, end)
                body = text.substring(end + 4).trimStart('-', '\n')
                var currentKey = ""
                for (line in front.lines()) {
                    val kv = Regex("^([A-Za-z_-]+):\\s*(.*)$").find(line)
                    if (kv != null) {
                        currentKey = kv.groupValues[1].lowercase()
                        val v = kv.groupValues[2].trim().trim('"', '\'').removePrefix(">").removePrefix("|").trim()
                        when (currentKey) { "name" -> name = v; "description" -> description = v }
                    } else if (currentKey == "description" && line.startsWith(" ")) {
                        description = (description + " " + line.trim()).trim()
                    }
                }
            }
        }
        if (name.isBlank()) name = fallbackName
        if (description.isBlank()) description = firstParagraph(body)
        return ParsedSkill(name.trim(), description.trim().take(1024), body.trim())
    }

    fun firstParagraph(md: String): String = md.lines()
        .map { it.trim() }
        .firstOrNull { it.length > 20 && !it.startsWith("#") && !it.startsWith("!") && !it.startsWith("[!") && !it.startsWith("<") && !it.startsWith("```") && !it.startsWith("|") && !it.startsWith(">") }
        ?.replace(Regex("[*_`]"), "")?.take(300).orEmpty()
}
