package com.nexora.ai.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.ai.BuildConfig
import com.nexora.ai.R
import com.nexora.ai.data.AppSettings
import com.nexora.ai.data.ChatRepository
import com.nexora.ai.data.ThemeMode
import com.nexora.ai.ui.components.ModelPickerSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(repo: ChatRepository, onBack: () -> Unit) {
    val s by repo.settings.state.collectAsStateWithLifecycle()
    val models by repo.models.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var key by remember { mutableStateOf(s.apiKey) }
    var baseUrl by remember { mutableStateOf(s.baseUrl) }
    var system by remember { mutableStateOf(s.systemPrompt) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var visionPicker by remember { mutableStateOf(false) }
    var gemini by remember { mutableStateOf(s.geminiKey) }
    var groq by remember { mutableStateOf(s.groqKey) }
    var openrouter by remember { mutableStateOf(s.openrouterKey) }
    var pollinations by remember { mutableStateOf(s.pollinationsKey) }
    val anyKey = listOf(key, gemini, groq, openrouter).any { it.isNotBlank() }

    fun persist() = repo.settings.update {
        it.copy(
            apiKey = key, baseUrl = baseUrl.ifBlank { AppSettings.DEFAULT_BASE_URL }, systemPrompt = system,
            geminiKey = gemini, groqKey = groq, openrouterKey = openrouter, pollinationsKey = pollinations,
        )
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            navigationIcon = {
                if (s.isConfigured) IconButton({ persist(); onBack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }
            },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!s.isConfigured) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.welcome_body), Modifier.padding(top = 6.dp))
                        TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://bazaarlink.ai"))) }) {
                            Text(stringResource(R.string.get_key))
                        }
                    }
                }
            }

            Section(stringResource(R.string.connection)) {
                OutlinedTextField(
                    key, { key = it; testResult = null }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.api_key)) }, singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Key, null) },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { IconButton({ showKey = !showKey }) { Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                )
                OutlinedTextField(
                    baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.base_url)) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            persist(); testing = true; testResult = null
                            scope.launch {
                                testResult = repo.refreshModels().fold(
                                    { context.getString(R.string.connected_models, it.size, it.count { m -> m.vision }) },
                                    { "⚠️ " + it.message },
                                )
                                testing = false
                            }
                        },
                        enabled = anyKey && !testing,
                    ) { Text(stringResource(R.string.save_and_test)) }
                    if (testing) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(22.dp), strokeWidth = 2.dp)
                }
                testResult?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!it.startsWith("⚠️")) Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary)
                        Text(it, Modifier.padding(start = 6.dp))
                    }
                    if (!it.startsWith("⚠️")) Button({ onBack() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.start_chatting)) }
                }
                Text(stringResource(R.string.key_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Section(stringResource(R.string.brain)) {
                Text(stringResource(R.string.brain_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ToggleRow(stringResource(R.string.auto_mode), stringResource(R.string.auto_mode_desc), s.autoMode) { v ->
                    repo.settings.update { it.copy(autoMode = v) }
                }
                ToggleRow(stringResource(R.string.image_gen), stringResource(R.string.image_gen_desc), s.imageGeneration) { v ->
                    repo.settings.update { it.copy(imageGeneration = v) }
                }
                Text(stringResource(R.string.more_providers), fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                ProviderKey(com.nexora.ai.data.brain.Provider.GEMINI.label, gemini, com.nexora.ai.data.brain.Provider.GEMINI.keyPage) { gemini = it; testResult = null }
                ProviderKey(com.nexora.ai.data.brain.Provider.GROQ.label, groq, com.nexora.ai.data.brain.Provider.GROQ.keyPage) { groq = it; testResult = null }
                ProviderKey(com.nexora.ai.data.brain.Provider.OPENROUTER.label, openrouter, com.nexora.ai.data.brain.Provider.OPENROUTER.keyPage) { openrouter = it; testResult = null }
                ProviderKey(stringResource(R.string.pollinations_key), pollinations, "https://auth.pollinations.ai") { pollinations = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            persist(); testing = true; testResult = null
                            scope.launch {
                                testResult = repo.refreshModels().fold(
                                    { context.getString(R.string.connected_models, it.size, it.count { m -> m.vision }) },
                                    { "⚠️ " + it.message },
                                )
                                testing = false
                            }
                        },
                        enabled = anyKey && !testing,
                    ) { Text(stringResource(R.string.save_and_test)) }
                    if (testing) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(22.dp), strokeWidth = 2.dp)
                }
                testResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.providers_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Section(stringResource(R.string.intelligence)) {
                OutlinedTextField(
                    system, { system = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 8,
                    label = { Text(stringResource(R.string.system_prompt)) },
                )
                TextButton({ system = AppSettings.DEFAULT_SYSTEM_PROMPT }) { Text(stringResource(R.string.reset_default)) }
                LabeledSlider(stringResource(R.string.temperature) + ": %.1f".format(s.temperature), s.temperature, 0f..2f, 19) { v ->
                    repo.settings.update { it.copy(temperature = v) }
                }
                ToggleRow(stringResource(R.string.auto_fallback), stringResource(R.string.auto_fallback_desc), s.autoFallback) { v ->
                    repo.settings.update { it.copy(autoFallback = v) }
                }
            }

            Section(stringResource(R.string.media)) {
                ToggleRow(stringResource(R.string.vision_relay), stringResource(R.string.vision_relay_desc), s.visionRelay) { v ->
                    repo.settings.update { it.copy(visionRelay = v) }
                }
                Surface(onClick = { visionPicker = true }, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(stringResource(R.string.vision_model), fontWeight = FontWeight.Medium)
                        Text(
                            repo.visionModel()?.id ?: stringResource(R.string.no_vision_model),
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                LabeledSlider(stringResource(R.string.video_frames, s.videoFrames), s.videoFrames.toFloat(), 4f..32f, 27) { v ->
                    repo.settings.update { it.copy(videoFrames = v.toInt()) }
                }
                LabeledSlider(stringResource(R.string.pdf_pages, s.maxPdfPages), s.maxPdfPages.toFloat(), 5f..60f, 10) { v ->
                    repo.settings.update { it.copy(maxPdfPages = v.toInt()) }
                }
            }

            Section(stringResource(R.string.appearance)) {
                val opts = listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    opts.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = s.theme == mode, onClick = { repo.settings.update { it.copy(theme = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                        ) { Text(stringResource(label)) }
                    }
                }
            }

            Text(
                "NEXORA v${BuildConfig.VERSION_NAME} · github.com/Engibrahim527/NEXORA",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.padding(20.dp))
        }
    }

    if (visionPicker) ModelPickerSheet(
        models = models.filter { it.vision }, selected = setOfNotNull(repo.visionModel()?.id), loading = false,
        title = stringResource(R.string.vision_model), onRefresh = { scope.launch { repo.refreshModels() } },
        onPick = { m -> repo.settings.update { it.copy(visionModel = m.id) }; visionPicker = false },
        onDismiss = { visionPicker = false },
    )
}

@Composable
private fun ProviderKey(label: String, value: String, keyPage: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) },
        leadingIcon = { Icon(if (value.isBlank()) Icons.Rounded.Key else Icons.Rounded.CheckCircle, null) },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            Row {
                IconButton({ show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) }
                TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(keyPage))) }) { Text(stringResource(R.string.get_key_short)) }
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
    )
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ToggleRow(title: String, desc: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, onChange)
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    var v by remember(value) { mutableStateOf(value) }
    Column {
        Text(label, fontWeight = FontWeight.Medium)
        Slider(v, { v = it }, valueRange = range, steps = steps, onValueChangeFinished = { onChange(v) })
    }
}
