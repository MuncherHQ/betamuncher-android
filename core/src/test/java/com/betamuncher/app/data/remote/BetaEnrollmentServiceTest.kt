package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.DemoMode
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.FormBody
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BetaEnrollmentServiceTest {

    private val okHttpClient = mockk<OkHttpClient>()
    private val cookieStore = mockk<CookieStore>(relaxed = true)

    private lateinit var service: BetaEnrollmentService

    @Before
    fun setUp() {
        DemoMode.reset()
        service = BetaEnrollmentService(okHttpClient, cookieStore, BetaHtmlParser())
    }

    @After
    fun tearDown() {
        DemoMode.reset()
    }

    // --- Rate-limit constant coupling (docs/adr/0008-enrollment-serialization-and-rate-limits.md) ---
    //
    // The service enforces the window; callers (HomeViewModel's batch loop, BetaSyncWorker's
    // auto-enroll) space themselves past it. Those used to be independent literals in three files,
    // so raising the service limit alone turned every batch enrollment into a cascade of
    // RateLimited failures. They are now derived; these tests fail if that derivation is broken.

    @Test
    fun `caller spacing clears the service rate-limit window`() {
        assertTrue(
            "MIN_ACTION_SPACING_MS must exceed RATE_LIMIT_MS or batch enrollment self-throttles",
            BetaEnrollmentService.MIN_ACTION_SPACING_MS > BetaEnrollmentService.RATE_LIMIT_MS,
        )
    }

    @Test
    fun `rate-limit retry backoff clears the service rate-limit window`() {
        assertTrue(
            "RATE_LIMIT_RETRY_BACKOFF_MS must exceed RATE_LIMIT_MS or the safety-net retry fails too",
            BetaEnrollmentService.RATE_LIMIT_RETRY_BACKOFF_MS > BetaEnrollmentService.RATE_LIMIT_MS,
        )
    }

    @Test
    fun `retry backoff is at least as patient as normal spacing`() {
        assertTrue(
            "A retry follows an attempt that already hit the window; it must not wait less",
            BetaEnrollmentService.RATE_LIMIT_RETRY_BACKOFF_MS >=
                BetaEnrollmentService.MIN_ACTION_SPACING_MS,
        )
    }

    @Test
    fun `enroll returns NoCookies when no cookies stored`() = runTest {
        every { cookieStore.getCookies() } returns null

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.NoCookies)
    }

    @Test
    fun `enroll returns Error for invalid package name`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val result = service.enroll("invalid package name!")

        assertTrue(result is EnrollmentResult.Error)
    }

    @Test
    fun `enroll returns Success on a valid form and successful action`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val pageHtml = joinPage()
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, pageHtml, "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "", "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "You are a tester", "https://play.google.com/apps/testing/com.example.app"),
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.Success)
    }

    @Test
    fun `enroll returns Error when the page has no join form`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<html>No form here</html>",
            "https://play.google.com/apps/testing/com.example.app",
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.Error)
        verify(exactly = 0) { okHttpClient.newCall(match { it.method == "POST" }) }
    }

    @Test
    fun `enroll returns NoCookies and clears cookies on redirect to accounts google com`() = runTest {
        every { cookieStore.getCookies() } returns "stale_cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<html>Sign in</html>",
            "https://accounts.google.com/signin/v2/identifier",
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.NoCookies)
        coVerify { cookieStore.clear() }
    }

    @Test
    fun `enroll returns NoCookies on HTTP redirect to sign-in`() = runTest {
        every { cookieStore.getCookies() } returns "stale_cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            302,
            "",
            "https://play.google.com/apps/testing/com.example.app",
            location = SIGN_IN_URL,
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.NoCookies)
        coVerify { cookieStore.clear() }
    }

    // Only a redirect to Google sign-in ends the session. Anything else used to wipe the cookies
    // too, so a throttled enrollment logged the user out of a session that was still valid.

    @Test
    fun `beta page redirect to the rate-limit page fails without signing out`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(fakeResponse(302, "", BETA_URL, location = "https://www.google.com/sorry/index?continue=$BETA_URL"))

        assertTrue(service.enroll("com.example.app") is EnrollmentResult.Error)

        coVerify(exactly = 0) { cookieStore.clear() }
        verify(exactly = 0) { okHttpClient.newCall(match { it.method == "POST" }) }
    }

    @Test
    fun `beta page redirect without a Location fails without signing out`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(fakeResponse(302, "", BETA_URL))

        assertTrue(service.enroll("com.example.app") is EnrollmentResult.Error)

        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `verification redirect elsewhere fails without signing out`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(302, "", BETA_URL, location = "https://play.google.com/store/apps/details?id=com.example.app"),
        )

        assertTrue(service.enroll("com.example.app") is EnrollmentResult.Error)

        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `verification redirect to sign-in clears expired cookies`() = runTest {
        every { cookieStore.getCookies() } returns "expired_after_post"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(302, "", BETA_URL, location = SIGN_IN_URL),
        )

        assertEquals(EnrollmentResult.NoCookies, service.enroll("com.example.app"))

        coVerify(exactly = 1) { cookieStore.clear() }
    }

    @Test
    fun `enroll returns Error when beta page returns non-success code`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            403,
            "",
            "https://play.google.com/apps/testing/com.example.app",
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.Error)
        assertTrue((result as EnrollmentResult.Error).message.contains("403"))
    }

    @Test
    fun `enroll returns RateLimited when called twice in quick succession`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val pageHtml = joinPage()
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, pageHtml, "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "", "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "You are a tester", "https://play.google.com/apps/testing/com.example.app"),
            // A fourth call would fetch the second action's form, but rate limiting fires first.
        )

        service.enroll("com.example.app") // first call — sets lastActionTime
        val result = service.enroll("com.example.app") // immediate second call

        assertTrue(result is EnrollmentResult.RateLimited)
    }

    @Test
    fun `same package cannot overlap verification while a different package remains unblocked`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        val now = AtomicLong(10_000L)
        service = BetaEnrollmentService(okHttpClient, cookieStore, BetaHtmlParser(), now::get)
        val verificationStarted = CompletableDeferred<Unit>()
        val releaseVerification = CountDownLatch(1)
        val originalGetCount = AtomicInteger()
        val otherGetCount = AtomicInteger()
        every { okHttpClient.newCall(any()) } answers {
            val request = firstArg<Request>()
            mockk<Call> {
                every { execute() } answers {
                    val body = if (request.method == "POST") {
                        ""
                    } else if (request.url.pathSegments.last() == "com.example.app") {
                        when (originalGetCount.incrementAndGet()) {
                            1 -> joinPage()

                            2 -> {
                                verificationStarted.complete(Unit)
                                check(releaseVerification.await(5, TimeUnit.SECONDS))
                                "You are a tester"
                            }

                            3 -> leavePage()

                            else -> joinPage()
                        }
                    } else {
                        if (otherGetCount.incrementAndGet() == 1) joinPage("com.other.app") else "You are a tester"
                    }
                    fakeResponse(200, body, request.url.toString())
                }
            }
        }
        val original = async { service.enroll("com.example.app") }
        try {
            verificationStarted.await()
            now.addAndGet(BetaEnrollmentService.MIN_ACTION_SPACING_MS)

            assertEquals(EnrollmentResult.RateLimited, service.leave("com.example.app"))
            assertEquals(EnrollmentResult.Success(BetaStatus.ENROLLED), service.enroll("com.other.app"))
            assertEquals(2, originalGetCount.get())
        } finally {
            releaseVerification.countDown()
        }
        assertEquals(EnrollmentResult.Success(BetaStatus.ENROLLED), original.await())
        now.addAndGet(BetaEnrollmentService.MIN_ACTION_SPACING_MS)

        assertEquals(EnrollmentResult.Success(BetaStatus.OPEN), service.leave("com.example.app"))
    }

    @Test
    fun `cancellation after initial GET prevents POST and releases the package reservation`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        val now = AtomicLong(10_000L)
        service = BetaEnrollmentService(okHttpClient, cookieStore, BetaHtmlParser(), now::get)
        val pageStarted = CompletableDeferred<Unit>()
        val releasePage = CountDownLatch(1)
        val getCount = AtomicInteger()
        every { okHttpClient.newCall(any()) } answers {
            val request = firstArg<Request>()
            mockk<Call> {
                every { execute() } answers {
                    val get = if (request.method == "GET") getCount.incrementAndGet() else 0
                    if (get == 1) {
                        pageStarted.complete(Unit)
                        check(releasePage.await(5, TimeUnit.SECONDS))
                    }
                    fakeResponse(200, if (get == 2) leavePage() else joinPage(), request.url.toString())
                }
            }
        }
        val cancelled = async { service.enroll("com.example.app") }
        try {
            pageStarted.await()
            cancelled.cancel()
        } finally {
            releasePage.countDown()
        }
        cancelled.join()
        verify(exactly = 0) { okHttpClient.newCall(match { it.method == "POST" }) }
        now.addAndGet(BetaEnrollmentService.MIN_ACTION_SPACING_MS)

        assertEquals(EnrollmentResult.Success(BetaStatus.OPEN), service.leave("com.example.app"))
    }

    @Test
    fun `leave returns Success on valid action`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val pageHtml = leavePage()
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, pageHtml, "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "", "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "Become a tester", "https://play.google.com/apps/testing/com.example.app"),
        )

        val result = service.leave("com.example.app")

        assertTrue(result is EnrollmentResult.Success)
    }

    @Test
    fun `enroll submits the page's own join form`() = runTest {
        val post = sentPost(joinPage()) { service.enroll("com.example.app") }

        assertEquals("$BETA_URL/join?hl=en-US", post.url.toString())
        assertEquals("$BETA_URL?hl=en", post.header("Referer"))
        val body = post.body as FormBody
        assertEquals(listOf("token" to "a+b=&c"), (0 until body.size).map { body.name(it) to body.value(it) })
    }

    @Test
    fun `leave submits the leave form and never the join form`() = runTest {
        val post = sentPost(joinPage() + leavePage()) { service.leave("com.example.app") }

        assertEquals("$BETA_URL/leave", post.url.newBuilder().query(null).build().toString())
    }

    /** The form is sent with the user's Google session, so a target that is not ours must not be used. */
    @Test
    fun `a form pointing anywhere else is never submitted`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        listOf(
            "https://play.google.com.attacker.test/apps/testing/com.example.app/join",
            "http://play.google.com/apps/testing/com.example.app/join",
            "//attacker.test/apps/testing/com.example.app/join",
            "/apps/testing/com.other.app/join",
            "/apps/testing/com.example.app/join/../leave",
        ).forEach { action ->
            service = BetaEnrollmentService(okHttpClient, cookieStore, BetaHtmlParser())
            responses(fakeResponse(200, joinPage(action = action), BETA_URL))

            assertTrue("submitted to $action", service.enroll("com.example.app") is EnrollmentResult.Error)
        }
        verify(exactly = 0) { okHttpClient.newCall(match { it.method == "POST" }) }
    }

    @Test
    fun `enrolling in a beta already joined on Play succeeds without another request`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(fakeResponse(200, "You are a tester. ${leavePage()}", BETA_URL))

        assertEquals(EnrollmentResult.Success(BetaStatus.ENROLLED), service.enroll("com.example.app"))

        verify(exactly = 1) { okHttpClient.newCall(any()) }
    }

    /**
     * Verification parses the page with BetaHtmlParser, which only reads English. The POST and the
     * verification GET are derived from the page request, so all three must carry the pin.
     */
    @Test
    fun `every enrollment request asks Play for the English testing page`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        val sentRequests = mutableListOf<Request>()
        val call = mockk<Call>()
        every { okHttpClient.newCall(capture(sentRequests)) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(200, "You are a tester", BETA_URL),
        )

        assertEquals(EnrollmentResult.Success(BetaStatus.ENROLLED), service.enroll("com.example.app"))

        assertEquals(listOf("GET", "POST", "GET"), sentRequests.map { it.method })
        sentRequests.forEach { request ->
            // The form's own target carries Play's spelling of the same language.
            assertTrue(request.url.queryParameter("hl").orEmpty().startsWith("en"))
            assertEquals("en-US,en;q=0.9", request.header("Accept-Language"))
        }
    }

    @Test
    fun `demo mode is inactive by default so enroll still requires real cookies`() = runTest {
        every { cookieStore.getCookies() } returns null

        assertTrue(!DemoMode.isActive)
        assertTrue(service.enroll("com.example.app") is EnrollmentResult.NoCookies)
    }

    @Test
    fun `POST redirects to sign-in clear expired cookies instead of reporting success`() = runTest {
        every { cookieStore.getCookies() } returns "expired_after_get"
        for (code in listOf(302, 303, 307, 308)) {
            service = BetaEnrollmentService(okHttpClient, cookieStore, BetaHtmlParser())
            responses(
                fakeResponse(200, joinPage(), BETA_URL),
                fakeResponse(code, "", BETA_URL, location = SIGN_IN_URL),
            )

            assertEquals(EnrollmentResult.NoCookies, service.enroll("com.example.app"))
        }
        coVerify(exactly = 4) { cookieStore.clear() }
    }

    @Test
    fun `GET sign-in HTML at the beta URL clears cookies before reading its form`() = runTest {
        every { cookieStore.getCookies() } returns "expired_cookie"
        responses(fakeResponse(200, "<title>Sign in - Google Accounts</title>${joinPage()}", BETA_URL))

        assertEquals(EnrollmentResult.NoCookies, service.enroll("com.example.app"))

        coVerify(exactly = 1) { cookieStore.clear() }
        verify(exactly = 1) { okHttpClient.newCall(any()) }
    }

    @Test
    fun `POST sign-in HTML with HTTP 200 clears expired cookies`() = runTest {
        every { cookieStore.getCookies() } returns "expired_after_get"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(200, "<input id='identifierId'>", BETA_URL),
        )

        assertEquals(EnrollmentResult.NoCookies, service.enroll("com.example.app"))

        coVerify(exactly = 1) { cookieStore.clear() }
        verify(exactly = 2) { okHttpClient.newCall(any()) }
    }

    @Test
    fun `same-page POST redirect succeeds only after verifying enrollment`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(302, "", BETA_URL, location = "/apps/testing/com.example.app"),
            fakeResponse(200, "You are a tester", BETA_URL),
        )

        assertEquals(EnrollmentResult.Success(BetaStatus.ENROLLED), service.enroll("com.example.app"))

        verify(exactly = 3) { okHttpClient.newCall(any()) }
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `unknown POST redirects are not followed with account cookies`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(302, "", BETA_URL, location = "https://play.google.com.attacker.test/apps/testing/com.example.app"),
        )

        assertTrue(service.enroll("com.example.app") is EnrollmentResult.Error)

        verify(exactly = 2) { okHttpClient.newCall(any()) }
        coVerify(exactly = 0) { cookieStore.clear() }
    }

    @Test
    fun `successful POST cannot claim enrollment when verification still shows an open beta`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(200, "Become a tester", BETA_URL),
        )

        assertTrue(service.enroll("com.example.app") is EnrollmentResult.Error)
    }

    @Test
    fun `successful POST cannot claim departure when verification still shows enrollment`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, leavePage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(200, "You are a tester", BETA_URL),
        )

        assertTrue(service.leave("com.example.app") is EnrollmentResult.Error)
    }

    @Test
    fun `unknown verification page cannot claim successful departure`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, leavePage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(200, "Unexpected Play response", BETA_URL),
        )

        assertTrue(service.leave("com.example.app") is EnrollmentResult.Error)
    }

    @Test
    fun `departure returns verified full state when the released slot is unavailable`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"
        responses(
            fakeResponse(200, leavePage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(200, "Beta program is full", BETA_URL),
        )

        assertEquals(EnrollmentResult.Success(BetaStatus.FULL), service.leave("com.example.app"))
    }

    @Test
    fun `verification sign-in page clears expired cookies after an accepted POST`() = runTest {
        every { cookieStore.getCookies() } returns "expired_after_post"
        responses(
            fakeResponse(200, joinPage(), BETA_URL),
            fakeResponse(200, "", BETA_URL),
            fakeResponse(200, "<title>Sign in - Google Accounts</title>", BETA_URL),
        )

        assertEquals(EnrollmentResult.NoCookies, service.enroll("com.example.app"))

        coVerify(exactly = 1) { cookieStore.clear() }
    }

    /** The join form as captured from Play on 2026-12-16, with a made-up token. */
    private fun joinPage(packageName: String = "com.example.app", action: String = "/apps/testing/$packageName/join?hl=en-US") =
        """<form method="POST" action="$action" class="joinForm"><input type="hidden" name="token" """ +
            """value="a+b=&amp;c"><input type="submit" class="action" value="Become a tester"></form>"""

    /** The leave form as captured from Play on 2026-12-16, with a made-up token. */
    private fun leavePage(packageName: String = "com.example.app") =
        """<form method="POST" action="/apps/testing/$packageName/leave?hl=en-US" class="leaveForm"><input type="hidden" """ +
            """name="token" value="tok"><input type="submit" value="Leave the program"></form>"""

    private suspend fun sentPost(page: String, action: suspend () -> EnrollmentResult): Request {
        every { cookieStore.getCookies() } returns "valid_cookie"
        val sent = mutableListOf<Request>()
        val call = mockk<Call>()
        every { okHttpClient.newCall(capture(sent)) } returns call
        every { call.execute() } returnsMany listOf(page, "", "").map { fakeResponse(200, it, BETA_URL) }
        action()
        return sent.single { it.method == "POST" }
    }

    private fun responses(vararg responses: Response) {
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany responses.toList()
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

    companion object {
        private const val BETA_URL = "https://play.google.com/apps/testing/com.example.app"
        private const val SIGN_IN_URL = "https://accounts.google.com/ServiceLogin?service=googleplay"
    }
}
