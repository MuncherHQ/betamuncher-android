package com.betamuncher.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    // ------------------------------------------------------- cookie-name allowlist

    @Test
    fun `retains the cookies play testing needs to authenticate`() {
        val kept = listOf(
            "SID",
            "HSID",
            "SSID",
            "APISID",
            "SAPISID",
            "__Secure-1PSID",
            "__Secure-3PSID",
            "__Secure-1PAPISID",
            "__Secure-3PAPISID",
            "SIDCC",
            "__Secure-1PSIDCC",
            "__Secure-3PSIDCC",
            "__Secure-1PSIDTS",
            "__Secure-3PSIDTS",
            "NID",
            "CONSENT",
            "SOCS",
        )
        kept.forEach { name ->
            assertTrue("expected $name to be retained", PlayCookieHelper.isRetainedCookie(name))
        }
        // The allowlist is exactly this set — adding a name silently is a security decision.
        assertEquals(kept.toSet(), PlayCookieHelper.RETAINED_COOKIE_NAMES)
    }

    @Test
    fun `drops accounts-scoped login credentials that play testing never needs`() {
        listOf(
            "LSID",
            "__Host-GAPS",
            "GAPS",
            "__Host-1PLSID",
            "__Host-3PLSID",
            "ACCOUNT_CHOOSER",
            "LSOLH",
            "OSID",
        ).forEach { name ->
            assertFalse("expected $name to be dropped", PlayCookieHelper.isRetainedCookie(name))
        }
    }

    @Test
    fun `drops ads measurement and personalisation cookies`() {
        listOf("1P_JAR", "AEC", "OTZ", "ANID", "DV", "S", "SEARCH_SAMESITE", "OGPC", "_ga")
            .forEach { name ->
                assertFalse("expected $name to be dropped", PlayCookieHelper.isRetainedCookie(name))
            }
    }

    @Test
    fun `filterRetainedCookies keeps only allowlisted names and preserves values`() {
        val raw = "SID=a; LSID=secret; __Secure-3PSID=b; 1P_JAR=2026-01-01; NID=c; __Host-GAPS=g"

        assertEquals("SID=a; __Secure-3PSID=b; NID=c", PlayCookieHelper.filterRetainedCookies(raw))
    }

    @Test
    fun `filterRetainedCookies is case-insensitive and de-duplicates`() {
        val raw = "sid=first; SID=second; __secure-1psid=x"

        assertEquals("sid=first; __secure-1psid=x", PlayCookieHelper.filterRetainedCookies(raw))
    }

    @Test
    fun `filterRetainedCookies returns null when nothing survives`() {
        assertNull(PlayCookieHelper.filterRetainedCookies("1P_JAR=x; AEC=y; LSID=z"))
        assertNull(PlayCookieHelper.filterRetainedCookies(""))
        assertNull(PlayCookieHelper.filterRetainedCookies(";;;"))
    }

    @Test
    fun `filterRetainedCookies does not match an allowlisted name as a substring`() {
        assertNull(PlayCookieHelper.filterRetainedCookies("ANDROID_SID=a; SID_EXTRA=b; XNID=c"))
    }
}
