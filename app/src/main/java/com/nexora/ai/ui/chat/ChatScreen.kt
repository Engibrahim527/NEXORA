package com.nexora.ai.ui.chat

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nexora.ai.R
import com.nexora.ai.data.db.ConversationEntity
import com.nexora.ai.data.db.MessageEntity
import com.nexora.ai.knowledge.SourceRef
import com.nexora.ai.data.StreamingMessage
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Folder
import com.nexora.ai.media.AttachmentKind
import com.nexora.ai.media.AttachmentMeta
import com.nexora.ai.ui.components.MarkdownText
import com.nexora.ai.ui.components.ModelBadges
import com.nexora.ai.ui.components.ModelPickerSheet
import com.nexora.ai.ui.theme.BrandGradient
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, onOpenSettings: () -> Unit, onOpenArena: () -> Unit, onOpenKnowledge: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val currentId by vm.conversationId.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val modelsLoading by vm.modelsLoading.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotificationsOnce() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val prefs = ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("asked_notif", false)) return
        prefs.edit().putBoolean("asked_notif", true).apply()
        if (!com.nexora.ai.service.GenerationService.canNotify(ctx)) notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showPicker by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MessageEntity?>(null) }

    LaunchedEffect(toast) { toast?.let { snackbar.showSnackbar(it); vm.consumeToast() } }

    val current = vm.repo.model(settings.selectedModel)

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            HistoryDrawer(
                conversations = conversations, currentId = currentId, query = vm.searchQuery,
                onNew = { vm.newChat(); scope.launch { drawer.close() } },
                onOpen = { vm.openChat(it); scope.launch { drawer.close() } },
                onArena = { scope.launch { drawer.close() }; onOpenArena() },
                onKnowledge = { scope.launch { drawer.close() }; onOpenKnowledge() },
                onSettings = { scope.launch { drawer.close() }; onOpenSettings() },
                onDelete = vm::deleteChat, onRename = vm::renameChat, onPin = vm::togglePin,
            )
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Rounded.Menu, stringResource(R.string.history)) }
                    },
                    title = {
                        Surface(
                            onClick = { showPicker = true },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (current.vision) Text("👁 ", fontSize = 14.sp)
                                Text(
                                    if (settings.selectedModel.isBlank()) stringResource(R.string.choose_model) else current.shortName,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(max = 190.dp),
                                )
                                Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp))
                            }
                        }
                    },
                    actions = {
                        IconButton(onOpenArena) { Icon(Icons.Rounded.CompareArrows, stringResource(R.string.arena)) }
                        IconButton({ vm.newChat() }) { Icon(Icons.Rounded.EditNote, stringResource(R.string.new_chat)) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
                update?.let { u ->
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.update_available, u.version), Modifier.weight(1f), fontSize = 14.sp)
                            TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.apkUrl))) }) { Text(stringResource(R.string.download)) }
                            IconButton(vm::dismissUpdate, Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, null, Modifier.size(18.dp)) }
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    if (messages.isEmpty() && streaming == null) {
                        EmptyState(modelsCount = models.size, onSuggestion = { vm.draft.value = it }, onArena = onOpenArena, onKnowledge = onOpenKnowledge)
                    } else {
                        MessageList(
                            messages = messages, streaming = streaming, vm = vm,
                            onEdit = { editing = it },
                        )
                    }
                }
                Composer(
                    text = draft, onText = { vm.draft.value = it },
                    pending = pending, generating = streaming != null,
                    onRemove = vm::removeAttachment,
                    onAttach = vm::addAttachments,
                    onSend = { if (vm.send(draft)) { vm.draft.value = ""; askNotificationsOnce() } },
                    onStop = vm::stop,
                )
            }
        }
    }

    if (showPicker) {
        ModelPickerSheet(
            models = models, selected = setOf(settings.selectedModel), loading = modelsLoading,
            title = stringResource(R.string.choose_model),
            onRefresh = { vm.refreshModels() },
            onPick = { vm.selectModel(it.id); showPicker = false },
            onDismiss = { showPicker = false },
        )
    }

    editing?.let { msg ->
        var text by remember(msg.id) { mutableStateOf(msg.content) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.edit_message)) },
            text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3) },
            confirmButton = { TextButton({ vm.editAndResend(msg.id, text); editing = null }) { Text(stringResource(R.string.resend)) } },
            dismissButton = { TextButton({ editing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// ------------------------------------------------------------------ empty state
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyState(modelsCount: Int, onSuggestion: (String) -> Unit, onArena: () -> Unit, onKnowledge: () -> Unit) {
    val suggestions = listOf(
        Triple(Icons.Rounded.Image, R.string.sug_image_t, R.string.sug_image),
        Triple(Icons.Rounded.Videocam, R.string.sug_video_t, R.string.sug_video),
        Triple(Icons.Rounded.PictureAsPdf, R.string.sug_pdf_t, R.string.sug_pdf),
        Triple(Icons.Rounded.Code, R.string.sug_code_t, R.string.sug_code),
    )
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        item {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(BrandGradient), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.padding(8.dp))
            Text("NEXORA", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.tagline, modelsCount),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
            )
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 2) {
                suggestions.forEach { (icon, title, prompt) ->
                    val p = stringResource(prompt)
                    Surface(
                        onClick = { onSuggestion(p) }, shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.weight(1f),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(title), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                            Text(p, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item {
            Surface(
                onClick = onArena, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CompareArrows, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(stringResource(R.string.arena), fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.arena_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Surface(
                onClick = onKnowledge, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .5f),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoStories, null, tint = MaterialTheme.colorScheme.secondary)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(stringResource(R.string.knowledge), fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.knowledge_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ messages
@Composable
private fun MessageList(
    messages: List<MessageEntity>,
    streaming: StreamingMessage?,
    vm: ChatViewModel,
    onEdit: (MessageEntity) -> Unit,
) {
    val listState = rememberLazyListState()
    val total = messages.size + if (streaming != null) 1 else 0
    LaunchedEffect(total) { if (total > 0) listState.animateScrollToItem(total - 1) }
    LaunchedEffect(streaming?.content?.length) {
        if (streaming != null && total > 0 && !listState.isScrollInProgress) listState.scrollToItem(total - 1, Int.MAX_VALUE / 2)
    }
    val lastAssistantId = messages.lastOrNull { it.role == "assistant" }?.id
    LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(messages, key = { it.id }) { m ->
            if (m.role == "user") UserMessage(m, vm, onEdit)
            else AssistantMessage(
                model = m.model, content = m.content, reasoning = m.reasoning, isError = m.isError,
                sources = remember(m.sources) { vm.repo.decodeSources(m.sources) },
                footer = buildString {
                    if (m.durationMs > 0) append("%.1fs".format(m.durationMs / 1000f))
                    if (m.completionTokens > 0) append(" · ${m.completionTokens} tok")
                },
                canRegenerate = m.id == lastAssistantId && streaming == null,
                onRegenerate = { vm.regenerate() },
            )
        }
        streaming?.let { s ->
            item(key = "streaming") {
                AssistantMessage(
                    model = s.model, content = s.content, reasoning = s.reasoning, isError = false,
                    status = s.status, streaming = true, switchedFrom = s.switchedFrom, sources = s.sources,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun UserMessage(m: MessageEntity, vm: ChatViewModel, onEdit: (MessageEntity) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    val atts = remember(m.attachments) { vm.repo.decodeAttachments(m.attachments) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (atts.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                atts.forEach { AttachmentCard(it) }
            }
        }
        if (m.content.isNotBlank()) Box {
            Surface(
                shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.widthIn(max = 320.dp).combinedClickable(onClick = {}, onLongClick = { menu = true }),
            ) {
                Text(m.content, Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.copy)) }, { clipboard.setText(AnnotatedString(m.content)); menu = false },
                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) })
                DropdownMenuItem({ Text(stringResource(R.string.edit_message)) }, { onEdit(m); menu = false },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null) })
            }
        }
    }
}

@Composable
private fun AttachmentCard(a: AttachmentMeta, onRemove: (() -> Unit)? = null, processing: Boolean = false, error: Boolean = false) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box {
            if (a.thumbnail != null) {
                Box(Modifier.size(84.dp)) {
                    AsyncImage(model = File(a.thumbnail), contentDescription = a.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (a.kind != AttachmentKind.IMAGE) {
                        Surface(color = Color.Black.copy(alpha = .6f), shape = RoundedCornerShape(6.dp), modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                            Row(Modifier.padding(horizontal = 4.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(kindIcon(a.kind), null, Modifier.size(12.dp), tint = Color.White)
                                Text(" " + a.detail.substringBefore(" ·").take(14), color = Color.White, fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.padding(10.dp).widthIn(max = 200.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(kindIcon(a.kind), null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(a.detail, maxLines = 1, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (processing) CircularProgressIndicator(Modifier.size(20.dp).align(Alignment.Center), strokeWidth = 2.dp)
            if (error) Text("⚠️", Modifier.align(Alignment.Center))
            onRemove?.let {
                Surface(onClick = it, shape = CircleShape, color = Color.Black.copy(alpha = .55f), modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp)) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.remove), tint = Color.White, modifier = Modifier.padding(2.dp))
                }
            }
        }
    }
}

private fun kindIcon(k: AttachmentKind): ImageVector = when (k) {
    AttachmentKind.IMAGE -> Icons.Rounded.Image
    AttachmentKind.VIDEO -> Icons.Rounded.Videocam
    AttachmentKind.PDF -> Icons.Rounded.PictureAsPdf
    AttachmentKind.DOCUMENT -> Icons.Rounded.Description
    AttachmentKind.TEXT -> Icons.Rounded.Code
    AttachmentKind.AUDIO -> Icons.Rounded.Audiotrack
}

@Composable
private fun AssistantMessage(
    model: String,
    content: String,
    reasoning: String,
    isError: Boolean,
    footer: String = "",
    status: String = "",
    streaming: Boolean = false,
    switchedFrom: String? = null,
    sources: List<SourceRef> = emptyList(),
    canRegenerate: Boolean = false,
    onRegenerate: () -> Unit = {},
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showReasoning by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(BrandGradient), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(13.dp))
            }
            Text(
                model.substringAfter('/'), Modifier.padding(start = 8.dp), fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
            )
        }
        switchedFrom?.let {
            Text(stringResource(R.string.switched_model, it.substringAfter('/')), fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 4.dp))
        }
        if (reasoning.isNotBlank()) {
            Surface(
                onClick = { showReasoning = !showReasoning }, shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.padding(top = 6.dp),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        "🧠 " + stringResource(if (streaming && content.isBlank()) R.string.thinking else R.string.show_reasoning),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AnimatedVisibility(showReasoning) {
                        Text(reasoning, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
        if (sources.isNotEmpty()) SourcesRow(sources)
        Spacer(Modifier.padding(top = 4.dp))
        when {
            isError -> Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                Text(content, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
            content.isNotBlank() -> MarkdownText(content + if (streaming) " ▍" else "")
            streaming -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(status.ifBlank { stringResource(R.string.generating) }, Modifier.padding(start = 10.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!streaming && content.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallAction(Icons.Rounded.ContentCopy, stringResource(R.string.copy)) { clipboard.setText(AnnotatedString(content)) }
                SmallAction(Icons.Rounded.Share, stringResource(R.string.share)) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content), null))
                }
                if (canRegenerate) SmallAction(Icons.Rounded.Refresh, stringResource(R.string.regenerate), onRegenerate)
                Spacer(Modifier.weight(1f))
                if (footer.isNotBlank()) Text(footer, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcesRow(sources: List<SourceRef>) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val shown = if (expanded) sources else sources.take(4)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp),
    ) {
        shown.forEach { s ->
            Surface(
                onClick = { if (s.url.isNotBlank()) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) },
                shape = RoundedCornerShape(10.dp),
                color = if (s.kind == "skill") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (s.kind == "skill") Icons.Rounded.AutoStories else Icons.Rounded.Folder, null, Modifier.size(14.dp))
                    Text(
                        " " + if (s.kind == "skill") s.title else s.title.substringAfterLast('/'),
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp),
                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                    )
                }
            }
        }
        if (sources.size > 4 && !expanded) {
            Surface(onClick = { expanded = true }, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text("+${sources.size - 4}", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SmallAction(icon: ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(36.dp)) { Icon(icon, desc, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

// ------------------------------------------------------------------ composer
@Composable
private fun Composer(
    text: String,
    onText: (String) -> Unit,
    pending: List<PendingAttachment>,
    generating: Boolean,
    onRemove: (String) -> Unit,
    onAttach: (List<Uri>) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { if (it.isNotEmpty()) onAttach(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onAttach(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { onAttach(listOf(it)) } }
    val video = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok -> if (ok) cameraUri?.let { onAttach(listOf(it)) } }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { onText((text + " " + it).trim()) }
        }
    }
    fun newCaptureUri(ext: String): Uri {
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        val f = File(dir, "cap_${System.currentTimeMillis()}.$ext")
        return FileProvider.getUriForFile(context, context.packageName + ".files", f).also { cameraUri = it }
    }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (pending.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    items(pending, key = { it.key }) { p ->
                        val meta = p.meta ?: AttachmentMeta("", AttachmentKind.TEXT, p.name, "", 0, detail = p.error ?: "…")
                        AttachmentCard(meta, onRemove = { onRemove(p.key) }, processing = p.processing, error = p.error != null)
                    }
                }
            }
            Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(4.dp)) {
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.attach)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(stringResource(R.string.attach_media)) }, {
                                menu = false; media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            }, leadingIcon = { Icon(Icons.Rounded.Image, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.attach_files)) }, {
                                menu = false; files.launch(arrayOf("*/*"))
                            }, leadingIcon = { Icon(Icons.Rounded.AttachFile, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.attach_camera)) }, {
                                menu = false; camera.launch(newCaptureUri("jpg"))
                            }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.attach_record)) }, {
                                menu = false; video.launch(newCaptureUri("mp4"))
                            }, leadingIcon = { Icon(Icons.Rounded.Videocam, null) })
                        }
                    }
                    TextField(
                        value = text, onValueChange = onText,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp, max = 180.dp),
                        placeholder = { Text(stringResource(R.string.ask_anything)) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                    when {
                        generating -> FilledIconButton(onStop, colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)) {
                            Icon(Icons.Rounded.Stop, stringResource(R.string.stop))
                        }
                        text.isBlank() && pending.isEmpty() -> IconButton({
                            runCatching {
                                voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                            }
                        }) { Icon(Icons.Rounded.Mic, stringResource(R.string.voice)) }
                        else -> FilledIconButton(onSend, enabled = pending.none { it.processing }) {
                            Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.send))
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ drawer
@Composable
private fun HistoryDrawer(
    conversations: List<ConversationEntity>,
    currentId: Long?,
    query: kotlinx.coroutines.flow.MutableStateFlow<String>,
    onNew: () -> Unit,
    onOpen: (Long) -> Unit,
    onArena: () -> Unit,
    onKnowledge: () -> Unit,
    onSettings: () -> Unit,
    onDelete: (Long) -> Unit,
    onRename: (Long, String) -> Unit,
    onPin: (Long) -> Unit,
) {
    val q by query.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<ConversationEntity?>(null) }
    var deleting by remember { mutableStateOf<ConversationEntity?>(null) }
    ModalDrawerSheet(Modifier.width(310.dp)) {
        Column(Modifier.padding(12.dp).fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(BrandGradient), contentAlignment = Alignment.Center) {
                    Text("N", color = Color.White, fontWeight = FontWeight.Black)
                }
                Text("NEXORA", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            NavigationDrawerItem(label = { Text(stringResource(R.string.new_chat)) }, selected = false, onClick = onNew, icon = { Icon(Icons.Rounded.EditNote, null) })
            NavigationDrawerItem(label = { Text(stringResource(R.string.arena)) }, selected = false, onClick = onArena, icon = { Icon(Icons.Rounded.CompareArrows, null) })
            NavigationDrawerItem(label = { Text(stringResource(R.string.knowledge)) }, selected = false, onClick = onKnowledge, icon = { Icon(Icons.Rounded.AutoStories, null) })
            OutlinedTextField(
                q, { query.value = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.search_chats)) }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(14.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                items(conversations, key = { it.id }) { c ->
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        NavigationDrawerItem(
                            label = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            selected = c.id == currentId,
                            onClick = { onOpen(c.id) },
                            icon = if (c.pinned) ({ Icon(Icons.Rounded.PushPin, null, Modifier.size(16.dp)) }) else null,
                            badge = {
                                IconButton({ menu = true }, Modifier.size(28.dp)) { Text("⋯") }
                            },
                        )
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(stringResource(if (c.pinned) R.string.unpin else R.string.pin)) }, { onPin(c.id); menu = false }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { renaming = c; menu = false }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { deleting = c; menu = false }, leadingIcon = { Icon(Icons.Rounded.Delete, null) })
                        }
                    }
                }
            }
            HorizontalDivider()
            NavigationDrawerItem(label = { Text(stringResource(R.string.settings)) }, selected = false, onClick = onSettings, icon = { Icon(Icons.Rounded.Settings, null) })
        }
    }
    renaming?.let { c ->
        var t by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(
            onDismissRequest = { renaming = null }, title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton({ onRename(c.id, t); renaming = null }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton({ renaming = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_chat_q)) },
            text = { Text(c.title) },
            confirmButton = { TextButton({ onDelete(c.id); deleting = null }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
