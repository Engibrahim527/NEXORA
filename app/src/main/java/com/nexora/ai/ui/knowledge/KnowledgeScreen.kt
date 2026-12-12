package com.nexora.ai.ui.knowledge

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.ai.R
import com.nexora.ai.data.db.SkillEntity
import com.nexora.ai.data.db.SourceEntity
import com.nexora.ai.knowledge.InstallKind
import com.nexora.ai.knowledge.InstallState

private val SUGGESTED = listOf(
    "anthropics/skills" to R.string.sug_anthropic_skills,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnowledgeScreen(vm: KnowledgeViewModel, onBack: () -> Unit) {
    val sources by vm.sources.collectAsStateWithLifecycle()
    val skills by vm.skills.collectAsStateWithLifecycle()
    val installs by vm.installs.collectAsStateWithLifecycle()
    val url by vm.url.collectAsStateWithLifecycle()
    val kind by vm.kind.collectAsStateWithLifecycle()
    val invalid by vm.invalidUrl.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<SourceEntity?>(null) }

    val skillSources = sources.filter { it.kind == "skills" }
    val repoSources = sources.filter { it.kind == "repo" }
    val skillsBySource = skills.groupBy { it.sourceId }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.knowledge)) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) } },
        )
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(stringResource(R.string.knowledge_intro), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            // ---------------- add
            item {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.add_from_github), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        OutlinedTextField(
                            url, { vm.url.value = it; vm.invalidUrl.value = false }, Modifier.fillMaxWidth(),
                            placeholder = { Text("github.com/owner/repo") }, singleLine = true, isError = invalid,
                            supportingText = { Text(stringResource(if (invalid) R.string.invalid_github_url else R.string.github_url_hint)) },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(14.dp),
                        )
                        val kinds = listOf(InstallKind.AUTO to R.string.kind_auto, InstallKind.SKILLS to R.string.kind_skills, InstallKind.REPO to R.string.kind_repo)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            kinds.forEachIndexed { i, (k, label) ->
                                SegmentedButton(kind == k, { vm.kind.value = k }, SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(stringResource(label)) }
                            }
                        }
                        Button({ vm.install() }, enabled = url.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.CloudDownload, null); Text(" " + stringResource(R.string.install))
                        }
                        Text(stringResource(R.string.suggested), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SUGGESTED) { (slug, label) ->
                                AssistChip({ vm.install(slug, InstallKind.SKILLS) }, { Text(stringResource(label)) },
                                    leadingIcon = { Icon(Icons.Rounded.AutoStories, null, Modifier.size(16.dp)) })
                            }
                        }
                    }
                }
            }
            // ---------------- installs in progress
            items(installs, key = { it.key }) { st -> InstallCard(st, onDismiss = { vm.installer.dismiss(st.key) }, onCancel = { vm.installer.cancel(st.key) }) }

            // ---------------- tabs
            item {
                TabRow(tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.tab_skills, skills.size)) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.tab_repos, repoSources.size)) })
                    Tab(tab == 2, { tab = 2 }, text = { Text(stringResource(R.string.tab_test)) })
                }
            }
            when (tab) {
                0 -> {
                    if (skillSources.isEmpty()) item { EmptyHint(stringResource(R.string.no_skills)) }
                    items(skillSources, key = { "s${it.id}" }) { src ->
                        SkillPackCard(src, skillsBySource[src.id].orEmpty(), vm, onDelete = { deleting = src })
                    }
                }
                1 -> {
                    if (repoSources.isEmpty()) item { EmptyHint(stringResource(R.string.no_repos)) }
                    items(repoSources, key = { "r${it.id}" }) { src -> RepoCard(src, vm, onDelete = { deleting = src }) }
                }
                else -> item { TestPanel(vm) }
            }
            item { KnowledgeSettings(vm) }
            item { Spacer(Modifier.padding(16.dp)) }
        }
    }

    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_source_q)) },
            text = { Text(s.title) },
            confirmButton = { TextButton({ vm.delete(s); deleting = null }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun InstallCard(st: InstallState, onDismiss: () -> Unit, onCancel: () -> Unit) {
    val color = when (st.stage) {
        InstallState.Stage.FAILED -> MaterialTheme.colorScheme.errorContainer
        InstallState.Stage.DONE -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Surface(shape = RoundedCornerShape(16.dp), color = color, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(st.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                    val msg = when (st.stage) {
                        InstallState.Stage.DOWNLOADING -> stringResource(R.string.stage_downloading, st.files)
                        InstallState.Stage.INDEXING -> stringResource(R.string.stage_indexing, st.files)
                        InstallState.Stage.DONE -> st.result?.split(':')?.let { p ->
                            if (p[0] == "skills") stringResource(R.string.installed_skills, p[1].toInt())
                            else stringResource(R.string.installed_repo, p[1].toInt())
                        }.orEmpty()
                        InstallState.Stage.FAILED -> "⚠️ " + st.error
                    }
                    Text(msg, fontSize = 13.sp)
                }
                val busy = st.stage == InstallState.Stage.DOWNLOADING || st.stage == InstallState.Stage.INDEXING
                IconButton(if (busy) onCancel else onDismiss) { Icon(Icons.Rounded.Close, null) }
            }
            if (st.stage == InstallState.Stage.DOWNLOADING || st.stage == InstallState.Stage.INDEXING) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun SourceMenu(src: SourceEntity, vm: KnowledgeViewModel, onDelete: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(src.enabled, { vm.setEnabled(src, it) })
        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, null) }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.update_source)) }, { vm.update(src); menu = false }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
            DropdownMenuItem({ Text(stringResource(R.string.open_github)) }, {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src.url))); menu = false
            }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) })
            DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { onDelete(); menu = false }, leadingIcon = { Icon(Icons.Rounded.Delete, null) })
        }
    }
}

@Composable
private fun SkillPackCard(src: SourceEntity, skills: List<SkillEntity>, vm: KnowledgeViewModel, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(skills.size <= 6) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoStories, null, tint = MaterialTheme.colorScheme.secondary)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(src.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                    Text(stringResource(R.string.skills_meta, skills.size, skills.count { it.enabled }, src.chunks), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SourceMenu(src, vm, onDelete)
            }
            if (src.description.isNotBlank()) Text(src.description, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ open = !open }) {
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                Text(stringResource(if (open) R.string.hide_skills else R.string.show_skills))
            }
            if (open) skills.forEach { s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr))
                        Text(s.description, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(s.enabled, { vm.setSkillEnabled(s, it) }, enabled = src.enabled)
                }
            }
        }
    }
}

@Composable
private fun RepoCard(src: SourceEntity, vm: KnowledgeViewModel, onDelete: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(src.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                    Text(stringResource(R.string.repo_meta, src.files, src.chunks, "%.1f".format(src.bytes / 1_000_000.0)),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SourceMenu(src, vm, onDelete)
            }
            if (src.description.isNotBlank()) Text(src.description, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.mention_hint, "@" + src.repo), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun TestPanel(vm: KnowledgeViewModel) {
    val q by vm.testQuery.collectAsStateWithLifecycle()
    val testing by vm.testing.collectAsStateWithLifecycle()
    val result by vm.testResult.collectAsStateWithLifecycle()
    val empty by vm.testEmpty.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.test_desc), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(q, { vm.testQuery.value = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.test_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(vm::test, enabled = q.isNotBlank() && !testing) { Text(stringResource(R.string.test_run)) }
            if (testing) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), strokeWidth = 2.dp)
        }
        if (empty) Text(stringResource(R.string.test_nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        result?.let { r ->
            Text(stringResource(if (r.routedByModel) R.string.routed_model else R.string.routed_lexical), fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
            r.skills.forEach { s -> Text("📘 " + s.name, fontWeight = FontWeight.Medium) }
            r.chunks.forEach { c ->
                Text("📄 ${c.path}  L${c.startLine}-${c.endLine}", fontSize = 13.sp, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
            }
            Text(stringResource(R.string.context_size, r.context.length), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun KnowledgeSettings(vm: KnowledgeViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf(s.githubToken) }
    var budget by remember(s.knowledgeBudget) { mutableStateOf(s.knowledgeBudget.toFloat()) }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.knowledge_settings), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            Toggle(stringResource(R.string.use_knowledge), stringResource(R.string.use_knowledge_desc), s.knowledgeEnabled) { v ->
                vm.repo.settings.update { it.copy(knowledgeEnabled = v) }
            }
            Toggle(stringResource(R.string.smart_routing), stringResource(R.string.smart_routing_desc), s.smartRouting) { v ->
                vm.repo.settings.update { it.copy(smartRouting = v) }
            }
            Text(stringResource(R.string.knowledge_budget, budget.toInt() / 1000), fontWeight = FontWeight.Medium)
            Slider(budget, { budget = it }, valueRange = 8_000f..80_000f, steps = 17,
                onValueChangeFinished = { vm.repo.settings.update { it.copy(knowledgeBudget = budget.toInt()) } })
            OutlinedTextField(
                token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.github_token)) },
                supportingText = { Text(stringResource(R.string.github_token_desc)) },
                visualTransformation = PasswordVisualTransformation(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            )
            if (token != s.githubToken) TextButton({ vm.repo.settings.update { it.copy(githubToken = token) } }) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
private fun Toggle(title: String, desc: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, onChange)
    }
}
