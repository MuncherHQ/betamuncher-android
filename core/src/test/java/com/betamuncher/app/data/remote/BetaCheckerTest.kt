package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.DemoMode
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.junit.Assert.assertFalse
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
    fun `checkBetaDetailed clears cookies and throws on redirect to sign-in`() = runTest {
        every { cookieStore.getCookies() } returns "stale=cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            302,
            "",
            "https://play.google.com/apps/testing/com.example.app",
            location = "https://accounts.google.com/ServiceLogin?service=googleplay",
        )

        try {
            checker.checkBetaDetailed("com.example.app")
            error("Expected AuthenticationRequiredException")
        } catch (_: AuthenticationRequiredException) {
            coVerify { cookieStore.clear() }
        }
    }

    // --- Responses that are not an answer (ADR-0006) ---
    //
    // Only a parsed 2xx page or a 404 may write a status. Anything else used to be parsed like a
    // beta page, came out UNKNOWN, and overwrote a known status along with its FULL→OPEN marker;
    // and every redirect, wherever it pointed, wiped the session.

    @Test
    fun `HTTP 429 is rate limiting, not an answer and not a sign-out`() = runTest {
        stubResponse(fakeResponse(429, OPEN_PAGE, BETA_URL))

        assertThrows<BetaCheckRateLimitedException> { checker.checkBetaDetailed("com.example.app") }
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `server and permission errors are unavailable and never parsed`() = runTest {
        for (code in listOf(500, 503, 403)) {
            // The body would parse as OPEN; reaching the parser would turn an error into a status.
            stubResponse(fakeResponse(code, OPEN_PAGE, BETA_URL))

            val error = assertThrows<BetaCheckUnavailableException> { checker.checkBetaDetailed("com.example.app") }

            assertFalse("HTTP $code must not stop the batch", error is BetaCheckRateLimitedException)
        }
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `redirect to the rate-limit page keeps the session and is rate limiting`() = runTest {
        stubResponse(fakeResponse(302, "", BETA_URL, location = "https://www.google.com/sorry/index?continue=$BETA_URL"))

        assertThrows<BetaCheckRateLimitedException> { checker.checkBetaDetailed("com.example.app") }
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `redirect without a Location keeps the session and is unavailable`() = runTest {
        stubResponse(fakeResponse(302, "", BETA_URL))

        val error = assertThrows<BetaCheckUnavailableException> { checker.checkBetaDetailed("com.example.app") }

        assertFalse(error is BetaCheckRateLimitedException)
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `redirect to an unrelated page keeps the session and is unavailable`() = runTest {
        stubResponse(fakeResponse(301, "", BETA_URL, location = "https://play.google.com/store/apps/details?id=com.example.app"))

        val error = assertThrows<BetaCheckUnavailableException> { checker.checkBetaDetailed("com.example.app") }

        assertFalse(error is BetaCheckRateLimitedException)
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `a rate limit stops the batch and keeps the results it already has`() = runTest {
        val requested = stubPerPackage(mapOf("com.example.limited" to 429))
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))

        val results = batchChecker.checkAll(listOf("com.example.first", "com.example.limited", "com.example.never"))

        assertEquals(setOf("com.example.first"), results.keys)
        assertEquals(listOf("com.example.first", "com.example.limited"), requested)
    }

    @Test
    fun `the wishlist batch stops at a rate limit too`() = runTest {
        val requested = stubPerPackage(mapOf("com.example.first" to 429))
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))

        val results = batchChecker.checkBatch(listOf("com.example.first", "com.example.never"))

        assertEquals(emptyMap<String, BetaStatus>(), results)
        assertEquals(listOf("com.example.first"), requested)
    }

    @Test
    fun `an unavailable package is skipped without stopping the batch`() = runTest {
        val requested = stubPerPackage(mapOf("com.example.broken" to 503))
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))

        val results = batchChecker.checkAll(listOf("com.example.first", "com.example.broken", "com.example.last"))

        assertEquals(setOf("com.example.first", "com.example.last"), results.keys)
        assertEquals(3, requested.size)
    }

    // --- Chunked delivery: a long scan persists as it goes instead of all at the end ---

    @Test
    fun `results arrive in chunks while progress counts over the whole batch`() = runTest {
        stubPerPackage(emptyMap())
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))
        val chunks = mutableListOf<Set<String>>()
        val progress = mutableListOf<Pair<Int, Int>>()

        batchChecker.checkBatchDetailed(
            packages = (1..5).map { "com.example.app$it" },
            chunkSize = 2,
            onProgress = { checked, total -> progress += checked to total },
        ) { chunk -> chunks += chunk.keys }

        assertEquals(
            listOf(setOf("com.example.app1", "com.example.app2"), setOf("com.example.app3", "com.example.app4"), setOf("com.example.app5")),
            chunks,
        )
        assertEquals((1..5).map { it to 5 }, progress)
    }

    @Test
    fun `a chunk with nothing to persist is not delivered`() = runTest {
        stubPerPackage(mapOf("com.example.broken" to 503))
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))
        val chunks = mutableListOf<Set<String>>()

        batchChecker.checkBatchDetailed(listOf("com.example.first", "com.example.broken", "com.example.last"), chunkSize = 1) { chunk ->
            chunks += chunk.keys
        }

        assertEquals(listOf(setOf("com.example.first"), setOf("com.example.last")), chunks)
    }

    @Test
    fun `a rate limit still delivers the chunk in progress`() = runTest {
        stubPerPackage(mapOf("com.example.app3" to 429))
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))
        val chunks = mutableListOf<Set<String>>()

        val throttled = batchChecker.checkBatchDetailed((1..4).map { "com.example.app$it" }, chunkSize = 3) {
            chunks += it.keys
        }
        assertEquals(true, throttled)

        assertEquals(listOf(setOf("com.example.app1", "com.example.app2")), chunks)
    }

    /** ADR-0006 pacing must not reset at a chunk boundary, or every chunk opens with a burst. */
    @OptIn(ExperimentalCoroutinesApi::class) // TestCoroutineScheduler.currentTime
    @Test
    fun `requests stay 200 to 500 ms apart across chunk boundaries`() = runTest {
        every { cookieStore.getCookies() } returns "valid=cookie"
        val requestTimes = mutableListOf<Long>()
        every { okHttpClient.newCall(any()) } answers {
            val url = firstArg<Request>().url
            requestTimes += testScheduler.currentTime
            mockk<Call> { every { execute() } returns fakeResponse(200, OPEN_PAGE, url.toString()) }
        }
        val batchChecker = BetaChecker(okHttpClient, cookieStore, parser, StandardTestDispatcher(testScheduler))

        batchChecker.checkBatchDetailed((1..6).map { "com.example.app$it" }, chunkSize = 2) { }

        val gaps = requestTimes.zipWithNext { earlier, later -> later - earlier }
        assertEquals(5, gaps.size)
        gaps.forEach { assertTrue("gap of $it ms", it in 200L until 500L) }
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

        val results = checker.checkAll(listOf("com.example.app"))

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

    private fun stubResponse(response: Response) {
        every { cookieStore.getCookies() } returns "valid=cookie"
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns response
    }

    /** Serves an open beta page for every package except those given a status code; returns the request log. */
    private fun stubPerPackage(codes: Map<String, Int>): List<String> {
        every { cookieStore.getCookies() } returns "valid=cookie"
        val requested = mutableListOf<String>()
        every { okHttpClient.newCall(any()) } answers {
            val url = firstArg<Request>().url
            val pkg = url.pathSegments.last()
            requested += pkg
            mockk<Call> { every { execute() } returns fakeResponse(codes[pkg] ?: 200, OPEN_PAGE, url.toString()) }
        }
        return requested
    }

    /** Runs a batch in one chunk and returns everything it delivered. */
    private suspend fun BetaChecker.checkAll(packages: List<String>): Map<String, BetaInfo> {
        val results = mutableMapOf<String, BetaInfo>()
        checkBatchDetailed(packages) { results += it }
        return results
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName} but got $e", e)
        }
        throw AssertionError("Expected ${T::class.simpleName} but nothing was thrown")
    }

    private fun fakeResponse(code: Int, body: String, finalUrl: String, location: String? = null): Response {
        val request = Request.Builder().url(finalUrl).build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("text/html".toMediaType()))
            .apply {
                if (location != null) {
                    header("Location", location)
                }
            }
            .build()
    }

    private companion object {
        const val BETA_URL = "https://play.google.com/apps/testing/com.example.app?hl=en"
        const val OPEN_PAGE = "<div>Become a tester</div>"
    }
}
