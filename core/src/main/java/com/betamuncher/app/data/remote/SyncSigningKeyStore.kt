package com.betamuncher.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom

class SyncSigningKeyStore(private val context: Context) {

    private val prefs: SharedPreferences = openPrefs()
    private val secureRandom = SecureRandom()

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
     * Keystore or encrypted prefs corruption should force a new registration rather than
     * exposing the signing key or falling back to plaintext storage.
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

    @Synchronized
    @SuppressLint("ApplySharedPref")
    fun getOrCreateSecret(): String {
        val existing = prefs.getString(KEY_SECRET, null)
        if (existing != null) return existing

        val secretBytes = ByteArray(SECRET_BYTES)
        secureRandom.nextBytes(secretBytes)
        val secret = Base64.encodeToString(secretBytes, Base64.URL_SAFE or Base64.NO_WRAP)
        prefs.edit().putString(KEY_SECRET, secret).commit()
        return secret
    }

    companion object {
        private const val PREFS_NAME = "sync_signing_key"
        private const val KEY_SECRET = "sync_hmac_secret"
        private const val SECRET_BYTES = 32
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
