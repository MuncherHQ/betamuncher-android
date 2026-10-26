package com.betamuncher.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException
import java.util.UUID

/**
 * Covers the corruption-recovery contract of the three encrypted stores.
 *
 * The real [androidx.security.crypto.EncryptedSharedPreferences] cannot be driven into a
 * decryption failure under Robolectric (there is no usable AndroidKeyStore), so the prefs
 * handle is injected. The stores keep their production factory by default — only tests pass
 * a fake — so no security property is relaxed to make this testable.
 *
 * Failure injection is scoped to an open handle, mirroring reality: the handle whose master
 * key was invalidated keeps throwing, while the handle rebuilt after recovery works again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EncryptedStoreRecoveryTest {

    private lateinit var context: Context
    private lateinit var vault: FakeVault

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        vault = FakeVault()
    }

    // ---------------------------------------------------------------- CookieStore

    @Test
    fun cookieStore_roundTripsCookies() = runTest {
        val store = CookieStore(context, vault.factory)

        assertFalse(store.hasCookies())
        assertTrue(store.saveCookies("SID=abc; SAPISID=def"))

        assertEquals("SID=abc; SAPISID=def", store.getCookies())
        assertTrue(store.hasCookies())
    }

    @Test
    fun cookieStore_clearRemovesCookies() = runTest {
        val store = CookieStore(context, vault.factory)
        store.saveCookies("SID=abc")

        store.clear()

        assertNull(store.getCookies())
    }

    @Test
    fun cookieStore_recoversAndReturnsNull_whenDecryptionFails() = runTest {
        val store = CookieStore(context, vault.factory)
        store.saveCookies("SID=abc")
        vault.handle(COOKIE_PREFS).failReads = true

        // Must not throw: an undecryptable session reads as "no session" and forces a re-login.
        assertNull(store.getCookies())

        // The handle was rebuilt exactly once, and the store is usable again afterwards.
        assertEquals(2, vault.openCount(COOKIE_PREFS))
        store.saveCookies("SID=xyz")
        assertEquals("SID=xyz", store.getCookies())
    }

    @Test
    fun cookieStore_recoversAndPersists_whenWriteFails() = runTest {
        val store = CookieStore(context, vault.factory)
        store.getCookies() // opens the handle so it can be corrupted
        vault.handle(COOKIE_PREFS).failWrites = true

        // Recovery rebuilt the handle and the retried write landed, so the save reports success.
        assertTrue(store.saveCookies("SID=abc"))

        assertEquals(2, vault.openCount(COOKIE_PREFS))
        assertEquals("SID=abc", store.getCookies())
    }

    @Test
    fun cookieStore_failsClosed_whenRecoveryAlsoFails() = runTest {
        val store = CookieStore(context, vault.factory)
        vault.failOpen = true

        assertNull(store.getCookies())

        // Exactly one retry: the initial open plus a single recovery attempt, no recursion.
        assertEquals(2, vault.openCount(COOKIE_PREFS))

        // Writes fail closed too — never silently downgraded to plaintext — and say so: login
        // relies on this result to avoid declaring success over a session that was never stored.
        assertFalse(store.saveCookies("SID=abc"))
        assertNull(store.getCookies())
    }

    @Test
    fun cookieStore_reportsFailedSave_whenCommitIsRejected() = runTest {
        val store = CookieStore(context, vault.factory)
        store.getCookies() // opens the handle so its commits can be rejected
        vault.handle(COOKIE_PREFS).rejectCommits = true

        // commit() returning false is not an exception, so no recovery runs — the false must still
        // reach the caller instead of being dropped on the floor.
        assertFalse(store.saveCookies("SID=abc"))
        assertNull(store.getCookies())
    }

    // ---------------------------------------------------------------- DeviceIdStore

    @Test
    fun deviceIdStore_returnsStableId() {
        val store = DeviceIdStore(context, vault.factory)

        val first = store.getDeviceId()
        assertEquals(first, store.getDeviceId())
        assertEquals(first, DeviceIdStore(context, vault.factory).getDeviceId())
    }

    @Test
    fun deviceIdStore_migratesLegacyPlaintextId() {
        context.getSharedPreferences("device_id", Context.MODE_PRIVATE)
            .edit().putString("device_id", "legacy-id").commit()

        assertEquals("legacy-id", DeviceIdStore(context, vault.factory).getDeviceId())
    }

    @Test
    fun deviceIdStore_reRegisters_whenDecryptionFails() {
        val store = DeviceIdStore(context, vault.factory)
        val original = store.getDeviceId()
        vault.handle(DEVICE_PREFS).failReads = true

        val recovered = store.getDeviceId()

        // Re-registers with a fresh id instead of crashing the sync caller.
        assertNotNull(UUID.fromString(recovered))
        assertNotEquals(original, recovered)
    }

    @Test
    fun deviceIdStore_failsClosed_whenRecoveryAlsoFails() {
        vault.failOpen = true

        // No usable encrypted storage at all: still returns a valid id rather than throwing.
        assertNotNull(UUID.fromString(DeviceIdStore(context, vault.factory).getDeviceId()))
    }

    @Test
    fun deviceIdStore_rotationReportsOnlyPersistedReplacement() {
        val store = DeviceIdStore(context, vault.factory)
        val original = store.getDeviceId()
        vault.handle(DEVICE_PREFS).rejectCommits = true

        assertFalse(store.rotateDeviceId())
        assertEquals(original, DeviceIdStore(context, vault.factory).getDeviceId())

        vault.handle(DEVICE_PREFS).rejectCommits = false
        val recovered = DeviceIdStore(context, vault.factory)
        assertTrue(recovered.rotateDeviceId())
        assertNotEquals(original, recovered.getDeviceId())
        assertEquals(recovered.getDeviceId(), DeviceIdStore(context, vault.factory).getDeviceId())
    }

    // ---------------------------------------------------------------- SyncSigningKeyStore

    @Test
    fun syncSigningKeyStore_returnsStableSecret() {
        val store = SyncSigningKeyStore(context, vault.factory)

        val secret = store.getOrCreateSecret()
        assertTrue(secret.isNotEmpty())
        assertEquals(secret, store.getOrCreateSecret())
        assertEquals(secret, SyncSigningKeyStore(context, vault.factory).getOrCreateSecret())
    }

    @Test
    fun syncSigningKeyStore_mintsNewSecret_whenDecryptionFails() {
        val store = SyncSigningKeyStore(context, vault.factory)
        val original = store.getOrCreateSecret()
        vault.handle(SYNC_PREFS).failReads = true

        val recovered = store.getOrCreateSecret()

        assertTrue(recovered.isNotEmpty())
        assertNotEquals(original, recovered)
    }

    @Test
    fun syncSigningKeyStore_failsClosed_whenRecoveryAlsoFails() {
        vault.failOpen = true

        assertTrue(SyncSigningKeyStore(context, vault.factory).getOrCreateSecret().isNotEmpty())
    }

    @Test
    fun syncSigningKeyStore_rotationReportsOnlyPersistedReplacement() {
        val store = SyncSigningKeyStore(context, vault.factory)
        val original = store.getOrCreateSecret()
        vault.handle(SYNC_PREFS).rejectCommits = true

        assertFalse(store.rotateSecret())
        assertEquals(original, SyncSigningKeyStore(context, vault.factory).getOrCreateSecret())

        val recovered = SyncSigningKeyStore(context, vault.factory)
        assertTrue(recovered.rotateSecret())
        assertNotEquals(original, recovered.getOrCreateSecret())
        assertEquals(recovered.getOrCreateSecret(), SyncSigningKeyStore(context, vault.factory).getOrCreateSecret())
    }

    @Test
    fun identityRotation_failsClosedWhenEncryptedStorageCannotRecover() {
        vault.failOpen = true

        assertFalse(DeviceIdStore(context, vault.factory).rotateDeviceId())
        assertFalse(SyncSigningKeyStore(context, vault.factory).rotateSecret())
    }

    // ---------------------------------------------------------------- Key isolation

    @Test
    fun stores_useDistinctMasterKeyAliases() {
        CookieStore(context, vault.factory).getCookies()
        DeviceIdStore(context, vault.factory).getDeviceId()
        SyncSigningKeyStore(context, vault.factory).getOrCreateSecret()

        assertEquals(CookieStore.MASTER_KEY_ALIAS, vault.alias(COOKIE_PREFS))
        assertEquals(DeviceIdStore.MASTER_KEY_ALIAS, vault.alias(DEVICE_PREFS))
        assertEquals(SyncSigningKeyStore.MASTER_KEY_ALIAS, vault.alias(SYNC_PREFS))
        assertEquals(3, vault.aliases().size)
    }

    @Test
    fun cookieRecovery_doesNotInvalidateOtherStores() = runTest {
        val cookieStore = CookieStore(context, vault.factory)
        val deviceIdStore = DeviceIdStore(context, vault.factory)
        val signingKeyStore = SyncSigningKeyStore(context, vault.factory)

        cookieStore.saveCookies("SID=abc")
        val deviceId = deviceIdStore.getDeviceId()
        val secret = signingKeyStore.getOrCreateSecret()

        // Corrupt only the cookie store and force it through recovery.
        vault.handle(COOKIE_PREFS).failReads = true
        assertNull(cookieStore.getCookies())

        // The other two stores kept their key material and their data untouched.
        assertEquals(1, vault.openCount(DEVICE_PREFS))
        assertEquals(1, vault.openCount(SYNC_PREFS))
        assertEquals(deviceId, deviceIdStore.getDeviceId())
        assertEquals(secret, signingKeyStore.getOrCreateSecret())

        // ...and survive a fresh construction, i.e. their on-disk state was not deleted.
        assertEquals(deviceId, DeviceIdStore(context, vault.factory).getDeviceId())
        assertEquals(secret, SyncSigningKeyStore(context, vault.factory).getOrCreateSecret())
    }

    private companion object {
        const val COOKIE_PREFS = "cookie_store"
        const val DEVICE_PREFS = "device_id_encrypted"
        const val SYNC_PREFS = "sync_signing_key"
    }
}

/**
 * Stands in for the encrypted prefs layer: hands out plain Robolectric prefs wrapped so an
 * individual read or write can be made to fail the way an invalidated master key would.
 */
private class FakeVault {

    private val handles = mutableMapOf<String, FailablePrefs>()
    private val aliases = mutableMapOf<String, String>()
    private val openCounts = mutableMapOf<String, Int>()

    /** When true, opening (and therefore recovering) the encrypted handle throws. */
    var failOpen = false

    val factory: EncryptedPrefsFactory = { ctx, prefsName, alias ->
        openCounts[prefsName] = (openCounts[prefsName] ?: 0) + 1
        aliases[prefsName] = alias
        if (failOpen) throw GeneralSecurityException("keystore unavailable")
        // Recovery deletes the prefs file, so always re-read the (possibly cleared) delegate.
        FailablePrefs(ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
            .also { handles[prefsName] = it }
    }

    /** The currently open handle for [prefsName]; the store must have opened one already. */
    fun handle(prefsName: String): FailablePrefs = handles.getValue(prefsName)

    fun alias(prefsName: String): String? = aliases[prefsName]

    fun aliases(): Set<String> = aliases.values.toSet()

    fun openCount(prefsName: String): Int = openCounts[prefsName] ?: 0
}

private class FailablePrefs(private val delegate: SharedPreferences) : SharedPreferences by delegate {

    var failReads = false
    var failWrites = false
    var rejectCommits = false

    override fun getString(key: String?, defValue: String?): String? {
        if (failReads) throw SecurityException("Could not decrypt value.")
        return delegate.getString(key, defValue)
    }

    override fun edit(): SharedPreferences.Editor = when {
        failWrites -> FailingEditor(delegate.edit())

        rejectCommits -> object : SharedPreferences.Editor by delegate.edit() {
            override fun commit() = false
        }

        else -> delegate.edit()
    }
}

private class FailingEditor(delegate: SharedPreferences.Editor) : SharedPreferences.Editor by delegate {

    override fun commit(): Boolean = throw SecurityException("Could not encrypt value.")
}
