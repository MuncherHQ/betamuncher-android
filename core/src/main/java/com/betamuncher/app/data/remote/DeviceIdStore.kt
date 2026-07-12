package com.betamuncher.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID

class DeviceIdStore(private val context: Context) {

    private val prefs: SharedPreferences = openPrefs()

    init {
        migrateLegacyDeviceId()
    }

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
            ENCRYPTED_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /**
     * Keystore or encrypted prefs corruption can otherwise crash on every app launch.
     * Delete encrypted state and the master key, then recreate; never fall back to plaintext.
     */
    private fun recoverFromCorruption(cause: Exception): SharedPreferences {
        context.deleteSharedPreferences(ENCRYPTED_PREFS_NAME)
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

    @SuppressLint("ApplySharedPref")
    private fun migrateLegacyDeviceId() {
        if (prefs.getString(KEY_DEVICE_ID, null) != null) return

        val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val legacyId = legacyPrefs.getString(KEY_DEVICE_ID, null) ?: return
        prefs.edit().putString(KEY_DEVICE_ID, legacyId).commit()
        legacyPrefs.edit().clear().commit()
        context.deleteSharedPreferences(LEGACY_PREFS_NAME)
    }

    @SuppressLint("ApplySharedPref")
    fun getDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (existing != null) return existing

        val newId = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, newId).commit()
        return newId
    }

    companion object {
        private const val ENCRYPTED_PREFS_NAME = "device_id_encrypted"
        private const val LEGACY_PREFS_NAME = "device_id"
        private const val KEY_DEVICE_ID = "device_id"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
