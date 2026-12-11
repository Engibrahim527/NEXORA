package com.nexora.ai.ui.compare

import android.content.Intent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.ai.R
import com.nexora.ai.ui.components.MarkdownText
import com.nexora.ai.ui.components.ModelPickerSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArenaScreen(vm: ArenaViewModel, onBack: () -> Unit) {
    val models by vm.models.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val prompt by vm.prompt.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val synthesis by vm.synthesis.collectAsStateWithLifecycle()
    val settings by vm.repo.settings.state.collectAsStateWithLifecycle()
    var picker by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(models) { vm.ensureDefaults() }
    val running = results.any { !it.done } || (synthesis?.done == false)

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.arena)) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) } },
            actions = { IconButton({ picker = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.choose_models)) } },
        )
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(stringResource(R.string.arena_desc), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    items(models, key = { it.id }) { m ->
                        FilterChip(m.id in selected, { vm.toggle(m.id) }, { Text(m.shortName, maxLines = 1) })
                    }
                }
                OutlinedTextField(
                    prompt, { vm.prompt.value = it }, Modifier.fillMaxWidth(), minLines = 3,
                    placeholder = { Text(stringResource(R.string.arena_prompt)) }, shape = RoundedCornerShape(16.dp),
                )
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (running) Button(vm::stop) { Icon(Icons.Rounded.Stop, null); Text(" " + stringResource(R.string.stop)) }
                    else Button(vm::run, enabled = prompt.isNotBlank() && selected.isNotEmpty()) {
                        Icon(Icons.Rounded.PlayArrow, null); Text(" " + stringResource(R.string.arena_run, selected.size))
                    }
                    if (results.count { it.done && it.error == null && it.content.isNotBlank() } >= 2 && !running) {
                        FilledTonalButton({ vm.synthesize(settings.selectedModel.ifBlank { results.first().model }) }) {
                            Icon(Icons.Rounded.AutoAwesome, null); Text(" " + stringResource(R.string.synthesize))
                        }
                    }
                }
            }
            synthesis?.let { s -> item(key = "syn") { ResultCard(s, highlight = true) } }
            items(results.sortedWith(compareBy({ it.error != null }, { it.totalMs ?: Long.MAX_VALUE })), key = { it.model }) { r -> ResultCard(r) }
        }
    }
    if (picker) ModelPickerSheet(
        models = models, selected = selected, loading = false, multi = true,
        title = stringResource(R.string.choose_models), onRefresh = { vm.selectAll() },
        onPick = { vm.toggle(it.id) }, onDismiss = { picker = false },
    )
}

@Composable
private fun ResultCard(r: ArenaResult, highlight: Boolean = false) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (highlight) "✨ " + stringResource(R.string.synthesis) + " · " else "") + r.model.substringAfter('/'),
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (!r.done) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                r.totalMs?.let { Text("%.1fs".format(it / 1000f), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline) }
            }
            Spacer(Modifier.padding(top = 6.dp))
            when {
                r.error != null -> Text("⚠️ ${r.error}", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                r.content.isNotBlank() -> MarkdownText(r.content)
                r.reasoning.isNotBlank() -> Text("🧠 " + stringResource(R.string.thinking), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            if (r.done && r.content.isNotBlank()) Row {
                IconButton({ clipboard.setText(AnnotatedString(r.content)) }, Modifier.size(34.dp)) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(17.dp)) }
                IconButton({
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r.content), null))
                }, Modifier.size(34.dp)) { Icon(Icons.Rounded.Share, null, Modifier.size(17.dp)) }
            }
        }
    }
}
