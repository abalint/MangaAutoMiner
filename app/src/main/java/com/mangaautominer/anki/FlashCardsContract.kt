package com.mangaautominer.anki

import android.net.Uri

/**
 * Subset of the AnkiDroid FlashCardsContract that this app needs.
 * Source of truth: https://github.com/ankidroid/Anki-Android/blob/main/api/src/main/java/com/ichi2/anki/api/AddContentApi.java
 */
object FlashCardsContract {
    const val AUTHORITY = "com.ichi2.anki.flashcards"
    const val READ_WRITE_PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"

    /** Field separator used when joining note fields into the `flds` column. */
    const val FIELD_SEPARATOR = ''

    object Note {
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY/notes")
        const val MID = "mid"        // model id
        const val FLDS = "flds"      // fields joined by FIELD_SEPARATOR
        const val TAGS = "tags"      // space-separated
        const val DECK_ID = "deck_id"
    }

    object Model {
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY/models")
        const val ID = "_id"
        const val NAME = "name"
        const val FIELD_NAMES = "field_names"   // separated by FIELD_SEPARATOR
    }

    object Card {
        /** Cards belonging to a single note: content://AUTHORITY/notes/<note_id>/cards. */
        fun contentUri(noteId: Long): Uri =
            Uri.parse("content://$AUTHORITY/notes/$noteId/cards")
        const val NOTE_ID = "note_id"
        const val ORD = "ord"
        const val CARD_NAME = "card_name"
        const val DECK_ID = "deck_id"
    }

    object Deck {
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY/decks")
        const val DECK_ID = "deck_id"
        const val DECK_NAME = "deck_name"
    }

    object Media {
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY/media")
        const val FILE_URI = "file_uri"
        const val PREFERRED_NAME = "preferred_name"
    }
}
