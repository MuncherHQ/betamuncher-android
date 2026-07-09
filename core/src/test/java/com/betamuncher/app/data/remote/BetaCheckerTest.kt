package com.betamuncher.app.data.remote

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class BetaCheckerTest {

    private val okHttpClient = mockk<OkHttpClient>()
    private val cookieStore = mockk<CookieStore>(relaxed = true)
    private val parser = BetaHtmlParser()

    private lateinit var checker: BetaChecker

    @Before
    fun setUp() {
        checker = BetaChecker(okHttpClient, cookieStore, parser)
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

    private fun fakeResponse(
        code: Int,
        body: String,
        finalUrl: String,
        isRedirect: Boolean = false,
    ): Response {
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
