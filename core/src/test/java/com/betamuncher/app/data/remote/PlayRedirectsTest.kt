package com.betamuncher.app.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one predicate deciding whether a Play redirect ended the session. Getting it too wide logs
 * users out on every throttle; getting it too narrow leaves a dead session scanning forever.
 */
class PlayRedirectsTest {

    @Test
    fun `Google sign-in targets are sign-ins`() {
        listOf(
            "https://accounts.google.com/ServiceLogin?service=googleplay&continue=https://play.google.com/apps/testing/a.b",
            "https://accounts.google.com/signin/v2/identifier",
            "https://accounts.google.com/",
            "https://www.google.com/accounts/ServiceLogin",
            "https://play.google.com/ServiceLoginAuth",
        ).forEach { assertTrue(it, PlayRedirects.isSignIn(it.toHttpUrl())) }
    }

    @Test
    fun `other targets are not sign-ins`() {
        assertFalse(PlayRedirects.isSignIn(null))
        listOf(
            "https://play.google.com/apps/testing/com.example.app",
            "https://play.google.com/store/apps/details?id=com.example.app",
            "https://www.google.com/sorry/index?continue=https://play.google.com/apps/testing/a.b",
            // Look-alike hosts are not Google's, whatever their path says.
            "https://accounts.google.com.attacker.test/ServiceLogin",
            "https://attacker.test/accounts/ServiceLogin",
            "https://notgoogle.com/ServiceLogin",
        ).forEach { assertFalse(it, PlayRedirects.isSignIn(it.toHttpUrl())) }
    }

    @Test
    fun `only Google's sorry page is a rate limit`() {
        assertTrue(PlayRedirects.isRateLimit("https://www.google.com/sorry/index?continue=x".toHttpUrl()))
        assertTrue(PlayRedirects.isRateLimit("https://play.google.com/sorry/index".toHttpUrl()))

        assertFalse(PlayRedirects.isRateLimit(null))
        assertFalse(PlayRedirects.isRateLimit("https://attacker.test/sorry/index".toHttpUrl()))
        assertFalse(PlayRedirects.isRateLimit("https://accounts.google.com/ServiceLogin".toHttpUrl()))
        assertFalse(PlayRedirects.isRateLimit("https://play.google.com/apps/testing/sorry".toHttpUrl()))
    }

    @Test
    fun `target resolves a relative Location against the request`() {
        val target = PlayRedirects.target(redirect(location = "/sorry/index?continue=x"))

        assertEquals("https://play.google.com/sorry/index?continue=x", target.toString())
    }

    @Test
    fun `target is null without a Location`() {
        assertNull(PlayRedirects.target(redirect(location = null)))
    }

    private fun redirect(location: String?): Response = Response.Builder()
        .request(Request.Builder().url("https://play.google.com/apps/testing/com.example.app?hl=en").build())
        .protocol(Protocol.HTTP_1_1)
        .code(302)
        .message("Found")
        .body("".toResponseBody("text/html".toMediaType()))
        .apply { if (location != null) header("Location", location) }
        .build()
}
