package com.nexora.ai

import android.app.Application
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.SettingsStore
import com.nexora.ai.data.db.AppDatabase
import com.nexora.ai.knowledge.GitHubFetcher
import com.nexora.ai.knowledge.KnowledgeInstaller
import com.nexora.ai.media.AttachmentProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NexoraApp : Application() {
    lateinit var repo: ChatRepository
        private set
    lateinit var installer: KnowledgeInstaller
        private set
    lateinit var generator: com.nexora.ai.data.GenerationManager
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.create(this)
        val settings = SettingsStore(this)
        repo = ChatRepository(this, settings, db.dao(), AttachmentProcessor(this), db.knowledge())
        installer = KnowledgeInstaller(db, GitHubFetcher({ settings.current.githubToken }), appScope, this)
        generator = com.nexora.ai.data.GenerationManager(this, repo, appScope)
        com.nexora.ai.service.GenerationService.createChannels(this)
        // Remove attachment folders that no message references any more.
        appScope.launch {
            runCatching {
                val keep = db.dao().allAttachmentJson().flatMap { repo.decodeAttachments(it) }.map { it.id }.toSet()
                repo.processor.cleanup(keep)
            }
        }
    }
}
