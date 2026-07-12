package com.betamuncher.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore

class CookieStore(private val context: Context) {

    private val prefs: SharedPreferences = openPrefs()

    private fun openPrefs(): SharedPreferences = try {
        buildEncryptedPrefs()
    } catch (e: GeneralSecurityException) {
        recoverFromCorruption(e)
    } catch (e: IOException) {
        recoverFromCorruption(e)
    }

    private fun buildEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /**
     * The Android keystore or the encrypted prefs file can become corrupt across some OEM
     * restores and OS upgrades (e.g. KeyPermanentlyInvalidatedException), which would
     * otherwise crash on every cookie access. Delete the corrupt prefs file and master key,
     * then recreate — this forces a re-login instead of a crash loop. Never fall back to plaintext.
     */
    private fun recoverFromCorruption(cause: Exception): SharedPreferences {
        context.deleteSharedPreferences(PREFS_NAME)
        try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply {
                load(null)
                deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        } catch (_: Exception) {
            // Best effort — if the alias can't be removed, recreation below will overwrite it.
        }
        return buildEncryptedPrefs()
    }

    // commit() (not apply()) is intentional: the caller suspends on Dispatchers.IO and the next
    // step (auth check / navigation) depends on the write being durable, so we want synchronous
    // persistence off the main thread rather than a fire-and-forget background write.
    @SuppressLint("ApplySharedPref")
    suspend fun saveCookies(cookies: String) = withContext(Dispatchers.IO) {
        prefs.edit().putString(KEY_COOKIES, cookies).commit()
        Unit
    }

    fun getCookies(): String? = prefs.getString(KEY_COOKIES, null)

    fun hasCookies(): Boolean = getCookies() != null

    @SuppressLint("ApplySharedPref")
    suspend fun clear() = withContext(Dispatchers.IO) {
        prefs.edit().clear().commit()
        Unit
    }

    companion object {
        private const val PREFS_NAME = "cookie_store"
        private const val KEY_COOKIES = "play_cookies"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
