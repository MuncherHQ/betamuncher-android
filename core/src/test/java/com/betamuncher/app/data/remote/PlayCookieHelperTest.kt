package com.betamuncher.app.data.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayCookieHelperTest {

    @Test
    fun `hasAuthCookies returns true when SID present`() {
        assertTrue(PlayCookieHelper.hasAuthCookies("SID=abc123; NID=xyz"))
    }

    @Test
    fun `hasAuthCookies returns true when SAPISID present`() {
        assertTrue(PlayCookieHelper.hasAuthCookies("SAPISID=abc123; CONSENT=YES"))
    }

    @Test
    fun `hasAuthCookies returns false for tracking cookies only`() {
        assertFalse(PlayCookieHelper.hasAuthCookies("NID=abc; CONSENT=YES; 1P_JAR=2026"))
    }
}
