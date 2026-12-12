package com.nexora.ai

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexora.ai.ui.chat.ChatScreen
import com.nexora.ai.ui.chat.ChatViewModel
import com.nexora.ai.ui.compare.ArenaScreen
import com.nexora.ai.ui.compare.ArenaViewModel
import com.nexora.ai.ui.knowledge.KnowledgeScreen
import com.nexora.ai.ui.knowledge.KnowledgeViewModel
import com.nexora.ai.ui.settings.SettingsScreen
import com.nexora.ai.ui.theme.NexoraTheme

enum class Screen { Chat, Arena, Settings, Knowledge }

class MainActivity : ComponentActivity() {
    private var chatVm: ChatViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val repo = (application as NexoraApp).repo

        setContent {
            val settings by repo.settings.state.collectAsStateWithLifecycle()
            val vm: ChatViewModel = viewModel { ChatViewModel(repo, (application as NexoraApp).generator) }
            val arenaVm: ArenaViewModel = viewModel { ArenaViewModel(repo, applicationContext) }
            val knowledgeVm: KnowledgeViewModel = viewModel { KnowledgeViewModel(repo, (application as NexoraApp).installer) }
            chatVm = vm
            var screen by rememberSaveable {
                mutableStateOf(if (settings.isConfigured) Screen.Chat else Screen.Settings)
            }
            if (savedInstanceState == null && intent != null) {
                handleShare(intent)
                intent = null
            }
            NexoraTheme(settings.theme) {
                BackHandler(enabled = screen != Screen.Chat && settings.isConfigured) { screen = Screen.Chat }
                AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
                    when (s) {
                        Screen.Chat -> ChatScreen(
                            vm, onOpenSettings = { screen = Screen.Settings }, onOpenArena = { screen = Screen.Arena },
                            onOpenKnowledge = { screen = Screen.Knowledge },
                        )
                        Screen.Knowledge -> KnowledgeScreen(knowledgeVm, onBack = { screen = Screen.Chat })
                        Screen.Arena -> ArenaScreen(arenaVm, onBack = { screen = Screen.Chat })
                        Screen.Settings -> SettingsScreen(repo, onBack = {
                            if (repo.settings.current.isConfigured) {
                                screen = Screen.Chat
                                if (repo.models.value.isEmpty()) vm.refreshModels()
                            }
                        })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Receives content shared from other apps (gallery, files, browser...). */
    private fun handleShare(intent: Intent) {
        val vm = chatVm ?: return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> intent.parcelable<Uri>(Intent.EXTRA_STREAM)?.let(uris::add)
            Intent.ACTION_SEND_MULTIPLE -> intent.parcelableList<Uri>(Intent.EXTRA_STREAM)?.let(uris::addAll)
            else -> return
        }
        vm.newChat()
        if (uris.isNotEmpty()) vm.addAttachments(uris)
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.draft.value = it }
    }
}

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.parcelable(key: String): T? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, T::class.java) else getParcelableExtra(key)

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.parcelableList(key: String): List<T>? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(key, T::class.java) else getParcelableArrayListExtra(key)
