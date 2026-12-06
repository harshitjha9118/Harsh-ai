package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import com.example.core.onGoogleSignInClicked
import com.example.core.signOutUser
import com.example.data.local.AiProviderOption
import com.example.data.local.LocalMemoryEntity
import com.example.data.remote.MemoryCategory
import com.example.ui.HarshAppViewModel
import com.example.ui.components.FirebaseSetupGuideCard
import com.example.ui.components.HarshGlassCard
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

@Composable
fun PersonalMemoryScreen(viewModel: HarshAppViewModel) {
    val memories by viewModel.localMemories.collectAsStateWithLifecycle()
    val syncError by viewModel.cloudSyncError.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<MemoryCategory?>(null) }
    var editingMemory by remember { mutableStateOf<LocalMemoryEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importJsonInput by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }

    val filtered = remember(memories, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        memories.filter { m ->
            val catOk = selectedCategory == null || m.category == selectedCategory?.name
            val qOk = q.isBlank() || m.title.lowercase().contains(q) || m.content.lowercase().contains(q)
            catOk && qOk
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Personal Memory Vault", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Cloud-synced Firestore + offline Room memory that personalizes Harsh AI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("memory_add_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        if (syncError != null || feedback != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (syncError != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = feedback ?: "Cloud sync notice: $syncError",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (syncError != null) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Search & Export/Import
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search saved preferences, facts, contacts...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("memory_search_input")
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val file = viewModel.exportMemoriesJson()
                        if (file != null) {
                            viewModel.deviceControl.shareFile(file, "application/json", "Export Harsh AI Memory")
                            feedback = "Exported ${memories.size} memories to ${file.name}"
                        } else {
                            feedback = "Failed to export memory JSON."
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export JSON")
                }
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import JSON")
                }
            }
        }

        // Category Filter
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${memories.size})") }
                    )
                }
                items(MemoryCategory.entries) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text(cat.label) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No memories stored yet. Tap 'Add' to save your language preferences, work context, favorite contacts, or response style so Harsh AI remembers across sessions.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { mem ->
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    MemoryCategory.fromRaw(mem.category).label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (mem.pinned) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("• PINNED", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                            Row {
                                IconButton(onClick = { viewModel.toggleMemoryPin(mem) }) {
                                    Icon(
                                        Icons.Default.PushPin,
                                        contentDescription = "Pin memory",
                                        tint = if (mem.pinned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { editingMemory = mem }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit memory")
                                }
                                IconButton(onClick = { viewModel.deleteMemory(mem.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete memory", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        Text(mem.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(mem.content, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (showCreateDialog || editingMemory != null) {
        MemoryEditorDialog(
            initial = editingMemory,
            onDismiss = {
                showCreateDialog = false
                editingMemory = null
            },
            onSave = { title, content, cat, pinned ->
                viewModel.saveMemory(editingMemory?.id, title, content, cat, pinned)
                feedback = if (editingMemory == null) "Saved new personal memory." else "Updated memory."
                showCreateDialog = false
                editingMemory = null
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Memory JSON") },
            text = {
                OutlinedTextField(
                    value = importJsonInput,
                    onValueChange = { importJsonInput = it },
                    placeholder = { Text("""[{"title":"Tone","content":"Reply in crisp Hinglish","category":"STYLE","pinned":true}]""") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val imported = viewModel.importMemoriesJson(importJsonInput)
                        feedback = if (imported > 0) "Imported $imported memories." else "Invalid JSON array format."
                        importJsonInput = ""
                        showImportDialog = false
                    }
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MemoryEditorDialog(
    initial: LocalMemoryEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, MemoryCategory, Boolean) -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var content by remember(initial) { mutableStateOf(initial?.content.orEmpty()) }
    var category by remember(initial) { mutableStateOf(MemoryCategory.fromRaw(initial?.category.orEmpty())) }
    var pinned by remember(initial) { mutableStateOf(initial?.pinned ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Personal Memory" else "Edit Memory") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Detail Harsh AI should remember") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MemoryCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = pinned, onCheckedChange = { pinned = it })
                    Text("Pin to high-priority AI context")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && content.isNotBlank()) {
                        onSave(title, content, category, pinned)
                    }
                },
                enabled = title.isNotBlank() && content.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun SettingsScreen(viewModel: HarshAppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val firebaseStatus by viewModel.firebaseStatus.collectAsStateWithLifecycle()
    val (badgeLabel, badgeIsError) = viewModel.resolveConnectionBadge(isOnline, settings, firebaseStatus)
    val firebaseReady = firebaseStatus.isFirebaseInitialized
    val currentUser = remember(firebaseReady, viewModel.currentUserId) {
        if (firebaseReady) runCatching { Firebase.auth.currentUser }.getOrNull() else null
    }

    val openAiTestStatus by viewModel.openAiTestStatus.collectAsStateWithLifecycle()
    val isTestingOpenAi by viewModel.isTestingOpenAi.collectAsStateWithLifecycle()

    var customBaseUrl by remember(settings.customBaseUrl) { mutableStateOf(settings.customBaseUrl) }
    var customModelName by remember(settings.customModelName) { mutableStateOf(settings.customModelName) }
    var showApiKey by remember { mutableStateOf(false) }
    var customApiKeyInput by remember { mutableStateOf("") }
    var savedBanner by remember { mutableStateOf<String?>(null) }

    val openAiPresets = remember {
        listOf(
            Triple("OpenAI", "https://api.openai.com/v1/", "gpt-4o-mini"),
            Triple("Groq", "https://api.groq.com/openai/v1/", "llama-3.3-70b-versatile"),
            Triple("OpenRouter", "https://openrouter.ai/api/v1/", "openai/gpt-4o-mini"),
            Triple("Ollama (Local)", "http://127.0.0.1:11434/v1/", "llama3.2")
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Harsh AI Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Multi-model AI routing, encrypted provider keys, offline engine & theme",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (savedBanner != null) {
            item {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        savedBanner!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Calm Firebase Setup Guide when google-services.json is absent from this APK
        if (!firebaseStatus.isGeminiReady) {
            item {
                FirebaseSetupGuideCard(
                    packageName = firebaseStatus.packageName,
                    onUseOfflineMode = {
                        viewModel.switchToOfflineMode()
                        savedBanner = "Switched to On-Device Offline Mode. Local AI commands, memory & Studios are ready."
                    },
                    onOpenSettings = {
                        scope.launch {
                            viewModel.settingsStore.setProvider(AiProviderOption.OPENAI_COMPATIBLE)
                            savedBanner = "Selected OpenAI-Compatible API Mode. Enter your endpoint & API key below."
                        }
                    },
                    compact = false
                )
            }
        }

        // Active AI Provider & Model Selector
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("AI Intelligence Provider", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            badgeIsError -> MaterialTheme.colorScheme.error
                            isOnline -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.secondary
                        }
                    )
                    Text(
                        text = if (firebaseStatus.isGeminiReady) {
                            "Firebase AI Logic: Configured (${firebaseStatus.projectId ?: "project"}) • Package: ${firebaseStatus.packageName} • App Check: ${firebaseStatus.appCheckMode}"
                        } else {
                            "Firebase Status: Optional (not bundled for ${firebaseStatus.packageName}). Use On-Device Offline Mode or OpenAI-Compatible API below."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AiProviderOption.entries.forEach { option ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (settings.selectedProvider == option) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = BorderStroke(
                                1.dp,
                                if (settings.selectedProvider == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        viewModel.settingsStore.setProvider(option)
                                        savedBanner = "Active provider: ${option.displayName}"
                                    }
                                }
                                .testTag("provider_option_${option.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = settings.selectedProvider == option,
                                    onClick = {
                                        scope.launch {
                                            viewModel.settingsStore.setProvider(option)
                                            savedBanner = "Active provider: ${option.displayName}"
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(option.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(option.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        // OpenAI-Compatible Custom Provider Config (AES-GCM Encrypted + Live Test)
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("OpenAI-Compatible API Mode (Encrypted)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Works independently without Firebase. Connect OpenAI, Groq, OpenRouter, or local Ollama. Keys are encrypted locally on device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(openAiPresets) { (name, url, model) ->
                            AssistChip(
                                onClick = {
                                    customBaseUrl = url
                                    customModelName = model
                                    savedBanner = "Preset applied: $name ($model). Enter API key if required and tap Save."
                                },
                                label = { Text(name, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    val settingsFieldColors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        cursorColor = MaterialTheme.colorScheme.primary,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                    OutlinedTextField(
                        value = customBaseUrl,
                        onValueChange = { customBaseUrl = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        label = { Text("Base URL") },
                        singleLine = true,
                        colors = settingsFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_custom_base_url_input")
                    )
                    OutlinedTextField(
                        value = customModelName,
                        onValueChange = { customModelName = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        label = { Text("Model ID (e.g. gpt-4o-mini, llama-3.3-70b-versatile)") },
                        singleLine = true,
                        colors = settingsFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_custom_model_input")
                    )
                    OutlinedTextField(
                        value = customApiKeyInput,
                        onValueChange = { customApiKeyInput = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        label = {
                            Text(if (settings.customApiKeyConfigured) "API Key (Saved — enter new key to replace)" else "API Key (Optional for Local Ollama)")
                        },
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(
                                onClick = { showApiKey = !showApiKey },
                                modifier = Modifier.testTag("settings_toggle_api_key_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showApiKey) "Hide API key" else "Show API key"
                                )
                            }
                        },
                        singleLine = true,
                        colors = settingsFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_custom_api_key_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val savedOk = viewModel.settingsStore.saveCustomProvider(
                                        baseUrl = customBaseUrl,
                                        modelName = customModelName,
                                        rawApiKey = customApiKeyInput.takeIf { it.isNotBlank() },
                                        activateProvider = true
                                    )
                                    customApiKeyInput = ""
                                    savedBanner = if (savedOk) {
                                        "Saved & activated OpenAI-Compatible API ($customModelName)."
                                    } else {
                                        "Saved URL & model, but local key encryption failed on this device."
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_save_custom_provider_button")
                        ) {
                            Text("Save & Use")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.testOpenAiConnection(customBaseUrl, customModelName, customApiKeyInput)
                            },
                            enabled = !isTestingOpenAi,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_test_openai_button")
                        ) {
                            if (isTestingOpenAi) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Test API")
                            }
                        }
                    }
                    if (settings.customApiKeyConfigured) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    viewModel.settingsStore.clearCustomApiKey()
                                    savedBanner = "Cleared stored OpenAI-compatible API key."
                                }
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Clear Saved Key", color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                    openAiTestStatus?.let { (ok, msg) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (ok) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Language, Theme & Behavior Toggles
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Language & Experience", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("Hinglish", "Hindi", "English")) { lang ->
                            FilterChip(
                                selected = settings.preferredLanguage == lang,
                                onClick = { scope.launch { viewModel.settingsStore.setPreferredLanguage(lang) } },
                                label = { Text(lang) }
                            )
                        }
                    }
                    SettingsToggleRow(
                        title = "Obsidian Dark Theme",
                        subtitle = "Switch between Midnight Obsidian and Daylight Porcelain",
                        checked = settings.darkTheme,
                        onCheckedChange = { scope.launch { viewModel.settingsStore.setDarkTheme(it) } }
                    )
                    SettingsToggleRow(
                        title = "Auto Offline Fallback",
                        subtitle = "Automatically switch to On-Device Engine when network drops",
                        checked = settings.autoOfflineFallback,
                        onCheckedChange = { scope.launch { viewModel.settingsStore.setAutoOfflineFallback(it) } }
                    )
                    SettingsToggleRow(
                        title = "Allow Live Web Research",
                        subtitle = "Permit real-time DuckDuckGo & Wikipedia lookups in Chat & Agent",
                        checked = settings.webResearchEnabled,
                        onCheckedChange = { scope.launch { viewModel.settingsStore.setWebResearchEnabled(it) } }
                    )
                }
            }
        }

        // Optional Cloud Sync / Account Status
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                currentUser?.displayName ?: "Direct Local Mode (No Login Required)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                currentUser?.email ?: "All chats, memories & studios are stored locally on your device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (currentUser != null) {
                        OutlinedButton(
                            onClick = {
                                signOutUser(credentialManager = credentialManager, scope = scope)
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Disconnect Cloud Sync")
                        }
                    } else if (firebaseReady) {
                        OutlinedButton(
                            onClick = {
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = { savedBanner = "Cloud Sync enabled with Google." },
                                    onAuthError = { err -> savedBanner = err },
                                    scope = scope
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_optional_cloud_sync_button")
                        ) {
                            Text("Optional: Enable Cloud Sync with Google")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
