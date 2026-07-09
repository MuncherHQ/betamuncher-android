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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BetaEnrollmentServiceTest {

    private val okHttpClient = mockk<OkHttpClient>()
    private val cookieStore = mockk<CookieStore>(relaxed = true)

    private lateinit var service: BetaEnrollmentService

    @Before
    fun setUp() {
        service = BetaEnrollmentService(okHttpClient, cookieStore)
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
    fun `enroll returns Success on valid CSRF extraction and successful action`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val csrfHtml = """<div>CSRFToken: 'test-csrf-token-abc'</div>"""
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, csrfHtml, "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "", "https://play.google.com/apps/testing/com.example.app"),
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.Success)
    }

    @Test
    fun `enroll returns Error when CSRF token cannot be extracted`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns fakeResponse(
            200,
            "<html>No CSRF here</html>",
            "https://play.google.com/apps/testing/com.example.app",
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.Error)
        assertEquals("Could not extract CSRF token", (result as EnrollmentResult.Error).message)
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
            isRedirect = true,
        )

        val result = service.enroll("com.example.app")

        assertTrue(result is EnrollmentResult.NoCookies)
        coVerify { cookieStore.clear() }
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

        val csrfHtml = """<div>CSRFToken: 'tok'</div>"""
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, csrfHtml, "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "", "https://play.google.com/apps/testing/com.example.app"),
            // third call would be for the second enroll's CSRF fetch — but rate limit fires first
        )

        service.enroll("com.example.app")  // first call — sets lastActionTime
        val result = service.enroll("com.example.app")  // immediate second call

        assertTrue(result is EnrollmentResult.RateLimited)
    }

    @Test
    fun `leave returns Success on valid action`() = runTest {
        every { cookieStore.getCookies() } returns "valid_cookie"

        val csrfHtml = """CSRFToken: "leave-csrf-token" """
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returnsMany listOf(
            fakeResponse(200, csrfHtml, "https://play.google.com/apps/testing/com.example.app"),
            fakeResponse(200, "", "https://play.google.com/apps/testing/com.example.app"),
        )

        val result = service.leave("com.example.app")

        assertTrue(result is EnrollmentResult.Success)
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
