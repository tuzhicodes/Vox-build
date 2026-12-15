package com.tuzhistudio.vox.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tuzhistudio.vox.ai.ProviderPreset
import com.tuzhistudio.vox.ai.ProviderPresets
import com.tuzhistudio.vox.data.local.ProviderFormat
import com.tuzhistudio.vox.data.repository.AiProviderConfig
import com.tuzhistudio.vox.ui.ProviderTestState
import com.tuzhistudio.vox.ui.theme.CrimsonBlocked
import com.tuzhistudio.vox.ui.theme.EmeraldSuccess
import com.tuzhistudio.vox.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProvidersScreen(
    providers: List<AiProviderConfig>,
    testState: ProviderTestState,
    onSaveProvider: (
        id: Long,
        name: String,
        format: ProviderFormat,
        baseUrl: String,
        apiKey: String,
        modelId: String,
        makeActive: Boolean
    ) -> Unit,
    onActivateProvider: (Long) -> Unit,
    onDeleteProvider: (Long) -> Unit,
    onTestProvider: (AiProviderConfig) -> Unit,
    onFetchModels: suspend (AiProviderConfig) -> Result<List<String>>,
    onChangeModel: (AiProviderConfig, String) -> Unit
) {
    var editingProvider by remember { mutableStateOf<AiProviderConfig?>(null) }
    var selectedPresetForNew by remember { mutableStateOf<ProviderPreset?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var modelPickerProvider by remember { mutableStateOf<AiProviderConfig?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingProvider = null
                    selectedPresetForNew = ProviderPresets.all.first()
                    showEditorDialog = true
                },
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier.testTag("add_provider_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add AI Provider")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 88.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header", contentType = "header") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Encrypted storage",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "Bring Your Own AI Provider & Models",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Add OpenAI, Gemini, Groq, Claude, OpenRouter, or custom endpoints. Keys stay AES-256 encrypted locally.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (providers.isEmpty()) {
                item(key = "empty_providers", contentType = "empty") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "No AI Provider Configured",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Pick a preset below or tap + to add your API key and model ID.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ProviderPresets.all.forEach { preset ->
                                    AssistChip(
                                        onClick = {
                                            editingProvider = null
                                            selectedPresetForNew = preset
                                            showEditorDialog = true
                                        },
                                        border = null,
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ),
                                        label = { Text(preset.displayName) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                items(
                    items = providers,
                    key = { it.id },
                    contentType = { "provider_card" }
                ) { provider ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                    ) {
                        ProviderCard(
                            provider = provider,
                            testState = testState,
                            onActivate = { onActivateProvider(provider.id) },
                            onTest = { onTestProvider(provider) },
                            onEdit = {
                                editingProvider = provider
                                selectedPresetForNew = null
                                showEditorDialog = true
                            },
                            onDelete = { onDeleteProvider(provider.id) },
                            onFetchModels = { modelPickerProvider = provider }
                        )
                    }
                }
            }
        }
    }

    if (showEditorDialog) {
        ProviderEditorDialog(
            existing = editingProvider,
            initialPreset = selectedPresetForNew,
            onDismiss = { showEditorDialog = false },
            onFetchModels = onFetchModels,
            onSave = { id, name, format, baseUrl, apiKey, modelId, makeActive ->
                onSaveProvider(id, name, format, baseUrl, apiKey, modelId, makeActive)
                showEditorDialog = false
            }
        )
    }

    val pickerProvider = modelPickerProvider
    if (pickerProvider != null) {
        ModelPickerDialog(
            provider = pickerProvider,
            onFetchModels = onFetchModels,
            onSelect = { model ->
                onChangeModel(pickerProvider, model)
                modelPickerProvider = null
            },
            onDismiss = { modelPickerProvider = null }
        )
    }
}

@Composable
private fun ModelPickerDialog(
    provider: AiProviderConfig,
    onFetchModels: suspend (AiProviderConfig) -> Result<List<String>>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(true) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    suspend fun loadModels() {
        isLoading = true
        error = null
        val result = onFetchModels(provider)
        result.onSuccess {
            models = it
            isLoading = false
        }.onFailure {
            error = it.localizedMessage ?: "Could not fetch models"
            isLoading = false
        }
    }

    LaunchedEffect(provider.id, provider.baseUrl, provider.format) {
        loadModels()
    }

    val filtered = remember(models, query) {
        val term = query.trim()
        if (term.isBlank()) models else models.filter { it.contains(term, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Models • ${provider.name}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search models") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                )
                when {
                    isLoading -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Fetching ${provider.name} models...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    error != null -> {
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonBlocked
                        )
                        Button(onClick = { scope.launch { loadModels() } }) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                    filtered.isEmpty() -> {
                        Text(
                            text = "No models match \"$query\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                        ) {
                            items(filtered, key = { it }) { model ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(model) }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = model,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = if (model == provider.modelId) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (model == provider.modelId) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "Current model",
                                            tint = EmeraldSuccess,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = "${filtered.size} of ${models.size} models",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ProviderCard(
    provider: AiProviderConfig,
    testState: ProviderTestState,
    onActivate: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onFetchModels: () -> Unit
) {
    val isTestingThis = testState is ProviderTestState.Testing && testState.providerId == provider.id
    val cardColor by animateColorAsState(
        targetValue = if (provider.isActive) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(250),
        label = "provider_card_color"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("provider_card_${provider.id}"),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (provider.isActive) {
                            Surface(
                                color = EmeraldSuccess.copy(alpha = 0.18f),
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    text = "ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldSuccess,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = provider.format.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_provider_${provider.id}")) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit provider")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_provider_${provider.id}")) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete provider", tint = CrimsonBlocked)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Model: ${provider.modelId}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(
                    onClick = onFetchModels,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("fetch_models_${provider.id}")
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Models", style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                text = "${provider.baseUrl}  •  Key: ${provider.maskedApiKey}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            when (testState) {
                is ProviderTestState.Success -> if (testState.providerId == provider.id) {
                    Text(
                        text = "✓ ${testState.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldSuccess
                    )
                }
                is ProviderTestState.Error -> if (testState.providerId == provider.id) {
                    Text(
                        text = "✕ ${testState.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonBlocked
                    )
                }
                else -> Unit
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!provider.isActive) {
                    Button(
                        onClick = onActivate,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Use Model")
                    }
                }
                Button(
                    onClick = onTest,
                    enabled = !isTestingThis,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("test_provider_${provider.id}")
                ) {
                    if (isTestingThis) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isTestingThis) "Testing..." else "Test")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderEditorDialog(
    existing: AiProviderConfig?,
    initialPreset: ProviderPreset?,
    onFetchModels: suspend (AiProviderConfig) -> Result<List<String>>,
    onDismiss: () -> Unit,
    onSave: (Long, String, ProviderFormat, String, String, String, Boolean) -> Unit
) {
    val startPreset = initialPreset ?: ProviderPresets.all.first()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name ?: startPreset.displayName) }
    var format by remember { mutableStateOf(existing?.format ?: startPreset.format) }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: startPreset.defaultBaseUrl) }
    var apiKey by remember { mutableStateOf(existing?.apiKey ?: "") }
    var modelId by remember { mutableStateOf(existing?.modelId ?: startPreset.suggestedModels.first()) }
    var suggestedModels by remember { mutableStateOf(startPreset.suggestedModels) }
    var showKey by remember { mutableStateOf(false) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetchingModels by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var modelSearch by remember { mutableStateOf("") }
    var showFetchedModels by remember { mutableStateOf(false) }

    fun temporaryConfig(): AiProviderConfig = AiProviderConfig(
        id = existing?.id ?: 0L,
        name = name,
        format = format,
        baseUrl = baseUrl,
        apiKey = apiKey,
        maskedApiKey = existing?.maskedApiKey.orEmpty(),
        modelId = modelId,
        isActive = existing?.isActive ?: true
    )

    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add AI Provider" else "Edit AI Provider") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (existing == null) {
                    Text("Quick Presets", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProviderPresets.all.forEach { preset ->
                            FilterChip(
                                selected = name == preset.displayName && baseUrl == preset.defaultBaseUrl,
                                border = null,
                                colors = chipColors,
                                onClick = {
                                    name = preset.displayName
                                    format = preset.format
                                    baseUrl = preset.defaultBaseUrl
                                    suggestedModels = preset.suggestedModels
                                    modelId = preset.suggestedModels.firstOrNull().orEmpty()
                                },
                                label = { Text(preset.displayName) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Provider Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("provider_name_input")
                )

                Text("API Protocol", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ProviderFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = format == fmt,
                            border = null,
                            colors = chipColors,
                            onClick = { format = fmt },
                            label = { Text(fmt.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("provider_url_input")
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (optional for local Ollama)") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Hide API key" else "Show API key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("provider_apikey_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = modelId,
                        onValueChange = { modelId = it },
                        label = { Text("Model ID (enter any model)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("provider_model_input")
                    )
                    TextButton(
                        onClick = {
                            scope.launch {
                                fetchingModels = true
                                fetchError = null
                                onFetchModels(temporaryConfig()).onSuccess {
                                    fetchedModels = it
                                    showFetchedModels = true
                                    modelSearch = ""
                                    fetchingModels = false
                                }.onFailure {
                                    fetchError = it.localizedMessage ?: "Could not fetch models"
                                    fetchingModels = false
                                }
                            }
                        },
                        enabled = !fetchingModels && baseUrl.isNotBlank(),
                        modifier = Modifier.testTag("fetch_models_button")
                    ) {
                        if (fetchingModels) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Fetch")
                    }
                }

                if (fetchError != null) {
                    Text(
                        text = fetchError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonBlocked
                    )
                }

                if (showFetchedModels && fetchedModels.isNotEmpty()) {
                    OutlinedTextField(
                        value = modelSearch,
                        onValueChange = { modelSearch = it },
                        label = { Text("Search ${fetchedModels.size} models") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    val filteredModels = remember(fetchedModels, modelSearch) {
                        val term = modelSearch.trim()
                        if (term.isBlank()) fetchedModels
                        else fetchedModels.filter { it.contains(term, ignoreCase = true) }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    ) {
                        items(filteredModels, key = { it }) { model ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        modelId = model
                                        showFetchedModels = false
                                    }
                                    .padding(vertical = 9.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = model,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (model == modelId) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (model == modelId) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "Current model",
                                        tint = EmeraldSuccess,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (suggestedModels.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        suggestedModels.forEach { suggestion ->
                            AssistChip(
                                onClick = { modelId = suggestion },
                                border = null,
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                ),
                                label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        existing?.id ?: 0L,
                        name,
                        format,
                        baseUrl,
                        apiKey,
                        modelId,
                        existing?.isActive ?: true
                    )
                },
                enabled = name.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank(),
                modifier = Modifier.testTag("save_provider_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
