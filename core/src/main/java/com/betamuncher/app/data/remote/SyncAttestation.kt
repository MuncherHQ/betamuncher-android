package com.betamuncher.app.data.remote

import java.security.MessageDigest
import javax.inject.Inject

/**
 * Lets the backend tell a genuine, Play-installed copy of the app from a script that mints its own
 * device keys. SDK-free so `core` and the F-Droid APK stay clean: the Play flavor binds
 * `PlayIntegrityAttestation` (Google Play Integrity), the F-Droid flavor binds
 * [NoSyncAttestation].
 *
 * Attestation is optional evidence, never a gate on uploading: an upload without a token is
 * accepted exactly as before. The server only uses it to decide whether a beta has been confirmed
 * by at least one attested device before publishing it.
 */
interface SyncAttestation {
    /**
     * Get ready to issue a token without sending anything about an upload, and say whether a
     * [token] call can follow. The slow part lives here so the caller can recheck consent between
     * this and [token], the call that carries the upload's digest. Must not throw anything but
     * cancellation.
     */
    suspend fun prepare(): Boolean

    /**
     * A token bound to [requestHash], or null when this build cannot attest, attestation is not
     * configured, or it failed. Must not throw anything but cancellation.
     */
    suspend fun token(requestHash: String): String?

    companion object {
        /**
         * The value an upload's token is bound to: lowercase-hex SHA-256 of the exact message the
         * HMAC signs, `"timestamp:deviceId:body"`. The server recomputes it from the request it
         * received, so a token cannot be replayed with another device id, time or body.
         */
        fun requestHash(timestamp: String, deviceId: String, body: String): String = MessageDigest.getInstance("SHA-256")
            .digest("$timestamp:$deviceId:$body".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

/** The F-Droid binding: this build links no Google Play SDK, so it never attests. */
class NoSyncAttestation @Inject constructor() : SyncAttestation {
    override suspend fun prepare(): Boolean = false

    override suspend fun token(requestHash: String): String? = null
}
