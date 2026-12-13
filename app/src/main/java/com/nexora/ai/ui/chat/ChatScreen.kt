package com.nexora.ai.ui.chat

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowUpward
import com.nexora.ai.data.api.modelLabel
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
                        if (settings.autoMode) {
                            val title = conversations.firstOrNull { it.id == currentId }?.title
                            Text(
                                title ?: "NEXORA", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontSize = 16.sp, fontWeight = FontWeight.Medium,
                                fontFamily = if (title == null) FontFamily.Serif else FontFamily.Default,
                                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                            )
                        } else Surface(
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
                        EmptyState()
                    } else {
                        MessageList(
                            messages = messages, streaming = streaming, vm = vm,
                            onEdit = { editing = it },
                        )
                    }
                }
                if (messages.isEmpty() && streaming == null && draft.isBlank()) {
                    SuggestionChips { vm.draft.value = it }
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
@Composable
private fun EmptyState() {
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        SparkMark(44.dp)
        Text(
            stringResource(if (hour in 4..11) R.string.greeting_morning else R.string.greeting_evening),
            fontFamily = FontFamily.Serif, fontSize = 32.sp, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 18.dp),
        )
        Text(
            stringResource(R.string.greeting_sub), fontFamily = FontFamily.Serif, fontSize = 20.sp, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** NEXORA's mark: a soft copper spark. */
@Composable
private fun SparkMark(size: androidx.compose.ui.unit.Dp, pulsing: Boolean = false) {
    val scale = if (pulsing) {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "spark")
        t.animateFloat(
            0.82f, 1.08f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween<Float>(700), androidx.compose.animation.core.RepeatMode.Reverse,
            ), label = "s",
        ).value
    } else 1f
    Icon(
        Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale; rotationZ = if (pulsing) (scale - 1f) * 90f else 0f },
    )
}

@Composable
private fun SuggestionChips(onPick: (String) -> Unit) {
    val chips = listOf(
        R.string.chip_image to R.string.chip_image_p, R.string.chip_write to R.string.chip_write_p,
        R.string.chip_code to R.string.chip_code_p, R.string.chip_learn to R.string.chip_learn_p,
        R.string.chip_analyze to R.string.chip_analyze_p,
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 4.dp),
    ) {
        items(chips) { (label, prompt) ->
            val p = stringResource(prompt)
            Surface(
                onClick = { onPick(if (p.endsWith("…") || p.endsWith(".")) p else "$p ") },
                shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(stringResource(label), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 14.sp)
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
                images = remember(m.attachments) { vm.repo.decodeAttachments(m.attachments) },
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
                    images = s.images, task = s.task,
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
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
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
    images: List<AttachmentMeta> = emptyList(),
    task: com.nexora.ai.data.brain.Task? = null,
    canRegenerate: Boolean = false,
    onRegenerate: () -> Unit = {},
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showReasoning by remember { mutableStateOf(false) }
    var fullImage by remember { mutableStateOf<AttachmentMeta?>(null) }
    val speaking by Speech.speakingText.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        switchedFrom?.let {
            Text(stringResource(R.string.switched_model, modelLabel(it)), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (reasoning.isNotBlank()) {
            Surface(
                onClick = { showReasoning = !showReasoning }, shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.padding(bottom = 6.dp),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(if (streaming && content.isBlank()) R.string.thinking else R.string.show_reasoning),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AnimatedVisibility(showReasoning) {
                        Text(reasoning, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
        if (sources.isNotEmpty()) SourcesRow(sources)
        images.forEach { img ->
            img.thumbnail?.let { path ->
                AsyncImage(
                    model = File(path), contentDescription = content, contentScale = ContentScale.FillWidth,
                    modifier = Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { fullImage = img },
                )
            }
        }
        when {
            isError -> Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                Text(content, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
            content.isNotBlank() -> MarkdownText(content + if (streaming) " ▍" else "")
        }
        if (streaming && images.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                SparkMark(22.dp, pulsing = true)
                if (content.isBlank()) Text(
                    status.takeIf { it.isNotBlank() && !it.startsWith("🎨") } ?: stringResource(taskLabel(task)),
                    Modifier.padding(start = 10.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!streaming && (content.isNotBlank() || images.isNotEmpty())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallAction(Icons.Rounded.ContentCopy, stringResource(R.string.copy)) { clipboard.setText(AnnotatedString(content)) }
                if (images.isEmpty() && !isError) {
                    val reading = speaking == content
                    SmallAction(if (reading) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp, stringResource(if (reading) R.string.stop_reading else R.string.read_aloud)) {
                        if (reading) Speech.stop() else Speech.speak(context, content)
                    }
                }
                SmallAction(Icons.Rounded.Share, stringResource(if (images.isEmpty()) R.string.share else R.string.save_image)) {
                    if (images.isEmpty()) {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content), null))
                    } else shareImage(context, images.first())
                }
                if (canRegenerate) SmallAction(Icons.Rounded.Refresh, stringResource(R.string.regenerate), onRegenerate)
                Spacer(Modifier.weight(1f))
                Text(
                    listOf(modelLabel(model), footer).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.widthIn(max = 200.dp),
                )
            }
        }
    }
    fullImage?.let { img ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { fullImage = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { fullImage = null }, contentAlignment = Alignment.Center) {
                AsyncImage(model = File(img.thumbnail!!), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                IconButton({ shareImage(context, img) }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)) {
                    Icon(Icons.Rounded.Share, stringResource(R.string.save_image), tint = Color.White)
                }
            }
        }
    }
}

private fun taskLabel(task: com.nexora.ai.data.brain.Task?): Int = when (task) {
    com.nexora.ai.data.brain.Task.CODE -> R.string.task_code
    com.nexora.ai.data.brain.Task.REASONING -> R.string.task_reasoning
    com.nexora.ai.data.brain.Task.VISION -> R.string.task_vision
    com.nexora.ai.data.brain.Task.LONG -> R.string.task_long
    com.nexora.ai.data.brain.Task.IMAGE -> R.string.task_image
    else -> R.string.task_chat
}

private fun shareImage(context: android.content.Context, img: AttachmentMeta) {
    val path = img.thumbnail ?: return
    runCatching {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(path))
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null,
            )
        )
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
            Surface(
                shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 2.dp,
            ) {
                Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                    TextField(
                        value = text, onValueChange = onText,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp, max = 200.dp),
                        placeholder = { Text(stringResource(R.string.ask_anything)) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Surface(
                                onClick = { menu = true }, shape = CircleShape, color = Color.Transparent,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.padding(4.dp).size(36.dp),
                            ) { Icon(Icons.Rounded.Add, stringResource(R.string.attach), Modifier.padding(7.dp)) }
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
                        Spacer(Modifier.weight(1f))
                        IconButton({
                            runCatching {
                                voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                            }
                        }) { Icon(Icons.Rounded.Mic, stringResource(R.string.voice), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        when {
                            generating -> FilledIconButton(onStop, Modifier.size(38.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.onSurface)) {
                                Icon(Icons.Rounded.Stop, stringResource(R.string.stop), Modifier.size(20.dp))
                            }
                            else -> FilledIconButton(
                                onSend, Modifier.size(38.dp),
                                enabled = (text.isNotBlank() || pending.isNotEmpty()) && pending.none { it.processing },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, stringResource(R.string.send), Modifier.size(20.dp))
                            }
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
