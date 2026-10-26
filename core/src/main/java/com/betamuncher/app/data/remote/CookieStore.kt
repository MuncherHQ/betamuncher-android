package com.betamuncher.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import kotlin.coroutines.cancellation.CancellationException

private const val ANDROID_KEYSTORE = "AndroidKeyStore"

/**
 * Opens an [EncryptedSharedPreferences] handle for [prefsName], protected by the keystore entry
 * [masterKeyAlias]. Injectable so tests can simulate keystore/decryption failures.
 */
internal typealias EncryptedPrefsFactory = (
    context: Context,
    prefsName: String,
    masterKeyAlias: String,
) -> SharedPreferences

internal fun createEncryptedPrefs(
    context: Context,
    prefsName: String,
    masterKeyAlias: String,
): SharedPreferences {
    val masterKey = MasterKey.Builder(context, masterKeyAlias)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
    return EncryptedSharedPreferences.create(
        context,
        prefsName,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
}

/**
 * An [EncryptedSharedPreferences] handle that survives keystore/prefs corruption.
 *
 * [EncryptedSharedPreferences] decrypts lazily, so a wiped or invalidated master key
 * (OEM restore, OS upgrade, `KeyPermanentlyInvalidatedException`) surfaces as a
 * `SecurityException` on an ordinary `getString`/`commit` call — long after construction.
 * Guarding only construction leaves a crash on every subsequent access, so every read and
 * write funnels through [access], which recovers once and then fails closed.
 *
 * Recovery deletes this store's prefs file and *only its own* key alias, so one store's
 * corruption can never destroy another store's key material. Recovery never falls back to
 * plaintext storage: if the encrypted handle cannot be rebuilt, callers get their fallback
 * value instead of unencrypted persistence.
 */
internal class RecoverableEncryptedPrefs(
    private val context: Context,
    private val prefsName: String,
    private val masterKeyAlias: String,
    private val factory: EncryptedPrefsFactory = ::createEncryptedPrefs,
) {

    @Volatile
    private var prefs: SharedPreferences? = null

    /** Reads through the encrypted handle, returning [fallback] if it cannot be read. */
    fun <T> read(fallback: T, block: (SharedPreferences) -> T): T = access(fallback, block)

    /** Writes through the encrypted handle. Returns false if the write could not be persisted. */
    @SuppressLint("ApplySharedPref")
    fun edit(block: (SharedPreferences.Editor) -> Unit): Boolean =
        access(false) { it.edit().apply(block).commit() }

    /**
     * Runs [block] against the encrypted handle. On any storage failure it recovers **once**
     * and retries; a second failure returns [fallback] rather than throwing or recursing.
     */
    private fun <T> access(fallback: T, block: (SharedPreferences) -> T): T {
        obtain()?.let { current ->
            try {
                return block(current)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Decryption/keystore failure on access — fall through to a single recovery.
            }
        }
        val recovered = recover() ?: return fallback
        return try {
            block(recovered)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallback
        }
    }

    @Synchronized
    private fun obtain(): SharedPreferences? {
        prefs?.let { return it }
        return try {
            factory(context, prefsName, masterKeyAlias).also { prefs = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Drops the corrupt state and rebuilds. Never recurses: it makes exactly one attempt to
     * recreate the encrypted handle and returns null if even that fails.
     */
    @Synchronized
    private fun recover(): SharedPreferences? {
        prefs = null
        try {
            context.deleteSharedPreferences(prefsName)
        } catch (_: Exception) {
            // Best effort — recreation below overwrites whatever survived.
        }
        try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply {
                load(null)
                deleteEntry(masterKeyAlias)
            }
        } catch (_: Exception) {
            // Best effort — if the alias can't be removed, recreation below will overwrite it.
        }
        return try {
            factory(context, prefsName, masterKeyAlias).also { prefs = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Encrypted, **time-limited** storage for the Google session cookie header.
 *
 * The stored blob is a live Google session, so it is not kept indefinitely: the capture time is
 * written alongside it and any blob older than [MAX_SESSION_AGE_MS] reads as "no session",
 * clearing itself and forcing a fresh sign-in. A blob with no recorded capture time (written by
 * a build that predates this) also reads as expired — the store fails closed rather than
 * assuming an unknown-age session is fresh.
 */
class CookieStore internal constructor(
    context: Context,
    prefsFactory: EncryptedPrefsFactory,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    constructor(context: Context) : this(context, ::createEncryptedPrefs)

    private val prefs = RecoverableEncryptedPrefs(context, PREFS_NAME, MASTER_KEY_ALIAS, prefsFactory)

    // commit() (not apply()) is intentional: the caller suspends on Dispatchers.IO and the next
    // step (auth check / navigation) depends on the write being durable, so we want synchronous
    // persistence off the main thread rather than a fire-and-forget background write.
    //
    // The result is the point of that synchronous write: false means the session is not on disk
    // even after recovery (the store fails closed, ADR-0004). Login must not report success over
    // it, or Home finds no session and sends the user back to sign in — with nothing to say why.
    suspend fun saveCookies(cookies: String): Boolean = withContext(Dispatchers.IO) {
        prefs.edit {
            it.putString(KEY_COOKIES, cookies)
            it.putLong(KEY_CAPTURED_AT, clock())
        }
    }

    fun getCookies(): String? {
        val stored = prefs.read<Stored?>(null) { handle ->
            val cookies = handle.getString(KEY_COOKIES, null) ?: return@read null
            Stored(cookies, handle.getLong(KEY_CAPTURED_AT, 0L))
        } ?: return null

        if (isExpired(stored.capturedAt)) {
            // Purge eagerly so the expired credential does not linger on disk until the next
            // explicit sign-out. Same commit-on-caller-thread semantics as clear().
            prefs.edit { it.clear() }
            return null
        }
        return stored.cookies
    }

    fun hasCookies(): Boolean = getCookies() != null

    suspend fun clear() = withContext(Dispatchers.IO) {
        prefs.edit { it.clear() }
        Unit
    }

    /**
     * A session with no capture timestamp cannot be shown to be fresh, so it is treated as
     * expired. A capture time in the future (clock moved backwards) is tolerated rather than
     * discarded, so a device time change does not silently sign the user out.
     */
    private fun isExpired(capturedAt: Long): Boolean = capturedAt <= 0L || clock() - capturedAt > MAX_SESSION_AGE_MS

    private data class Stored(val cookies: String, val capturedAt: Long)

    companion object {
        private const val PREFS_NAME = "cookie_store"
        private const val KEY_COOKIES = "play_cookies"
        private const val KEY_CAPTURED_AT = "play_cookies_captured_at"

        /** Maximum lifetime of a stored Google session before re-authentication is required. */
        internal const val MAX_SESSION_AGE_MS = 30L * 24 * 60 * 60 * 1000

        // Dedicated alias: recovery here must not destroy the device id or sync signing key.
        internal const val MASTER_KEY_ALIAS = "betamuncher_cookies"
    }
}
