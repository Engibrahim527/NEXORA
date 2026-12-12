package com.nexora.ai.knowledge

import androidx.room.withTransaction
import com.nexora.ai.data.db.AppDatabase
import com.nexora.ai.data.db.ChunkEntity
import com.nexora.ai.data.db.ChunkFts
import com.nexora.ai.data.db.SkillEntity
import com.nexora.ai.data.db.SourceEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class InstallKind { AUTO, SKILLS, REPO }

data class InstallState(
    val key: String = UUID.randomUUID().toString(),
    val label: String,
    val stage: Stage = Stage.DOWNLOADING,
    val files: Int = 0,
    val error: String? = null,
    val result: String? = null,
) {
    enum class Stage { DOWNLOADING, INDEXING, DONE, FAILED }
}

/** Installs GitHub skills and repositories once, storing them locally and indexing them for retrieval. */
class KnowledgeInstaller(
    private val db: AppDatabase,
    private val fetcher: GitHubFetcher,
    private val scope: CoroutineScope,
    private val appContext: android.content.Context? = null,
) {
    private val dao = db.knowledge()
    private val _installs = MutableStateFlow<List<InstallState>>(emptyList())
    val installs: StateFlow<List<InstallState>> = _installs.asStateFlow()
    private val jobs = HashMap<String, Job>()

    fun dismiss(key: String) = _installs.update { l -> l.filterNot { it.key == key } }

    fun cancel(key: String) { jobs.remove(key)?.cancel(); com.nexora.ai.service.KeepAlive.release("install:$key"); dismiss(key) }

    /** Starts installation in the app scope so it continues while the user navigates. */
    fun install(input: String, kind: InstallKind, existingId: Long? = null): String? {
        val ref = GitHubRef.parse(input) ?: return null
        val state = InstallState(label = ref.slug + (if (ref.path.isNotEmpty()) "/" + ref.path else ""))
        _installs.update { it + state }
        appContext?.let { com.nexora.ai.service.KeepAlive.acquire(it, "install:" + state.key, "⬇ " + state.label) }
        jobs[state.key] = scope.launch {
            try {
                val summary = installNow(ref, kind, existingId) { stage, files ->
                    patch(state.key) { it.copy(stage = stage, files = files) }
                }
                patch(state.key) { it.copy(stage = InstallState.Stage.DONE, result = summary) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                patch(state.key) { it.copy(stage = InstallState.Stage.FAILED, error = e.message ?: e.javaClass.simpleName) }
            } finally {
                jobs.remove(state.key)
                com.nexora.ai.service.KeepAlive.release("install:" + state.key)
            }
        }
        return state.key
    }

    fun update(source: SourceEntity) = install(source.url, if (source.kind == "skills") InstallKind.SKILLS else InstallKind.REPO, source.id)

    private fun patch(key: String, f: (InstallState) -> InstallState) =
        _installs.update { l -> l.map { if (it.key == key) f(it) else it } }

    suspend fun installNow(
        ref: GitHubRef,
        kind: InstallKind,
        existingId: Long? = null,
        progress: (InstallState.Stage, Int) -> Unit = { _, _ -> },
    ): String {
        val files = if (ref.isFile) listOf(fetcher.fetchFile(ref)) else fetcher.fetchRepo(ref) { progress(InstallState.Stage.DOWNLOADING, it) }
        if (files.isEmpty()) throw GitHubException("No readable text files found in ${ref.slug}")
        progress(InstallState.Stage.INDEXING, files.size)

        val skillDirs = files.filter { it.path.substringAfterLast('/').equals("SKILL.md", true) }
            .map { it.path.substringBeforeLast('/', "") }
        val resolvedKind = when (kind) {
            InstallKind.SKILLS -> "skills"
            InstallKind.REPO -> "repo"
            InstallKind.AUTO -> if (skillDirs.isNotEmpty() || (ref.isFile && GitHubFetcher.isMarkdown(ref.path))) "skills" else "repo"
        }
        val plan = planSkills(files, skillDirs, resolvedKind, ref)
        if (resolvedKind == "skills" && plan.isEmpty())
            throw GitHubException("No SKILL.md found in ${ref.slug} — add it as a repository instead")

        val readme = files.firstOrNull { it.path.substringAfterLast('/').lowercase().startsWith("readme") && it.path.count { c -> c == '/' } <= ref.path.count { c -> c == '/' } + 1 }
        val description = readme?.let { SkillParser.firstParagraph(it.text) }
            ?: plan.singleOrNull()?.skill?.description.orEmpty()

        var chunkCount = 0
        val sourceId = db.withTransaction {
            val previous = existingId?.let { dao.source(it) } ?: dao.findSource(ref.owner, ref.repo, ref.path, resolvedKind)
            val disabledSkills = previous?.let { p -> dao.skillsOf(p.id).filterNot { it.enabled }.map { it.name }.toSet() }.orEmpty()
            previous?.let { p -> dao.deleteFtsOf(p.id); dao.deleteChunksOf(p.id); dao.deleteSkillsOf(p.id) }

            val base = SourceEntity(
                id = previous?.id ?: 0, kind = resolvedKind, url = if (ref.isFile) ref.blobUrl(ref.path) else ref.webUrl,
                owner = ref.owner, repo = ref.repo, ref = ref.ref, path = ref.path,
                title = if (ref.path.isEmpty()) ref.slug else "${ref.slug}/${ref.path}",
                description = description, enabled = previous?.enabled ?: true,
                installedAt = previous?.installedAt ?: System.currentTimeMillis(),
            )
            val sid = if (previous != null) { dao.update(base); previous.id } else dao.insert(base)

            // Skills
            val skillIdsByDir = HashMap<String, Long>()
            for (p in plan) {
                val id = dao.insert(SkillEntity(sourceId = sid, name = p.skill.name, description = p.skill.description,
                    body = p.skill.body, path = p.dir, enabled = p.skill.name !in disabledSkills))
                skillIdsByDir[p.dir] = id
            }

            // Chunks: every file for repos; reference files (everything except SKILL.md) for skills.
            val batch = ArrayList<Pair<ChunkEntity, String>>()
            suspend fun flush() {
                if (batch.isEmpty()) return
                val ids = dao.insertChunks(batch.map { it.first })
                dao.insertFts(ids.mapIndexed { i, id -> ChunkFts(id, batch[i].second) })
                chunkCount += ids.size
                batch.clear()
            }
            for (f in files) {
                val isSkillFile = f.path.substringAfterLast('/').equals("SKILL.md", true)
                val skillId = skillIdsByDir.entries.filter { (dir, _) -> dir.isEmpty() || f.path.startsWith("$dir/") }
                    .maxByOrNull { it.key.length }?.value
                if (resolvedKind == "skills" && (skillId == null || isSkillFile)) continue
                for (c in Chunker.chunk(f.text, GitHubFetcher.isMarkdown(f.path))) {
                    val terms = (Tokenizer.tokens(f.path) + Tokenizer.tokens(c.text)).joinToString(" ")
                    batch += ChunkEntity(sourceId = sid, skillId = skillId, path = f.path, startLine = c.startLine, endLine = c.endLine, text = c.text) to terms
                    if (batch.size >= 200) flush()
                }
            }
            flush()
            dao.update(base.copy(id = sid, files = files.size, chunks = chunkCount, bytes = files.sumOf { it.text.length.toLong() },
                skills = plan.size, updatedAt = System.currentTimeMillis()))
            sid
        }
        return if (resolvedKind == "skills") "skills:${plan.size}:$sourceId" else "repo:${files.size}:$sourceId"
    }

    private data class PlannedSkill(val dir: String, val skill: ParsedSkill)

    private fun planSkills(files: List<RepoFile>, skillDirs: List<String>, kind: String, ref: GitHubRef): List<PlannedSkill> {
        if (kind != "skills") return emptyList()
        if (skillDirs.isNotEmpty()) {
            return skillDirs.mapNotNull { dir ->
                val f = files.first { it.path.substringBeforeLast('/', "") == dir && it.path.substringAfterLast('/').equals("SKILL.md", true) }
                PlannedSkill(dir, SkillParser.parse(f.text, dir.substringAfterLast('/').ifBlank { ref.repo }))
            }.filterNot { it.dir.endsWith("template") && it.skill.name.contains("template", true) }
        }
        // A single Markdown file (or a folder of Markdown files without SKILL.md) installed as skills.
        return files.filter { GitHubFetcher.isMarkdown(it.path) && !it.path.substringAfterLast('/').lowercase().startsWith("readme") }
            .ifEmpty { files.filter { GitHubFetcher.isMarkdown(it.path) } }
            .take(200)
            .map { f -> PlannedSkill(f.path, SkillParser.parse(f.text, f.path.substringAfterLast('/').substringBeforeLast('.'))) }
    }

    suspend fun delete(sourceId: Long) = db.withTransaction {
        dao.deleteFtsOf(sourceId); dao.deleteChunksOf(sourceId); dao.deleteSkillsOf(sourceId); dao.deleteSource(sourceId)
    }

    suspend fun setSourceEnabled(source: SourceEntity, enabled: Boolean) = dao.update(source.copy(enabled = enabled))
    suspend fun setSkillEnabled(id: Long, enabled: Boolean) = dao.setSkillEnabled(id, enabled)
}
