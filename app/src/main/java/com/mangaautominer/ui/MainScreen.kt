package com.mangaautominer.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.mangaautominer.ExtractResult
import com.mangaautominer.MainViewModel
import com.mangaautominer.SubmitResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onOpenSettings: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val result by viewModel.submitResult.collectAsState()
    val extract by viewModel.extractResult.collectAsState()

    var jsonText by rememberSaveable { mutableStateOf("") }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var modelExpanded by remember { mutableStateOf(false) }
    var modelRefreshError by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) imageUri = uri
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Manga Auto Miner") },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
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
            if (!settings.isConfigured) {
                Text(
                    "Open Settings to choose a deck and note type before adding cards.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                HorizontalDivider()
            }

            Text("Paste JSON", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = jsonText,
                onValueChange = { jsonText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                placeholder = { Text("{ \"word\": \"…\", \"reading\": \"…\", \"sentence\": \"…\", \"furigana\": \" 日本語[にほんご]…\" }") },
            )

            Text("Image (optional)", style = MaterialTheme.typography.titleMedium)
            val context = LocalContext.current
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = {
                    picker.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageOnly
                        )
                    )
                }) { Text(if (imageUri == null) "Pick image" else "Replace image") }
                if (imageUri != null) {
                    OutlinedButton(onClick = { imageUri = null }) { Text("Clear") }
                }
            }
            if (imageUri == null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable {
                            val pasted = pasteImageFromClipboard(context)
                            if (pasted != null) {
                                imageUri = pasted
                            } else {
                                Toast.makeText(
                                    context,
                                    "No image in clipboard",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                ) {
                    Text(
                        "Click to paste image",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                // Clipboard apps often reuse the same content URI for different images
                // (Discord, screenshot buffers, etc), so Coil's URI-keyed cache serves a stale
                // bitmap. Disabling cache for this preview forces a fresh decode each time.
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(imageUri)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                )
            }

            Spacer(Modifier.height(4.dp))

            val isLoading = result is SubmitResult.Loading
            val isExtracting = extract is ExtractResult.Loading
            val aiReady = settings.isConfigured &&
                viewModel.hasOpenAiKey() &&
                !settings.openAiModel.isNullOrBlank()

            OutlinedButton(
                onClick = { imageUri?.let(viewModel::extractFromImage) },
                enabled = aiReady && imageUri != null && !isLoading && !isExtracting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isExtracting) "Extracting…" else "Extract JSON with AI")
            }
            if (!aiReady) {
                Text(
                    "Configure an OpenAI key in Settings and pick a model below to enable AI extraction.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (imageUri == null) {
                Text(
                    "Pick an image above to enable AI extraction.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Button(
                onClick = { viewModel.submit(jsonText, imageUri) },
                enabled = settings.isConfigured && !isLoading && !isExtracting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isLoading) "Adding…" else "Add to Anki")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExposedDropdownMenuBox(
                    expanded = modelExpanded,
                    onExpandedChange = { modelExpanded = it },
                    modifier = Modifier.weight(1f),
                ) {
                    OutlinedTextField(
                        value = settings.openAiModel.orEmpty(),
                        onValueChange = {},
                        readOnly = true,
                        label = {
                            Text(
                                if (settings.cachedModels.isEmpty()) "Tap Refresh to load models"
                                else "OpenAI model"
                            )
                        },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(),
                    )
                    DropdownMenu(
                        expanded = modelExpanded,
                        onDismissRequest = { modelExpanded = false },
                    ) {
                        settings.cachedModels.forEach { id ->
                            DropdownMenuItem(
                                text = { Text(id) },
                                onClick = {
                                    viewModel.saveOpenAiModel(id)
                                    modelExpanded = false
                                },
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        modelRefreshError = null
                        viewModel.refreshOpenAiModels { modelRefreshError = it }
                    },
                    enabled = viewModel.hasOpenAiKey(),
                ) { Text("Refresh") }
            }
            modelRefreshError?.let {
                Text(
                    "Error: $it",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            when (val e = extract) {
                is ExtractResult.Success -> {
                    LaunchedEffect(e) {
                        jsonText = e.jsonText
                        viewModel.clearExtractResult()
                        if (settings.autoAddAfterExtract) {
                            viewModel.submit(e.jsonText, imageUri)
                        }
                    }
                }
                is ExtractResult.Failure -> SelectionContainer {
                    Text(
                        "Extraction error: ${e.message}",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                else -> Unit
            }

            when (val r = result) {
                is SubmitResult.Success -> {
                    LaunchedEffect(r.noteId) {
                        jsonText = ""
                        imageUri = null
                    }
                    Text(
                        "Added note #${r.noteId}.",
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                is SubmitResult.Failure -> SelectionContainer {
                    Text(
                        "Error: ${r.message}",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                else -> Unit
            }
        }
    }
}

private fun pasteImageFromClipboard(context: Context): Uri? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    for (i in 0 until clip.itemCount) {
        val uri = clip.getItemAt(i).uri ?: continue
        val mime = context.contentResolver.getType(uri) ?: continue
        if (mime.startsWith("image/")) return uri
    }
    return null
}
