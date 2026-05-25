package com.mangaautominer

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mangaautominer.ai.OpenAiClient
import com.mangaautominer.anki.AnkiClient
import com.mangaautominer.anki.AnkiDeck
import com.mangaautominer.anki.AnkiModel
import com.mangaautominer.data.AppSettings
import com.mangaautominer.data.SecureKeyStore
import com.mangaautominer.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

sealed interface SubmitResult {
    data object Idle : SubmitResult
    data object Loading : SubmitResult
    data class Success(val noteId: Long) : SubmitResult
    data class Failure(val message: String) : SubmitResult
}

sealed interface ExtractResult {
    data object Idle : ExtractResult
    data object Loading : ExtractResult
    data class Success(val jsonText: String) : ExtractResult
    data class Failure(val message: String) : ExtractResult
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val anki = AnkiClient(app)
    private val repo = SettingsRepository(app)
    private val keys = SecureKeyStore(app)
    private val openAi = OpenAiClient(app)

    val settings: StateFlow<AppSettings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _decks = MutableStateFlow<List<AnkiDeck>>(emptyList())
    val decks: StateFlow<List<AnkiDeck>> = _decks.asStateFlow()

    private val _models = MutableStateFlow<List<AnkiModel>>(emptyList())
    val models: StateFlow<List<AnkiModel>> = _models.asStateFlow()

    private val _submitResult = MutableStateFlow<SubmitResult>(SubmitResult.Idle)
    val submitResult: StateFlow<SubmitResult> = _submitResult.asStateFlow()

    private val _extractResult = MutableStateFlow<ExtractResult>(ExtractResult.Idle)
    val extractResult: StateFlow<ExtractResult> = _extractResult.asStateFlow()

    fun ankiAvailable(): Boolean = anki.isAvailable()
    fun ankiInstalled(): Boolean = anki.isAnkiDroidInstalled()

    fun refreshAnkiCatalog() {
        viewModelScope.launch {
            _decks.value = anki.listDecks()
            _models.value = anki.listModels()
        }
    }

    fun saveDeck(deckId: Long) {
        viewModelScope.launch { repo.setDeckId(deckId) }
    }

    fun saveModel(modelId: Long) {
        viewModelScope.launch {
            val clearMapping = settings.value.modelId != modelId
            repo.setModelId(modelId, clearMapping)
        }
    }

    fun saveFieldMapping(mapping: Map<String, String>) {
        viewModelScope.launch { repo.setFieldMapping(mapping) }
    }

    fun saveImageField(fieldName: String?) {
        viewModelScope.launch { repo.setImageField(fieldName) }
    }

    // --- OpenAI configuration ---------------------------------------------

    fun hasOpenAiKey(): Boolean = keys.hasOpenAiKey()

    fun setOpenAiKey(key: String?) {
        keys.setOpenAiKey(key)
    }

    fun saveOpenAiModel(modelId: String?) {
        viewModelScope.launch { repo.setOpenAiModel(modelId) }
    }

    fun saveExtractionPrompt(text: String) {
        viewModelScope.launch { repo.setExtractionPrompt(text) }
    }

    fun saveAutoAddAfterExtract(enabled: Boolean) {
        viewModelScope.launch { repo.setAutoAddAfterExtract(enabled) }
    }

    fun refreshOpenAiModels(onError: (String) -> Unit = {}) {
        val key = keys.getOpenAiKey() ?: run {
            onError("Save an OpenAI API key first.")
            return
        }
        viewModelScope.launch {
            runCatching { openAi.listModels(key) }
                .onSuccess { repo.setCachedModels(it) }
                .onFailure { onError(it.message ?: "Failed to fetch models.") }
        }
    }

    // --- AI-driven submission ---------------------------------------------

    fun extractFromImage(imageUri: Uri) {
        val current = settings.value
        val apiKey = keys.getOpenAiKey()
        val openAiModel = current.openAiModel
        if (apiKey == null) {
            _extractResult.value = ExtractResult.Failure("Save an OpenAI API key in Settings first.")
            return
        }
        if (openAiModel.isNullOrBlank()) {
            _extractResult.value = ExtractResult.Failure("Pick an OpenAI model in Settings first.")
            return
        }
        if (!current.isConfigured) {
            _extractResult.value = ExtractResult.Failure("Open Settings and pick a deck and note type first.")
            return
        }
        val expectedKeys = current.fieldMapping.values
            .filter { it.isNotBlank() }
            .distinct()
        if (expectedKeys.isEmpty()) {
            _extractResult.value = ExtractResult.Failure("Configure at least one JSON key in the field mapping.")
            return
        }

        _extractResult.value = ExtractResult.Loading
        viewModelScope.launch {
            runCatching {
                val schema = buildSchema(expectedKeys)
                val extracted = openAi.extractFields(
                    apiKey = apiKey,
                    model = openAiModel,
                    imageUri = imageUri,
                    prompt = current.extractionPrompt,
                    schema = schema,
                )
                JSONObject(extracted as Map<*, *>).toString(2)
            }.onSuccess { jsonText ->
                _extractResult.value = ExtractResult.Success(jsonText)
            }.onFailure { e ->
                _extractResult.value = ExtractResult.Failure(e.message ?: "OpenAI request failed.")
            }
        }
    }

    fun clearExtractResult() {
        _extractResult.value = ExtractResult.Idle
    }

    private fun buildSchema(keys: List<String>): JSONObject {
        // Each field may be either a single string or an array of strings (one entry per
        // bubble/sentence). OpenAiClient flattens arrays to newline-joined strings.
        val stringOrArray = JSONObject().apply {
            put("anyOf", JSONArray()
                .put(JSONObject().put("type", "string"))
                .put(JSONObject().apply {
                    put("type", "array")
                    put("items", JSONObject().put("type", "string"))
                })
            )
        }
        val properties = JSONObject()
        keys.forEach { k -> properties.put(k, stringOrArray) }
        return JSONObject().apply {
            put("type", "object")
            put("properties", properties)
            put("required", JSONArray(keys))
            put("additionalProperties", false)
        }
    }

    fun submit(jsonText: String, imageUri: Uri?) {
        val current = settings.value
        val modelId = current.modelId
        val deckId = current.deckId
        if (modelId == null || deckId == null) {
            _submitResult.value = SubmitResult.Failure("Open Settings and pick a deck and note type first.")
            return
        }
        val model = _models.value.firstOrNull { it.id == modelId }
            ?: run {
                _submitResult.value = SubmitResult.Failure("Selected note type not found. Refresh in Settings.")
                return
            }

        _submitResult.value = SubmitResult.Loading
        viewModelScope.launch {
            runCatching {
                val parsed = withContext(Dispatchers.Default) { parseJsonFlat(jsonText) }

                val imageHtml = if (imageUri != null) {
                    val filename = "mam_${System.currentTimeMillis()}.${guessExt(getApplication(), imageUri)}"
                    val stored = anki.addImage(imageUri, filename)
                        ?: error("AnkiDroid refused the image.")
                    "<img src=\"$stored\">"
                } else null

                val fields = model.fieldNames.map { fieldName ->
                    if (fieldName == current.imageFieldName && imageHtml != null) {
                        imageHtml
                    } else {
                        val jsonKey = current.fieldMapping[fieldName].orEmpty()
                        if (jsonKey.isBlank()) "" else parsed[jsonKey].orEmpty().replace("\n", "<br>")
                    }
                }

                anki.addNote(modelId, deckId, fields)
                    ?: error("AnkiDroid refused the note.")
            }.onSuccess { id ->
                _submitResult.value = SubmitResult.Success(id)
            }.onFailure { e ->
                _submitResult.value = SubmitResult.Failure(e.message ?: "Unknown error")
            }
        }
    }

    fun clearSubmitResult() {
        _submitResult.value = SubmitResult.Idle
    }

    private fun parseJsonFlat(text: String): Map<String, String> {
        val obj = JSONObject(text)
        return buildMap {
            obj.keys().forEach { k ->
                val v = obj.get(k)
                put(k, if (v is JSONObject) v.toString() else v.toString())
            }
        }
    }

    private fun guessExt(context: Context, uri: Uri): String {
        val mime = context.contentResolver.getType(uri).orEmpty()
        return when {
            mime.endsWith("png") -> "png"
            mime.endsWith("webp") -> "webp"
            mime.endsWith("gif") -> "gif"
            else -> "jpg"
        }
    }
}
