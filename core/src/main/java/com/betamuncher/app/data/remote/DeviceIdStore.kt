package com.betamuncher.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

class DeviceIdStore internal constructor(private val context: Context, prefsFactory: EncryptedPrefsFactory) {

    constructor(context: Context) : this(context, ::createEncryptedPrefs)

    private val prefs =
        RecoverableEncryptedPrefs(context, ENCRYPTED_PREFS_NAME, MASTER_KEY_ALIAS, prefsFactory)

    private var migrated = false

    /**
     * Reads (or mints) the anonymous device id. Every encrypted access is guarded, so keystore
     * corruption re-registers the device instead of crashing the caller.
     */
    @Synchronized
    fun getDeviceId(): String {
        migrateLegacyDeviceId()

        val existing = prefs.read<String?>(null) { it.getString(KEY_DEVICE_ID, null) }
        if (existing != null) return existing

        val newId = UUID.randomUUID().toString()
        prefs.edit { it.putString(KEY_DEVICE_ID, newId) }
        return newId
    }

    /**
     * Forgets the current device id and mints a fresh one.
     *
     * Called only after the backend has confirmed it deleted this device's crowdsourced data, so
     * re-enabling crowdsourcing later starts a new, unlinkable identity instead of re-attaching to
     * the one that was just erased. Returns true only after the replacement has been persisted;
     * callers must keep uploads blocked when this guarded write fails.
     */
    @Synchronized
    fun rotateDeviceId(): Boolean {
        // Suppress the legacy migration: it must never resurrect the retired id after a rotation.
        migrated = true
        try {
            context.deleteSharedPreferences(LEGACY_PREFS_NAME)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort — the migration guard above already prevents the old id coming back.
        }

        val newId = UUID.randomUUID().toString()
        return prefs.edit { it.putString(KEY_DEVICE_ID, newId) }
    }

    /**
     * Deferred out of `init` so construction never touches encrypted storage (and never blocks
     * the injecting thread on a disk decrypt).
     */
    @SuppressLint("ApplySharedPref")
    private fun migrateLegacyDeviceId() {
        if (migrated) return
        migrated = true

        if (prefs.read<String?>(null) { it.getString(KEY_DEVICE_ID, null) } != null) return

        val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val legacyId = legacyPrefs.getString(KEY_DEVICE_ID, null) ?: return
        if (!prefs.edit { it.putString(KEY_DEVICE_ID, legacyId) }) return
        legacyPrefs.edit().clear().commit()
        context.deleteSharedPreferences(LEGACY_PREFS_NAME)
    }

    companion object {
        private const val ENCRYPTED_PREFS_NAME = "device_id_encrypted"
        private const val LEGACY_PREFS_NAME = "device_id"
        private const val KEY_DEVICE_ID = "device_id"

        // Dedicated alias: cookie/signing-key recovery must not destroy the device id.
        internal const val MASTER_KEY_ALIAS = "betamuncher_device"
    }
}
