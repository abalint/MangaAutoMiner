package com.mangaautominer.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "settings")

const val DEFAULT_EXTRACTION_PROMPT =
    "You are helping a Japanese learner mine vocabulary from a manga panel. " +
    "Look at the image and extract the requested fields as JSON. " +
    "If the panel contains multiple speech bubbles or sentences, include ALL of them in the " +
    "relevant field (e.g. sentence, translation, furigana), joined with a literal newline " +
    "character (\\n) between each one and in the same reading order. Keep matching sentences, " +
    "translations, and furigana lines aligned line-by-line. " +
    "Only extract text from inside speech bubbles. Ignore background onomatopoeia / sound effects " +
    "(SFX drawn into the artwork outside of speech bubbles), as well as signs, labels, and other " +
    "incidental text that is not part of a speech bubble. " +
    "The bracketed `kanji[reading]` furigana format is ONLY allowed in the `furigana` field. " +
    "Every other field (`sentence`, `translation`, `word`, `reading`, `notes`, etc.) must contain " +
    "plain text with NO square brackets and NO embedded readings — the `sentence` field is the raw " +
    "Japanese exactly as it appears in the panel. " +
    "If a `furigana` field is requested, write the same sentence in AnkiDroid's furigana format: " +
    "each kanji run is followed by its reading in square brackets, with a single space (or line " +
    "start) BEFORE the kanji run so Anki's parser can find it. Examples: ` 日本語[にほんご] を 勉強[べんきょう] します。` " +
    "and mixed kanji+okurigana like ` 食[た]べる`. Pure kana words take no brackets and no leading space. " +
    "If a field cannot be determined from the image, return an empty string for it. " +
    "Do not include any keys other than those defined by the schema."

/**
 * Persisted configuration the user picks in Settings.
 *
 * - [deckId] / [modelId] are the AnkiDroid IDs (long).
 * - [fieldMapping] maps Anki field name → JSON key the user wants pulled from input.
 * - [imageFieldName] is the Anki field that should receive the pasted image as `<img src="…">`.
 * - [openAiModel] is the model ID selected for the AI extraction flow.
 * - [extractionPrompt] is the system/user prompt prefixed to every extraction call.
 * - [cachedModels] is the model list pulled from OpenAI's /v1/models, refreshed manually.
 */
data class AppSettings(
    val deckId: Long? = null,
    val modelId: Long? = null,
    val fieldMapping: Map<String, String> = emptyMap(),
    val imageFieldName: String? = null,
    val openAiModel: String? = null,
    val extractionPrompt: String = DEFAULT_EXTRACTION_PROMPT,
    val cachedModels: List<String> = emptyList(),
    val autoAddAfterExtract: Boolean = false,
) {
    val isConfigured: Boolean get() = deckId != null && modelId != null
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DECK_ID: Preferences.Key<Long> = longPreferencesKey("deck_id")
        val MODEL_ID: Preferences.Key<Long> = longPreferencesKey("model_id")
        val MAPPING: Preferences.Key<String> = stringPreferencesKey("field_mapping_json")
        val IMAGE_FIELD: Preferences.Key<String> = stringPreferencesKey("image_field_name")
        val OPENAI_MODEL: Preferences.Key<String> = stringPreferencesKey("openai_model")
        val EXTRACTION_PROMPT: Preferences.Key<String> = stringPreferencesKey("extraction_prompt")
        val CACHED_MODELS: Preferences.Key<String> = stringPreferencesKey("cached_models_json")
        val AUTO_ADD: Preferences.Key<Boolean> = booleanPreferencesKey("auto_add_after_extract")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            deckId = prefs[Keys.DECK_ID],
            modelId = prefs[Keys.MODEL_ID],
            fieldMapping = prefs[Keys.MAPPING]?.let(::parseMapping) ?: emptyMap(),
            imageFieldName = prefs[Keys.IMAGE_FIELD],
            openAiModel = prefs[Keys.OPENAI_MODEL],
            extractionPrompt = prefs[Keys.EXTRACTION_PROMPT] ?: DEFAULT_EXTRACTION_PROMPT,
            cachedModels = prefs[Keys.CACHED_MODELS]?.let(::parseStringList) ?: emptyList(),
            autoAddAfterExtract = prefs[Keys.AUTO_ADD] ?: false,
        )
    }

    suspend fun setDeckId(deckId: Long) {
        context.dataStore.edit { prefs -> prefs[Keys.DECK_ID] = deckId }
    }

    suspend fun setModelId(modelId: Long, clearMapping: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MODEL_ID] = modelId
            if (clearMapping) {
                prefs.remove(Keys.MAPPING)
                prefs.remove(Keys.IMAGE_FIELD)
            }
        }
    }

    suspend fun setFieldMapping(mapping: Map<String, String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MAPPING] = serializeMapping(mapping)
        }
    }

    suspend fun setImageField(fieldName: String?) {
        context.dataStore.edit { prefs ->
            if (fieldName == null) prefs.remove(Keys.IMAGE_FIELD)
            else prefs[Keys.IMAGE_FIELD] = fieldName
        }
    }

    suspend fun setOpenAiModel(modelId: String?) {
        context.dataStore.edit { prefs ->
            if (modelId.isNullOrBlank()) prefs.remove(Keys.OPENAI_MODEL)
            else prefs[Keys.OPENAI_MODEL] = modelId
        }
    }

    suspend fun setExtractionPrompt(text: String) {
        context.dataStore.edit { prefs -> prefs[Keys.EXTRACTION_PROMPT] = text }
    }

    suspend fun setAutoAddAfterExtract(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.AUTO_ADD] = enabled }
    }

    suspend fun setCachedModels(ids: List<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CACHED_MODELS] = serializeStringList(ids)
        }
    }

    private fun parseMapping(json: String): Map<String, String> = runCatching {
        val obj = JSONObject(json)
        buildMap {
            obj.keys().forEach { k -> put(k, obj.optString(k, "")) }
        }
    }.getOrDefault(emptyMap())

    private fun serializeMapping(mapping: Map<String, String>): String {
        val obj = JSONObject()
        mapping.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun parseStringList(json: String): List<String> = runCatching {
        val arr = JSONArray(json)
        List(arr.length()) { arr.getString(it) }
    }.getOrDefault(emptyList())

    private fun serializeStringList(items: List<String>): String {
        val arr = JSONArray()
        items.forEach(arr::put)
        return arr.toString()
    }
}
