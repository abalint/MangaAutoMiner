package com.mangaautominer.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores sensitive credentials (currently just the OpenAI API key) in
 * [EncryptedSharedPreferences] backed by an AES256 master key from the Android Keystore.
 */
class SecureKeyStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "secure_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun getOpenAiKey(): String? = prefs.getString(KEY_OPENAI, null)?.takeIf { it.isNotBlank() }

    fun setOpenAiKey(value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_OPENAI) else putString(KEY_OPENAI, value.trim())
        }.apply()
    }

    fun hasOpenAiKey(): Boolean = getOpenAiKey() != null

    private companion object {
        const val KEY_OPENAI = "openai_api_key"
    }
}
