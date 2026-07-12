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
    fun `hasAuthCookies returns true when HSID present`() {
        assertTrue(PlayCookieHelper.hasAuthCookies("HSID=abc123; NID=xyz"))
    }

    @Test
    fun `hasAuthCookies returns true when SSID present`() {
        assertTrue(PlayCookieHelper.hasAuthCookies("SSID=abc123; NID=xyz"))
    }

    @Test
    fun `hasAuthCookies returns true when APISID present`() {
        assertTrue(PlayCookieHelper.hasAuthCookies("APISID=abc123; NID=xyz"))
    }

    @Test
    fun `hasAuthCookies is case-insensitive on cookie names`() {
        assertTrue(PlayCookieHelper.hasAuthCookies("sid=abc123; nid=xyz"))
        assertTrue(PlayCookieHelper.hasAuthCookies("SaPiSiD=abc123; nid=xyz"))
    }

    @Test
    fun `hasAuthCookies returns false for tracking cookies only`() {
        assertFalse(PlayCookieHelper.hasAuthCookies("NID=abc; CONSENT=YES; 1P_JAR=2026"))
    }

    @Test
    fun `hasAuthCookies returns false for empty or malformed header`() {
        assertFalse(PlayCookieHelper.hasAuthCookies(""))
        assertFalse(PlayCookieHelper.hasAuthCookies("   "))
        assertFalse(PlayCookieHelper.hasAuthCookies(";;;"))
        assertFalse(PlayCookieHelper.hasAuthCookies("=noname; alsobad"))
    }

    @Test
    fun `hasAuthCookies does not match auth name as substring of another cookie`() {
        // "ANDROID_SID" contains "SID" but is a distinct cookie name — must not match.
        assertFalse(PlayCookieHelper.hasAuthCookies("ANDROID_SID=abc; NID=xyz"))
    }
}
