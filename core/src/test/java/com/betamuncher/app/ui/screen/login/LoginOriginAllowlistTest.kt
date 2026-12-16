package com.betamuncher.app.ui.screen.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The login WebView is the app's only credential-entry surface, so the origin allowlist that
 * gates it (and the origin string shown to the user above it) is tested directly.
 */
class LoginOriginAllowlistTest {

    // ---------------------------------------------------------------- host allowlist

    @Test
    fun `allows google sign-in subdomains`() {
        listOf(
            "play.google.com",
            "accounts.google.com",
            "myaccount.google.com",
            "content-play.googleapis.com",
            "ssl.gstatic.com",
            "www.youtube.com",
            "accounts.google.co.uk",
            "accounts.google.co.in",
        ).forEach { host ->
            assertTrue("expected $host to be allowed", isAllowedLoginHost(host))
        }
    }

    @Test
    fun `allows the country domains google sets sign-in cookies on`() {
        // Sign-in ends with a main-frame SetSID redirect through the account's country domain. Only
        // google.co.uk and google.co.in were listed, so it was refused everywhere else.
        listOf(
            "accounts.google.com.tr",
            "accounts.google.de",
            "accounts.google.co.jp",
            "accounts.google.com.br",
            "google.fr",
        ).forEach { host ->
            assertTrue("expected $host to be allowed", isAllowedLoginHost(host))
        }
    }

    @Test
    fun `allows the apex domains themselves`() {
        // A bare endsWith(".google.com") test rejects these, which breaks legitimate consent and
        // interstitial hops through the apex.
        assertTrue(isAllowedLoginHost("google.com"))
        assertTrue(isAllowedLoginHost("youtube.com"))
        assertTrue(isAllowedLoginHost("googleapis.com"))
        assertTrue(isAllowedLoginHost("gstatic.com"))
    }

    @Test
    fun `rejects lookalike hosts that merely start with an allowlisted label`() {
        listOf(
            "accounts.google.com.evil.tld",
            "google.com.evil.tld",
            "youtube.com.attacker.net",
            "notgoogle.com",
            "evilgoogle.com",
            "google.com.tr.evil.tld",
            "notgoogle.com.tr",
            "google.evil.tld",
            "google.tld",
            "xgstatic.com",
        ).forEach { host ->
            assertFalse("expected $host to be rejected", isAllowedLoginHost(host))
        }
    }

    @Test
    fun `rejects empty and missing hosts`() {
        assertFalse(isAllowedLoginHost(null))
        assertFalse(isAllowedLoginHost(""))
        assertFalse(isAllowedLoginHost("."))
    }

    @Test
    fun `host matching ignores case and a trailing root dot`() {
        assertTrue(isAllowedLoginHost("ACCOUNTS.GOOGLE.COM"))
        assertTrue(isAllowedLoginHost("accounts.google.com."))
        assertFalse(isAllowedLoginHost("ACCOUNTS.GOOGLE.COM.EVIL.TLD"))
    }

    // ---------------------------------------------------------------- url parsing

    @Test
    fun `parses host scheme and port out of a url`() {
        assertEquals("accounts.google.com", loginUrlHost("https://accounts.google.com/signin?x=1"))
        assertEquals("accounts.google.com", loginUrlHost("https://accounts.google.com:443/signin"))
        assertEquals("https", loginUrlScheme("https://accounts.google.com/signin"))
        assertEquals("http", loginUrlScheme("HTTP://accounts.google.com/signin"))
        assertNull(loginUrlHost("about:blank"))
        assertNull(loginUrlScheme("about:blank"))
    }

    @Test
    fun `userinfo in the authority does not spoof the host`() {
        // https://accounts.google.com@evil.tld/ actually loads evil.tld.
        assertEquals("evil.tld", loginUrlHost("https://accounts.google.com@evil.tld/signin"))
        assertFalse(isAllowedLoginUrl("https://accounts.google.com@evil.tld/signin"))
    }

    @Test
    fun `path and query containing an allowlisted domain do not spoof the host`() {
        assertEquals("evil.tld", loginUrlHost("https://evil.tld/accounts.google.com/signin"))
        assertFalse(isAllowedLoginUrl("https://evil.tld/?next=https://accounts.google.com"))
    }

    // ---------------------------------------------------------------- url allowlist

    @Test
    fun `allows https google urls`() {
        assertTrue(isAllowedLoginUrl("https://play.google.com/apps/testing/com.example"))
        assertTrue(isAllowedLoginUrl("https://accounts.google.com/v3/signin/challenge"))
        assertTrue(isAllowedLoginUrl("https://google.com/"))
    }

    @Test
    fun `allows the blank parking page used when a navigation is rejected`() {
        assertTrue(isAllowedLoginUrl(BLANK_PAGE_URL))
    }

    @Test
    fun `rejects non-https schemes even on allowlisted hosts`() {
        assertFalse(isAllowedLoginUrl("http://accounts.google.com/signin"))
        assertFalse(isAllowedLoginUrl("javascript:alert(1)"))
        assertFalse(isAllowedLoginUrl("file:///data/data/com.betamuncher.app/x.html"))
        assertFalse(isAllowedLoginUrl("intent://accounts.google.com#Intent;scheme=https;end"))
        assertFalse(isAllowedLoginUrl("content://com.evil/x"))
    }

    @Test
    fun `rejects null blank and malformed urls`() {
        assertFalse(isAllowedLoginUrl(null))
        assertFalse(isAllowedLoginUrl(""))
        assertFalse(isAllowedLoginUrl("   "))
        assertFalse(isAllowedLoginUrl("accounts.google.com/signin"))
        assertFalse(isAllowedLoginUrl("://accounts.google.com"))
    }

    @Test
    fun `tolerates unescaped characters in the query rather than failing open`() {
        // A strict URI parse throws here; the check must still resolve the real host.
        assertTrue(isAllowedLoginUrl("https://accounts.google.com/signin?continue=a b|c"))
        assertFalse(isAllowedLoginUrl("https://evil.tld/signin?continue=a b|c"))
    }
}
