package com.nexora.ai.knowledge

import com.nexora.ai.data.api.ApiClient
import com.nexora.ai.data.api.ApiMessage
import com.nexora.ai.data.db.ChunkEntity
import com.nexora.ai.data.db.KnowledgeDao
import com.nexora.ai.data.db.SkillEntity
import com.nexora.ai.data.db.SourceEntity
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A skill or file used to answer, shown under the message and stored with it. */
@Serializable
data class SourceRef(val kind: String, val title: String, val subtitle: String = "", val url: String = "")

data class Retrieval(
    val context: String,
    val sources: List<SourceRef>,
    val skills: List<SkillEntity>,
    val chunks: List<ChunkEntity>,
    val routedByModel: Boolean,
)

/**
 * Decides, per question, which installed skills and repository excerpts are relevant:
 *  1. explicit @mentions are always included,
 *  2. a fast "router" call to the chat model reads the skill/repo catalogue and returns relevant
 *     skills, repos and English+original keywords (bridges Arabic questions to English code/docs),
 *  3. BM25 full-text ranking over the local index picks the best skill and code/doc excerpts,
 *  4. everything is packed into a size budget and injected as system context.
 */
class KnowledgeEngine(private val dao: KnowledgeDao, private val api: ApiClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun hasKnowledge() = dao.enabledSources().isNotEmpty()

    suspend fun retrieve(
        query: String,
        previous: String,
        routerModel: String?,
        budgetChars: Int,
        onStatus: suspend (String) -> Unit = {},
    ): Retrieval? {
        val sources = dao.enabledSources()
        if (sources.isEmpty() || query.isBlank() && previous.isBlank()) return null
        val sourceById = sources.associateBy { it.id }
        val skills = dao.enabledSkills()
        val repos = sources.filter { it.kind == "repo" }

        // 1. @mentions
        val lowerQuery = query.lowercase()
        val forcedSkills = skills.filter { lowerQuery.contains("@" + it.name.lowercase()) }
        val forcedRepos = repos.filter { lowerQuery.contains("@" + it.repo.lowercase()) || lowerQuery.contains(it.slugOf().lowercase()) }

        // Lexical skill scores (also used to shortlist the router catalogue).
        val queryTerms = Tokenizer.termSet("$query ${previous.take(400)}")
        val skillScores = scoreSkills(skills, queryTerms)

        // 2. Router
        var routed: RouterResult? = null
        if (routerModel != null && (skills.isNotEmpty() || repos.isNotEmpty())) {
            onStatus("🧭")
            routed = withTimeoutOrNull(25_000) { runCatching { route(routerModel, query, previous, skills, skillScores, repos) }.getOrNull() }
        }

        // 3a. Choose skills
        val chosenSkills = LinkedHashSet<SkillEntity>()
        chosenSkills += forcedSkills
        if (routed != null) {
            routed.skills.forEach { n -> skills.firstOrNull { it.name.equals(n, true) }?.let(chosenSkills::add) }
            if (chosenSkills.isEmpty()) skillScores.firstOrNull()?.takeIf { it.second >= STRONG_SKILL }?.let { chosenSkills += it.first }
        } else {
            val top = skillScores.firstOrNull()?.second ?: 0.0
            skillScores.filter { it.second >= MIN_SKILL && it.second >= top * 0.5 }.take(2).forEach { chosenSkills += it.first }
        }
        val finalSkills = chosenSkills.take(3)

        // 3b. Rank excerpts from repositories + the chosen skills' reference files.
        onStatus("📚")
        val terms = (queryTerms + routed?.keywords.orEmpty().flatMap { Tokenizer.tokens(it) }).filter { it.length >= 2 }.toSet().take(40)
        val preferredRepos = (routed?.repos.orEmpty() + forcedRepos.map { it.id }).toSet()
        val allowedSkillIds = finalSkills.map { it.id }.toSet()
        val chunks = rankChunks(terms, sourceById, allowedSkillIds, preferredRepos)

        if (finalSkills.isEmpty() && chunks.isEmpty()) return null
        return pack(finalSkills, chunks, sourceById, budgetChars, routed != null)
    }

    private fun SourceEntity.slugOf() = "$owner/$repo"

    private fun scoreSkills(skills: List<SkillEntity>, terms: Set<String>): List<Pair<SkillEntity, Double>> {
        if (skills.isEmpty() || terms.isEmpty()) return emptyList()
        val docs = skills.map { s ->
            val name = Tokenizer.tokens(s.name.replace('-', ' '))
            s to (name + name + name + Tokenizer.tokens(s.description) + Tokenizer.tokens(s.description) + Tokenizer.tokens(s.body.take(2500)))
        }
        val df = HashMap<String, Int>()
        docs.forEach { (_, toks) -> toks.toSet().forEach { df[it] = (df[it] ?: 0) + 1 } }
        val bm = Bm25(docs.size, docs.map { it.second.size }.average(), { df[it] ?: 0 })
        return docs.map { (s, toks) -> s to bm.score(terms, toks) }.filter { it.second > 0 }.sortedByDescending { it.second }
    }

    private suspend fun rankChunks(
        terms: Collection<String>,
        sources: Map<Long, SourceEntity>,
        allowedSkillIds: Set<Long>,
        preferredRepos: Set<Long>,
    ): List<ChunkEntity> {
        val safe = terms.map { it.filter { c -> c.isLetterOrDigit() || c == '_' } }.filter { it.length >= 2 }.distinct()
        if (safe.isEmpty()) return emptyList()
        val matchQuery = safe.joinToString(" OR ") { if (it.length >= 4) "$it*" else it }
        val ids = runCatching { dao.match(matchQuery, 600) }.getOrDefault(emptyList())
        if (ids.isEmpty()) return emptyList()
        val candidates = ids.chunked(500).flatMap { dao.chunks(it) }.filter { c ->
            val src = sources[c.sourceId] ?: return@filter false
            if (src.kind == "skills") c.skillId in allowedSkillIds else true
        }
        if (candidates.isEmpty()) return emptyList()

        val total = dao.chunkCount().coerceAtLeast(1)
        val dfCache = HashMap<String, Int>()
        for (t in safe) dfCache[t] = runCatching { dao.docFreq(if (t.length >= 4) "$t*" else t) }.getOrDefault(1)
        val tokenized = candidates.map { it to Tokenizer.tokens(it.text) }
        val bm = Bm25(total, tokenized.map { it.second.size }.average(), { t -> dfCache[t] ?: dfCache.entries.firstOrNull { t.startsWith(it.key) }?.value ?: 1 })

        val scored = tokenized.map { (c, toks) ->
            // Prefix-aware: a query term matches document tokens that start with it.
            val expanded = toks.map { tok -> safe.firstOrNull { q -> q.length >= 4 && tok.startsWith(q) } ?: tok }
            var s = bm.score(safe, expanded)
            val pathTokens = Tokenizer.termSet(c.path)
            s += safe.count { it in pathTokens } * 1.5
            if (c.sourceId in preferredRepos) s *= 1.6
            if (c.skillId != null) s *= 1.3
            val name = c.path.substringAfterLast('/').lowercase()
            if (name.startsWith("readme") || name.endsWith(".md")) s *= 1.1
            c to s
        }.filter { it.second > 0 }.sortedByDescending { it.second }
        val top = scored.firstOrNull()?.second ?: return emptyList()
        val perFile = HashMap<String, Int>()
        return scored.filter { it.second >= top * 0.25 }
            .filter { (c, _) -> val k = "${c.sourceId}:${c.path}"; (perFile[k] ?: 0).let { n -> perFile[k] = n + 1; n < 3 } }
            .take(14).map { it.first }
    }

    private fun pack(
        skills: List<SkillEntity>,
        chunks: List<ChunkEntity>,
        sources: Map<Long, SourceEntity>,
        budget: Int,
        routed: Boolean,
    ): Retrieval {
        val sb = StringBuilder()
        val refs = ArrayList<SourceRef>()
        sb.append("# NEXORA knowledge base\n")
        sb.append("The user installed the following skills and repositories. They were selected as relevant to the current request. ")
        sb.append("Follow the instructions of any skill below when it applies. Use the repository excerpts as ground truth and cite them ")
        sb.append("as `owner/repo/path:Lstart-Lend`. If they are not enough to answer, say what is missing instead of guessing.\n\n")

        val skillBudget = if (chunks.isEmpty()) budget else (budget * 0.55).toInt()
        val perSkill = (skillBudget / skills.size.coerceAtLeast(1)).coerceAtLeast(2000)
        for (s in skills) {
            val src = sources[s.sourceId]
            sb.append("## Skill: ${s.name}").append(src?.let { " (from ${it.owner}/${it.repo})" } ?: "").append('\n')
            sb.append("_When to use:_ ").append(s.description).append("\n\n")
            sb.append(if (s.body.length > perSkill) s.body.take(perSkill) + "\n[… skill truncated]" else s.body).append("\n\n")
            refs += SourceRef("skill", s.name, src?.let { "${it.owner}/${it.repo}" }.orEmpty(),
                src?.let { GitHubRef(it.owner, it.repo, it.ref).treeUrl(s.path) }.orEmpty())
        }

        if (chunks.isNotEmpty()) {
            sb.append("## Repository excerpts\n")
            for (c in chunks) {
                if (sb.length > budget) break
                val src = sources[c.sourceId] ?: continue
                val lang = c.path.substringAfterLast('.', "").takeIf { it.length in 1..6 }.orEmpty()
                val room = budget - sb.length
                val text = if (c.text.length > room) c.text.take(room.coerceAtLeast(400)) else c.text
                sb.append("### ${src.owner}/${src.repo}/${c.path}:L${c.startLine}-L${c.endLine}\n```$lang\n$text\n```\n\n")
                val gh = GitHubRef(src.owner, src.repo, src.ref)
                if (refs.none { it.kind == "file" && it.title == c.path && it.subtitle == "${src.owner}/${src.repo}" }) {
                    refs += SourceRef("file", c.path, "${src.owner}/${src.repo}", gh.blobUrl(c.path, c.startLine, c.endLine))
                }
            }
        }
        return Retrieval(sb.toString(), refs, skills, chunks, routed)
    }

    // ------------------------------------------------------------------ router
    data class RouterResult(val skills: List<String>, val repos: List<Long>, val keywords: List<String>)

    private suspend fun route(
        model: String,
        query: String,
        previous: String,
        skills: List<SkillEntity>,
        skillScores: List<Pair<SkillEntity, Double>>,
        repos: List<SourceEntity>,
    ): RouterResult? {
        // Large catalogues: the lexically closest skills first, capped to keep the router call fast.
        val ordered = (skillScores.map { it.first } + skills).distinctBy { it.id }.take(MAX_ROUTER_SKILLS)
        val catalog = buildString {
            append("User request:\n").append(query.take(2000)).append("\n\n")
            if (previous.isNotBlank()) append("Previous user message (context):\n").append(previous.take(500)).append("\n\n")
            if (ordered.isNotEmpty()) {
                append("Installed skills (name: when to use):\n")
                ordered.forEach { append("- ").append(it.name).append(": ").append(it.description.take(220).replace('\n', ' ')).append('\n') }
                append('\n')
            }
            if (repos.isNotEmpty()) {
                append("Installed repositories ([id] name: description):\n")
                repos.forEach { append("- [").append(it.id).append("] ").append(it.owner).append('/').append(it.repo)
                    .append(": ").append(it.description.take(200).replace('\n', ' ')).append('\n') }
            }
        }
        val reply = api.complete(model, listOf(ApiMessage("system", ROUTER_PROMPT), ApiMessage("user", catalog)), 0f)
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = json.parseToJsonElement(reply.substring(start, end + 1)) as? JsonObject ?: return null
        fun strings(k: String) = (obj[k] as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()
        val repoIds = (obj["repos"] as? JsonArray)?.mapNotNull { el ->
            runCatching { el.jsonPrimitive.longOrNull ?: el.jsonPrimitive.contentOrNull?.trim('[', ']')?.toLongOrNull() }.getOrNull()
        }.orEmpty()
        return RouterResult(strings("skills"), repoIds, strings("keywords"))
    }

    companion object {
        private const val MIN_SKILL = 2.5
        private const val STRONG_SKILL = 7.0
        private const val MAX_ROUTER_SKILLS = 120
        const val ROUTER_PROMPT =
            "You are a retrieval router for an AI assistant. Given the user's request and the catalogue of installed " +
                "skills and repositories, decide what is relevant. Reply with ONLY one JSON object, no prose:\n" +
                "{\"skills\":[\"exact skill names\"],\"repos\":[repo ids as numbers],\"keywords\":[\"...\"]}\n" +
                "Rules: choose a skill only if its 'when to use' clearly matches the request (0-3 skills). Choose repos " +
                "whose code or docs could help. keywords: 6-15 search terms in English AND in the user's language: " +
                "technical synonyms, likely function/class/file/API names and concepts. Use empty arrays when nothing fits."
    }
}
