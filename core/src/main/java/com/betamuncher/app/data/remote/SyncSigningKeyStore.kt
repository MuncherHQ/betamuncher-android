package com.betamuncher.app.data.remote

import android.content.Context
import android.util.Base64
import java.security.SecureRandom

class SyncSigningKeyStore internal constructor(context: Context, prefsFactory: EncryptedPrefsFactory) {

    constructor(context: Context) : this(context, ::createEncryptedPrefs)

    private val prefs = RecoverableEncryptedPrefs(context, PREFS_NAME, MASTER_KEY_ALIAS, prefsFactory)
    private val secureRandom = SecureRandom()

    /**
     * Returns the per-device HMAC signing secret, minting a new one when the encrypted store is
     * empty or unreadable. Corruption forces a fresh registration rather than a crash, and the
     * secret is never persisted outside encrypted storage.
     */
    @Synchronized
    fun getOrCreateSecret(): String {
        val existing = prefs.read<String?>(null) { it.getString(KEY_SECRET, null) }
        if (existing != null) return existing

        val secret = mintSecret()
        prefs.edit { it.putString(KEY_SECRET, secret) }
        return secret
    }

    /**
     * Discards the current signing secret and mints a fresh one.
     *
     * Paired with [DeviceIdStore.rotateDeviceId] after the backend confirms a crowdsource-data
     * deletion: a new device id signed with the retired key would still be correlatable, so both
     * halves of the identity are replaced together. Returns true only when the guarded write
     * persisted the replacement, so a failed rotation cannot be mistaken for a retired identity.
     */
    @Synchronized
    fun rotateSecret(): Boolean {
        val secret = mintSecret()
        return prefs.edit { it.putString(KEY_SECRET, secret) }
    }

    private fun mintSecret(): String {
        val secretBytes = ByteArray(SECRET_BYTES)
        secureRandom.nextBytes(secretBytes)
        return Base64.encodeToString(secretBytes, Base64.URL_SAFE or Base64.NO_WRAP)
    }

    companion object {
        private const val PREFS_NAME = "sync_signing_key"
        private const val KEY_SECRET = "sync_hmac_secret"
        private const val SECRET_BYTES = 32

        // Dedicated alias: cookie/device-id recovery must not destroy the signing key.
        internal const val MASTER_KEY_ALIAS = "betamuncher_sync"
    }
}
