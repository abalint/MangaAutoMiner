package com.mangaautominer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mangaautominer.MainViewModel
import com.mangaautominer.anki.AnkiDeck
import com.mangaautominer.anki.AnkiModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val decks by viewModel.decks.collectAsState()
    val models by viewModel.models.collectAsState()

    LaunchedEffect(Unit) {
        if (viewModel.ankiAvailable()) viewModel.refreshAnkiCatalog()
    }

    val selectedDeck = decks.firstOrNull { it.id == settings.deckId }
    val selectedModel = models.firstOrNull { it.id == settings.modelId }

    // Local edits to field mapping are only persisted on Save.
    val initialMapping = settings.fieldMapping
    var draftMapping by remember(selectedModel?.id, initialMapping) {
        mutableStateOf(
            selectedModel?.fieldNames.orEmpty().associateWith { initialMapping[it].orEmpty() }
        )
    }
    var draftImageField by remember(selectedModel?.id, settings.imageFieldName) {
        mutableStateOf(settings.imageFieldName)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!viewModel.ankiInstalled()) {
                Text(
                    "AnkiDroid is not installed. Install it from the Play Store, then return here.",
                    color = MaterialTheme.colorScheme.error,
                )
                return@Column
            }
            if (decks.isEmpty() && models.isEmpty()) {
                Text(
                    "No decks or note types loaded. If you just granted permission, tap Refresh.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { viewModel.refreshAnkiCatalog() }) { Text("Refresh") }
                HorizontalDivider()
            }

            Text("Deck", style = MaterialTheme.typography.titleMedium)
            DeckPicker(
                decks = decks,
                selected = selectedDeck,
                onSelected = { d -> viewModel.saveDeck(d.id) },
            )

            Text("Note type", style = MaterialTheme.typography.titleMedium)
            ModelPicker(
                models = models,
                selected = selectedModel,
                onSelected = { m -> viewModel.saveModel(m.id) },
            )

            if (selectedModel != null) {
                HorizontalDivider()
                Text(
                    "Field mapping",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "Enter the JSON key that should be pulled into each Anki field. Leave blank to skip. Set one field as the image target if you plan to attach images.",
                    style = MaterialTheme.typography.bodySmall,
                )

                selectedModel.fieldNames.forEach { fieldName ->
                    val isImage = draftImageField == fieldName
                    OutlinedTextField(
                        value = draftMapping[fieldName].orEmpty(),
                        onValueChange = { v ->
                            draftMapping = draftMapping.toMutableMap().apply { put(fieldName, v) }
                        },
                        label = { Text(fieldName + if (isImage) "  (image target)" else "") },
                        enabled = !isImage,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text("Image target field", style = MaterialTheme.typography.titleMedium)
                ImageFieldPicker(
                    fieldNames = selectedModel.fieldNames,
                    selected = draftImageField,
                    onSelected = { draftImageField = it },
                )

                Button(
                    onClick = {
                        viewModel.saveFieldMapping(draftMapping)
                        viewModel.saveImageField(draftImageField)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save mapping") }
            }

            HorizontalDivider()
            AiExtractionSection(viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiExtractionSection(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsState()

    // Local key buffer so we don't push every keystroke into encrypted storage.
    var apiKeyDraft by remember { mutableStateOf(if (viewModel.hasOpenAiKey()) "••••••••" else "") }
    var apiKeyDirty by remember { mutableStateOf(false) }
    var promptDraft by remember(settings.extractionPrompt) { mutableStateOf(settings.extractionPrompt) }

    Text("AI extraction", style = MaterialTheme.typography.titleMedium)
    Text(
        "Send an image to OpenAI and have it return JSON matching your field mapping above.",
        style = MaterialTheme.typography.bodySmall,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Auto-add after extract", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Submit to AnkiDroid automatically once the AI returns JSON.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = settings.autoAddAfterExtract,
            onCheckedChange = { viewModel.saveAutoAddAfterExtract(it) },
        )
    }

    OutlinedTextField(
        value = apiKeyDraft,
        onValueChange = { apiKeyDraft = it; apiKeyDirty = true },
        label = { Text("OpenAI API key") },
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    Button(
        onClick = {
            viewModel.setOpenAiKey(apiKeyDraft.takeIf { it.isNotBlank() && it != "••••••••" })
            apiKeyDirty = false
            if (viewModel.hasOpenAiKey()) apiKeyDraft = "••••••••"
        },
        enabled = apiKeyDirty,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Save API key") }

    Text("Extraction prompt", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = promptDraft,
        onValueChange = { promptDraft = it },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp),
        label = { Text("Prompt") },
    )
    Button(
        onClick = { viewModel.saveExtractionPrompt(promptDraft) },
        enabled = promptDraft != settings.extractionPrompt,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Save prompt") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckPicker(
    decks: List<AnkiDeck>,
    selected: AnkiDeck?,
    onSelected: (AnkiDeck) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text("Deck") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            decks.forEach { d ->
                DropdownMenuItem(
                    text = { Text(d.name) },
                    onClick = {
                        onSelected(d); expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPicker(
    models: List<AnkiModel>,
    selected: AnkiModel?,
    onSelected: (AnkiModel) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text("Note type") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            models.forEach { m ->
                DropdownMenuItem(
                    text = { Text(m.name) },
                    onClick = {
                        onSelected(m); expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun ImageFieldPicker(
    fieldNames: List<String>,
    selected: String?,
    onSelected: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = selected ?: "(none)",
            onValueChange = {},
            readOnly = true,
            label = { Text("Image field") },
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("(none)") },
                onClick = { onSelected(null); expanded = false },
            )
            fieldNames.forEach { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = { onSelected(name); expanded = false },
                )
            }
        }
    }
}
