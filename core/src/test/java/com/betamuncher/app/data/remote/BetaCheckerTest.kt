package com.betamuncher.app.data.remote

import com.betamuncher.app.util.DemoMode
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BetaCheckerTest {

    private val okHttpClient = mockk<OkHttpClient>()
    private val cookieStore = mockk<CookieStore>(relaxed = true)
    private val parser = BetaHtmlParser()

    private lateinit var checker: BetaChecker

    @Before
    fun setUp() {
        // Demo mode is process-wide state; reset it so tests never depend on execution order.
        DemoMode.reset()
        checker = BetaChecker(okHttpClient, cookieStore, parser)
    }

    @After
    fun tearDown() {
        DemoMode.reset()
    }

    @Test
    fun `checkBetaDetailed throws AuthenticationRequiredException when cookies missing`() = runTest {
        every { cookieStore.getCookies() } returns null

        try {
            checker.checkBetaDetailed("com.example.app")
            error("Expected AuthenticationRequiredException")
        } catch (e: AuthenticationRequiredException) {
            // expected
        }
    }

    @Test
    fun `checkBetaDetailed clears cookies and throws on redirect`() = runTest {
        every { cookieStore.getCookies() } returns "stale=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            302,
            "",
            "https://play.google.com/apps/testing/com.example.app",
            isRedirect = true,
        )

        try {
            checker.checkBetaDetailed("com.example.app")
            error("Expected AuthenticationRequiredException")
        } catch (_: AuthenticationRequiredException) {
            coVerify { cookieStore.clear() }
        }
    }

    @Test
    fun `checkBetaDetailed clears cookies on sign-in html`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<title>Sign in - Google Accounts</title>",
            "https://play.google.com/apps/testing/com.example.app",
        )

        try {
            checker.checkBetaDetailed("com.example.app")
            error("Expected AuthenticationRequiredException")
        } catch (_: AuthenticationRequiredException) {
            coVerify { cookieStore.clear() }
        }
    }

    @Test
    fun `checkBetaDetailed parses open beta page`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<div>Become a tester</div>",
            "https://play.google.com/apps/testing/com.example.app",
        )

        val info = checker.checkBetaDetailed("com.example.app")

        assertEquals(com.betamuncher.app.data.model.BetaStatus.OPEN, info.status)
    }

    /**
     * BetaHtmlParser only reads English. Without both of these, a non-English account gets its
     * pages in its own language, every app parses as UNKNOWN, and UNKNOWN is never cached.
     */
    @Test
    fun `checkBetaDetailed asks Play for the English testing page`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val sent = slot<Request>()
        val call = mockk<Call>()
        every { okHttpClient.newCall(capture(sent)) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<div>Become a tester</div>",
            "https://play.google.com/apps/testing/com.example.app?hl=en",
        )

        checker.checkBetaDetailed("com.example.app")

        val url = sent.captured.url
        assertEquals("https://play.google.com/apps/testing/com.example.app?hl=en", url.toString())
        assertEquals(listOf("apps", "testing", "com.example.app"), url.pathSegments)
        assertEquals("en", url.queryParameter("hl"))
        assertEquals("en-US,en;q=0.9", sent.captured.header("Accept-Language"))
    }

    @Test
    fun `checkBetaDetailed does not treat beta page with accounts link as sign in`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            """
                <div>You are already a beta tester</div>
                <a href="https://accounts.google.com/ServiceLogin">Sign in</a>
            """.trimIndent(),
            "https://play.google.com/apps/testing/com.example.app",
        )

        val info = checker.checkBetaDetailed("com.example.app")

        assertEquals(com.betamuncher.app.data.model.BetaStatus.ENROLLED, info.status)
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `checkBeta returns unknown for invalid package name`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val status = checker.checkBeta("invalid package!")

        assertEquals(com.betamuncher.app.data.model.BetaStatus.UNKNOWN, status)
    }

    @Test
    fun `checkBetaDetailed throws BetaCheckUnavailableException on network failure`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } throws java.io.IOException("timeout")

        try {
            checker.checkBetaDetailed("com.example.app")
            error("Expected BetaCheckUnavailableException")
        } catch (_: BetaCheckUnavailableException) {
            // expected — must NOT clear cookies for a transient failure
            coVerify(exactly = 0) { cookieStore.clear() }
        }
    }

    @Test
    fun `checkBatchDetailed skips packages that fail transiently`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } throws java.io.IOException("timeout")

        val results = checker.checkBatchDetailed(listOf("com.example.app"))

        // Failed package is absent from the map so the caller preserves its cached status.
        assertEquals(emptyMap<String, BetaInfo>(), results)
    }

    /**
     * The old demo mode keyed off a literal `"mock_session_cookie"` value persisted in the
     * encrypted cookie store, which meant any stored string could switch the app into serving
     * fabricated statuses. That sentinel must no longer have any meaning: it is now just an
     * ordinary (invalid) cookie header and the checker must make a real request with it.
     */
    @Test
    fun `mock_session_cookie is no longer a demo sentinel`() = runTest {
        every { cookieStore.getCookies() } returns "mock_session_cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<div>Become a tester</div>",
            "https://play.google.com/apps/testing/com.spotify.music",
        )

        // com.spotify.music was hard-coded OPEN in the old mock map; the result here comes from
        // the parsed response, not from fabricated data.
        val info = checker.checkBetaDetailed("com.spotify.music")

        assertEquals(com.betamuncher.app.data.model.BetaStatus.OPEN, info.status)
        assertEquals(null, info.version)
    }

    @Test
    fun `demo mode is inactive by default so checks still require cookies`() = runTest {
        every { cookieStore.getCookies() } returns null

        assertTrue(!DemoMode.isActive)
        try {
            checker.checkBetaDetailed("com.spotify.music")
            error("Expected AuthenticationRequiredException")
        } catch (_: AuthenticationRequiredException) {
            // expected — demo data must never be served without an explicit opt-in
        }
    }

    /**
     * **KNOWN BUG — fails today. See the matching test in `BetaHtmlParserTest`.**
     *
     * Google can serve the sign-in interstitial with HTTP 200 on the original URL (no redirect,
     * no `accounts.google.com` host), so the only thing standing between the user and a silently
     * dead session is `BetaHtmlParser.isSignInPage`. That returns false here because the page's
     * `continue=https://play.google.com/apps/testing/<pkg>` parameter contains the substring
     * `apps/testing`, which `isBetaTestingPage` accepts as proof of a beta page.
     *
     * Result: cookies are never cleared, no `AuthenticationRequiredException` is thrown, the app
     * never routes back to Login, and every package settles on `UNKNOWN` — which is excluded from
     * the 6h cache, so the app re-requests the same interstitial on every sync indefinitely.
     */
    @Test
    fun `expired session served as a 200 sign-in page clears cookies and demands re-auth`() = runTest {
        every { cookieStore.getCookies() } returns "expired=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            HtmlFixtures.load(HtmlFixtures.SIGN_IN_CONTINUE_TO_TESTING),
            "https://play.google.com/apps/testing/com.example.betaapp",
        )

        try {
            val info = checker.checkBetaDetailed("com.example.betaapp")
            error("Expected AuthenticationRequiredException but got ${info.status}")
        } catch (_: AuthenticationRequiredException) {
            coVerify { cookieStore.clear() }
        }
    }

    private fun fakeResponse(code: Int, body: String, finalUrl: String, isRedirect: Boolean = false): Response {
        val request = Request.Builder().url(finalUrl).build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("text/html".toMediaType()))
            .apply {
                if (isRedirect) {
                    header("Location", "https://accounts.google.com/signin")
                }
            }
            .build()
    }
}
