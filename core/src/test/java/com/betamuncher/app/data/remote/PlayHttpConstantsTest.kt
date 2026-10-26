package com.betamuncher.app.data.remote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Play User-Agent is login-sensitive and shared by the sign-in WebView and every OkHttp check
 * (ADR-0002), so its derivation is pinned here: only the Chrome major version may come from the
 * device, the shape must stay Chrome's reduced mobile User-Agent, nothing that marks an embedded
 * WebView may leak through, and the checks must reuse exactly what the login path persisted.
 *
 * Robolectric supplies real SharedPreferences, so a "process restart" is [PlayHttpConstants.resetForTest]
 * (in-memory state gone) followed by [PlayHttpConstants.init] against the same prefs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayHttpConstantsTest {

    private lateinit var context: Context

    // The value lives in a process-wide object, so reset on both sides: nothing another test
    // derived may leak in, and nothing derived here may leak out.
    @Before
    fun setUp() {
        PlayHttpConstants.resetForTest()
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        PlayHttpConstants.resetForTest()
    }

    // ---------------------------------------------------------------- version parsing

    @Test
    fun `reads the major version from real webview user agents`() {
        mapOf(
            PIXEL_WEBVIEW_UA to 131,
            "Mozilla/5.0 (Linux; Android 13; SM-S918B Build/TP1A.220624.014; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/119.0.6045.163 Mobile Safari/537.36" to 119,
            "Mozilla/5.0 (Linux; Android 8.0.0; SM-G950F Build/R16NW; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/58.0.3029.83 Mobile Safari/537.36" to 58,
            "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/138.0.0.0 Mobile Safari/537.36" to 138,
        ).forEach { (userAgent, major) ->
            assertEquals(userAgent, major, PlayHttpConstants.chromeMajorVersion(userAgent))
        }
    }

    @Test
    fun `a user agent without a chrome token yields no version`() {
        // The pre-Chromium Android browser: WebKit, but no Chrome version to borrow.
        assertNull(
            PlayHttpConstants.chromeMajorVersion(
                "Mozilla/5.0 (Linux; U; Android 4.1.2; en-us; GT-I9300 Build/JZO54K) " +
                    "AppleWebKit/534.30 (KHTML, like Gecko) Version/4.0 Mobile Safari/534.30",
            ),
        )
        assertNull(PlayHttpConstants.chromeMajorVersion("Mozilla/5.0 (Linux; Android 14) Chromium/131.0.0.0"))
    }

    @Test
    fun `garbage yields no version rather than an implausible one`() {
        listOf(
            null,
            "",
            "garbage",
            "Chrome/",
            "Chrome/abc.def",
            "Chrome/131",
            "Chrome/0.0.0.0",
            "Chrome/29.0.1547.72",
            "Chrome/12345.0.0.0",
            "HeadlessChrome/131.0.0.0",
        ).forEach { userAgent ->
            assertNull("expected no version from <$userAgent>", PlayHttpConstants.chromeMajorVersion(userAgent))
        }
    }

    // ---------------------------------------------------------------- format and fallback

    @Test
    fun `the presented user agent is the reduced chrome mobile format`() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36",
            PlayHttpConstants.reducedChromeUserAgent(131),
        )
    }

    @Test
    fun `the fallback has the same format as a derived value`() {
        assertEquals(
            PlayHttpConstants.reducedChromeUserAgent(PlayHttpConstants.FALLBACK_CHROME_MAJOR),
            PlayHttpConstants.FALLBACK_USER_AGENT,
        )
        assertEquals(
            PlayHttpConstants.FALLBACK_CHROME_MAJOR,
            PlayHttpConstants.chromeMajorVersion(PlayHttpConstants.FALLBACK_USER_AGENT),
        )
    }

    @Test
    fun `before init the fallback is presented`() {
        assertEquals(PlayHttpConstants.FALLBACK_USER_AGENT, PlayHttpConstants.USER_AGENT)
    }

    @Test
    fun `with nothing persisted the fallback is presented`() {
        PlayHttpConstants.init(context)

        assertEquals(PlayHttpConstants.FALLBACK_USER_AGENT, PlayHttpConstants.USER_AGENT)
    }

    @Test
    fun `a corrupt persisted value is ignored`() {
        prefs().edit().putString(KEY_USER_AGENT, "not a user agent").commit()
        PlayHttpConstants.init(context)

        assertEquals(PlayHttpConstants.FALLBACK_USER_AGENT, PlayHttpConstants.USER_AGENT)
    }

    // ---------------------------------------------------------------- login path and persistence

    @Test
    fun `the login path takes only the major version from the webview and persists it`() {
        PlayHttpConstants.deriveFrom(context) { PIXEL_WEBVIEW_UA }

        assertEquals(PlayHttpConstants.reducedChromeUserAgent(131), PlayHttpConstants.USER_AGENT)
        assertEquals(PlayHttpConstants.reducedChromeUserAgent(131), persisted())
        // Neither the embedded-WebView markers nor anything identifying the device survive.
        listOf("; wv", "Version/4.0", "Pixel", "Build/", "Android 14", "6778").forEach { marker ->
            assertFalse("leaked <$marker>", PlayHttpConstants.USER_AGENT.contains(marker))
        }
    }

    @Test
    fun `after a process restart the checks present the user agent the login persisted`() {
        PlayHttpConstants.deriveFrom(context) { PIXEL_WEBVIEW_UA }

        restartProcess()

        // A background sync process never sees a WebView; it must still match the login.
        assertEquals(PlayHttpConstants.reducedChromeUserAgent(131), PlayHttpConstants.USER_AGENT)
    }

    @Test
    fun `a later login under a newer webview replaces the persisted value`() {
        PlayHttpConstants.deriveFrom(context) { PIXEL_WEBVIEW_UA }
        PlayHttpConstants.deriveFrom(context) { PIXEL_WEBVIEW_UA.replace("Chrome/131.", "Chrome/138.") }

        assertEquals(PlayHttpConstants.reducedChromeUserAgent(138), PlayHttpConstants.USER_AGENT)
        restartProcess()
        assertEquals(PlayHttpConstants.reducedChromeUserAgent(138), PlayHttpConstants.USER_AGENT)
    }

    @Test
    fun `a failed derivation keeps the persisted value`() {
        PlayHttpConstants.deriveFrom(context) { PIXEL_WEBVIEW_UA }
        restartProcess()

        PlayHttpConstants.deriveFrom(context) { throw IllegalStateException("WebView is being updated") }
        PlayHttpConstants.deriveFrom(context) { "not a user agent" }
        PlayHttpConstants.deriveFrom(context) { null }

        assertEquals(PlayHttpConstants.reducedChromeUserAgent(131), PlayHttpConstants.USER_AGENT)
        assertEquals(PlayHttpConstants.reducedChromeUserAgent(131), persisted())
    }

    @Test
    fun `a failed derivation with nothing persisted presents the fallback and writes nothing`() {
        PlayHttpConstants.deriveFrom(context) { throw IllegalStateException("No WebView provider") }

        assertEquals(PlayHttpConstants.FALLBACK_USER_AGENT, PlayHttpConstants.USER_AGENT)
        assertNull(persisted())
    }

    @Test
    fun `repeated init keeps what the login path derived`() {
        PlayHttpConstants.deriveFrom(context) { PIXEL_WEBVIEW_UA }

        PlayHttpConstants.init(context)
        PlayHttpConstants.init(context)

        assertEquals(PlayHttpConstants.reducedChromeUserAgent(131), PlayHttpConstants.USER_AGENT)
    }

    /** In-memory state gone, as in a new process; the prefs file survives, as it would on disk. */
    private fun restartProcess() {
        PlayHttpConstants.resetForTest()
        PlayHttpConstants.init(context)
    }

    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persisted(): String? = prefs().getString(KEY_USER_AGENT, null)

    private companion object {
        // On-disk names, spelled out rather than shared: renaming either silently drops every
        // persisted value, which these tests should notice.
        const val PREFS_NAME = "play_http"
        const val KEY_USER_AGENT = "user_agent"

        const val PIXEL_WEBVIEW_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP2A.240905.003; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"
    }
}
