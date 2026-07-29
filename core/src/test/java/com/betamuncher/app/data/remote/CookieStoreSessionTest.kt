package com.betamuncher.app.data.remote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Covers the maximum-session-age contract of [CookieStore].
 *
 * The stored blob is a live Google session, so it must not outlive [CookieStore.MAX_SESSION_AGE_MS]
 * regardless of whether Play ever returns a 401. The encrypted-prefs handle is injected (as in
 * [EncryptedStoreRecoveryTest]) because AndroidKeyStore is unusable under Robolectric; the clock
 * is injected so ageing does not require real time to pass.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CookieStoreSessionTest {

    private lateinit var context: Context
    private var now = 1_700_000_000_000L

    private val plainPrefs: EncryptedPrefsFactory = { ctx, prefsName, _ ->
        ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }

    private fun store() = CookieStore(context, plainPrefs) { now }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun freshSessionIsReadable() = runTest {
        val store = store()
        store.saveCookies("SID=abc")

        assertEquals("SID=abc", store.getCookies())
        assertTrue(store.hasCookies())
    }

    @Test
    fun sessionJustUnderMaxAgeIsStillReadable() = runTest {
        val store = store()
        store.saveCookies("SID=abc")

        now += CookieStore.MAX_SESSION_AGE_MS - 1

        assertEquals("SID=abc", store.getCookies())
    }

    @Test
    fun sessionOlderThanMaxAgeReadsAsLoggedOut() = runTest {
        val store = store()
        store.saveCookies("SID=abc")

        now += CookieStore.MAX_SESSION_AGE_MS + 1

        assertNull(store.getCookies())
        assertFalse(store.hasCookies())
    }

    @Test
    fun expiredSessionIsPurgedFromDisk() = runTest {
        store().saveCookies("SID=abc")

        now += CookieStore.MAX_SESSION_AGE_MS + 1
        assertNull(store().getCookies())

        // Winding the clock back must not resurrect it — the read cleared the stored blob.
        now -= CookieStore.MAX_SESSION_AGE_MS + 1
        assertNull(store().getCookies())
        assertNull(
            context.getSharedPreferences("cookie_store", Context.MODE_PRIVATE)
                .getString("play_cookies", null),
        )
    }

    @Test
    fun sessionWithNoCaptureTimestampReadsAsLoggedOut() {
        // A blob written by a build that predates session ageing: unknown age, so fail closed.
        context.getSharedPreferences("cookie_store", Context.MODE_PRIVATE)
            .edit()
            .putString("play_cookies", "SID=legacy")
            .commit()

        assertNull(store().getCookies())
    }

    @Test
    fun savingAgainRefreshesTheSessionClock() = runTest {
        val store = store()
        store.saveCookies("SID=abc")

        now += CookieStore.MAX_SESSION_AGE_MS - 1
        store.saveCookies("SID=refreshed")
        now += CookieStore.MAX_SESSION_AGE_MS - 1

        assertEquals("SID=refreshed", store.getCookies())
    }

    @Test
    fun clockMovingBackwardsDoesNotExpireTheSession() = runTest {
        val store = store()
        store.saveCookies("SID=abc")

        now -= 5 * 24 * 60 * 60 * 1000L

        assertEquals("SID=abc", store.getCookies())
    }
}
