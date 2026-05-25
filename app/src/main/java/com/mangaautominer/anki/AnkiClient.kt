package com.mangaautominer.anki

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AnkiDeck(val id: Long, val name: String)
data class AnkiModel(val id: Long, val name: String, val fieldNames: List<String>)

/**
 * Thin wrapper over AnkiDroid's ContentProvider. All methods do disk/IPC work on [Dispatchers.IO].
 *
 * AnkiDroid must be installed and the user must have granted READ_WRITE_DATABASE permission for any
 * of these to succeed.
 */
class AnkiClient(private val context: Context) {

    /** True when AnkiDroid is installed on the device. */
    fun isAnkiDroidInstalled(): Boolean = try {
        context.packageManager.getPackageInfo("com.ichi2.anki", 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** True when the AnkiDroid ContentProvider is reachable (installed + permission granted). */
    fun isAvailable(): Boolean {
        if (!isAnkiDroidInstalled()) return false
        return runCatching {
            context.contentResolver.query(
                FlashCardsContract.Deck.CONTENT_URI, null, null, null, null
            )?.use { true } ?: false
        }.getOrDefault(false)
    }

    suspend fun listDecks(): List<AnkiDeck> = withContext(Dispatchers.IO) {
        val out = mutableListOf<AnkiDeck>()
        context.contentResolver.query(
            FlashCardsContract.Deck.CONTENT_URI, null, null, null, null
        )?.use { c ->
            val idCol = c.getColumnIndex(FlashCardsContract.Deck.DECK_ID)
            val nameCol = c.getColumnIndex(FlashCardsContract.Deck.DECK_NAME)
            while (c.moveToNext()) {
                out += AnkiDeck(c.getLong(idCol), c.getString(nameCol) ?: "")
            }
        }
        out.sortedBy { it.name.lowercase() }
    }

    suspend fun listModels(): List<AnkiModel> = withContext(Dispatchers.IO) {
        val out = mutableListOf<AnkiModel>()
        context.contentResolver.query(
            FlashCardsContract.Model.CONTENT_URI, null, null, null, null
        )?.use { c ->
            val idCol = c.getColumnIndex(FlashCardsContract.Model.ID)
            val nameCol = c.getColumnIndex(FlashCardsContract.Model.NAME)
            val fieldsCol = c.getColumnIndex(FlashCardsContract.Model.FIELD_NAMES)
            while (c.moveToNext()) {
                val fields = c.getString(fieldsCol)
                    ?.split(FlashCardsContract.FIELD_SEPARATOR)
                    ?: emptyList()
                out += AnkiModel(
                    id = c.getLong(idCol),
                    name = c.getString(nameCol) ?: "",
                    fieldNames = fields
                )
            }
        }
        out.sortedBy { it.name.lowercase() }
    }

    /**
     * Copies [imageUri] into AnkiDroid's media collection and returns the filename it was stored
     * under (suitable for embedding as `<img src="...">`).
     */
    suspend fun addImage(imageUri: Uri, preferredName: String): String? = withContext(Dispatchers.IO) {
        // Grant AnkiDroid permission to read this content URI for the duration of the call.
        context.grantUriPermission("com.ichi2.anki", imageUri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val values = ContentValues().apply {
            put(FlashCardsContract.Media.FILE_URI, imageUri.toString())
            put(FlashCardsContract.Media.PREFERRED_NAME, preferredName)
        }
        val result = context.contentResolver.insert(FlashCardsContract.Media.CONTENT_URI, values)
        result?.lastPathSegment
    }

    /** Insert a note. [fields] must be in the same order as the model's field list. */
    suspend fun addNote(
        modelId: Long,
        deckId: Long,
        fields: List<String>,
        tags: List<String> = emptyList()
    ): Long? = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(FlashCardsContract.Note.MID, modelId)
            // AnkiDroid ignores this on note insert (cards always land in the note type's
            // configured deck), so we also reassign each generated card below.
            put(FlashCardsContract.Note.DECK_ID, deckId)
            put(FlashCardsContract.Note.FLDS, fields.joinToString(FlashCardsContract.FIELD_SEPARATOR.toString()))
            put(FlashCardsContract.Note.TAGS, tags.joinToString(" "))
        }
        val result = context.contentResolver.insert(FlashCardsContract.Note.CONTENT_URI, values)
        val noteId = result?.lastPathSegment?.toLongOrNull() ?: return@withContext null
        moveCardsToDeck(noteId, deckId)
        noteId
    }

    /**
     * Reassign every card belonging to [noteId] to [deckId]. AnkiDroid's note-insert path drops
     * cards into the note type's default deck; this is the documented workaround.
     */
    private fun moveCardsToDeck(noteId: Long, deckId: Long) {
        val cardsUri = FlashCardsContract.Card.contentUri(noteId)
        context.contentResolver.query(cardsUri, null, null, null, null)?.use { c ->
            val ordCol = c.getColumnIndex(FlashCardsContract.Card.ORD)
            if (ordCol < 0) return
            while (c.moveToNext()) {
                val ord = c.getInt(ordCol)
                val cardUri = Uri.withAppendedPath(cardsUri, ord.toString())
                val values = ContentValues().apply {
                    put(FlashCardsContract.Card.DECK_ID, deckId)
                }
                context.contentResolver.update(cardUri, values, null, null)
            }
        }
    }
}
