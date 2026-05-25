package com.mangaautominer.ai

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal OpenAI client. Only the two endpoints the app needs.
 *
 * - `listModels` -> GET /v1/models, filtered client-side to vision-capable families.
 * - `extractFields` -> POST /v1/chat/completions with the image inlined as a base64 data URL and
 *   `response_format = json_schema` (strict) so the model can only return the requested keys.
 */
class OpenAiClient(private val context: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun listModels(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.openai.com/v1/models")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("OpenAI ${resp.code}: ${errorMessage(body)}")
            val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
            val all = List(data.length()) { data.getJSONObject(it).optString("id") }
            all.filter { id -> VISION_PREFIXES.any { id.startsWith(it) } }
                .sorted()
        }
    }

    /**
     * Extract structured fields from [imageUri] using [model]. Returns a map keyed by the JSON
     * property names defined in [schema] (under `properties`).
     */
    suspend fun extractFields(
        apiKey: String,
        model: String,
        imageUri: Uri,
        prompt: String,
        schema: JSONObject,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val dataUrl = imageDataUrl(imageUri)

        val payload = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray()
                    .put(JSONObject().apply {
                        put("type", "text")
                        put("text", prompt)
                    })
                    .put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", dataUrl))
                    })
                )
            }))
            put("response_format", JSONObject().apply {
                put("type", "json_schema")
                put("json_schema", JSONObject().apply {
                    put("name", "manga_fields")
                    put("strict", true)
                    put("schema", schema)
                })
            })
        }

        val req = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("OpenAI ${resp.code}: ${errorMessage(body)}")
            val choice = JSONObject(body)
                .getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message")
            val content = choice.optString("content").ifBlank {
                throw IOException("OpenAI returned an empty content field.")
            }
            val parsed = JSONObject(content)
            buildMap {
                parsed.keys().forEach { k -> put(k, flattenValue(parsed.opt(k))) }
            }
        }
    }

    /**
     * Coerce a JSON value into a single string field. Arrays of strings are joined with newlines
     * (one entry per speech bubble / sentence); nested arrays are flattened recursively.
     */
    private fun flattenValue(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is JSONArray -> (0 until value.length())
            .map { flattenValue(value.opt(it)) }
            .filter { it.isNotBlank() }
            .joinToString("\n")
        else -> value.toString()
    }

    private fun imageDataUrl(uri: Uri): String {
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("Could not read image at $uri")
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:$mime;base64,$b64"
    }

    private fun errorMessage(body: String): String = runCatching {
        JSONObject(body).optJSONObject("error")?.optString("message")
    }.getOrNull().orEmpty().ifBlank { body.take(200) }

    private companion object {
        val VISION_PREFIXES = listOf("gpt-4o", "gpt-4.1", "chatgpt-4o", "o1", "o3", "gpt-5")
    }
}
