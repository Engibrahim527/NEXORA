package com.nexora.ai.ui.knowledge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.db.SkillEntity
import com.nexora.ai.data.db.SourceEntity
import com.nexora.ai.knowledge.InstallKind
import com.nexora.ai.knowledge.KnowledgeInstaller
import com.nexora.ai.knowledge.Retrieval
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class KnowledgeViewModel(val repo: ChatRepository, val installer: KnowledgeInstaller) : ViewModel() {
    val sources: StateFlow<List<SourceEntity>> = repo.knowledgeDao.sources()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val skills: StateFlow<List<SkillEntity>> = repo.knowledgeDao.skills()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val installs = installer.installs
    val settings = repo.settings.state

    val url = MutableStateFlow("")
    val kind = MutableStateFlow(InstallKind.AUTO)
    val invalidUrl = MutableStateFlow(false)

    val testQuery = MutableStateFlow("")
    val testing = MutableStateFlow(false)
    val testResult = MutableStateFlow<Retrieval?>(null)
    val testEmpty = MutableStateFlow(false)

    fun install(input: String = url.value, k: InstallKind = kind.value) {
        val key = installer.install(input, k)
        invalidUrl.value = key == null
        if (key != null) url.value = ""
    }

    fun update(s: SourceEntity) = installer.update(s)
    fun delete(s: SourceEntity) = viewModelScope.launch { installer.delete(s.id) }
    fun setEnabled(s: SourceEntity, on: Boolean) = viewModelScope.launch { installer.setSourceEnabled(s, on) }
    fun setSkillEnabled(s: SkillEntity, on: Boolean) = viewModelScope.launch { installer.setSkillEnabled(s.id, on) }

    fun test() {
        val q = testQuery.value.trim()
        if (q.isBlank()) return
        testing.value = true
        testEmpty.value = false
        viewModelScope.launch {
            val s = repo.settings.current
            val r = runCatching {
                repo.knowledge.retrieve(q, "", s.selectedModel.takeIf { s.smartRouting && it.isNotBlank() }, s.knowledgeBudget)
            }.getOrNull()
            testResult.value = r
            testEmpty.value = r == null
            testing.value = false
        }
    }
}
