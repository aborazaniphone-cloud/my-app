package com.sawti.studio.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.sawti.studio.BuildConfig

/** Stores the ElevenLabs API key with EncryptedSharedPreferences. */
class KeyStore(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "sawti_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        // Keystore problems on some devices: fall back to private prefs instead of crashing.
        context.getSharedPreferences("sawti_secure_fallback", Context.MODE_PRIVATE)
    }

    fun get(): String =
        prefs.getString(KEY, null)?.trim()?.takeIf { it.isNotEmpty() } ?: BuildConfig.DEFAULT_API_KEY

    fun isCustom(): Boolean = !prefs.getString(KEY, null).isNullOrBlank()

    fun set(key: String) {
        prefs.edit().putString(KEY, key.trim()).apply()
    }

    fun reset() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "api_key"
    }
}
