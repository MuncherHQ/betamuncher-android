package com.betamuncher.app.ui.screen.login

import com.betamuncher.app.data.remote.BetaHtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/**
 * Login used to declare success from a URL prefix plus the mere presence of auth-cookie *names*.
 * Both signals lie: Google sets SID-family cookies for partial and expired sessions, and Play
 * serves a sign-in interstitial at HTTP 200 on the requested URL. The result was a session that
 * `BetaChecker` immediately rejected, bouncing the user back to Login — a sign-in loop.
 *
 * Completion now requires the *rendered document* to pass the same [BetaHtmlParser.isSignInPage]
 * check `BetaChecker` applies. These tests cover the decoding step that feeds the parser, plus the
 * URL invariants the reported bug violated.
 *
 * See `docs/adr/0013-login-lands-off-the-beta-surface.md` and
 * `docs/adr/0015-login-starts-on-the-play-proof-page.md`.
 */
class LoginPageProofTest {

    private val parser = BetaHtmlParser()

    /** Wraps a body in the quotes `evaluateJavascript` puts around its result. */
    private fun jsLiteral(body: String): String = "\"" + body + "\""

    // ------------------------------------------------- evaluateJavascript literal decoding

    @Test
    fun `decodes a plain quoted literal`() {
        assertEquals("<html>hi</html>", decodeJsStringLiteral(jsLiteral("<html>hi</html>")))
    }

    @Test
    fun `decodes escaped quotes and backslashes`() {
        assertEquals(
            """<div class="a\b">""",
            decodeJsStringLiteral(jsLiteral("""<div class=\"a\\b\">""")),
        )
    }

    @Test
    fun `decodes whitespace escapes`() {
        assertEquals("a\nb\tc\rd", decodeJsStringLiteral(jsLiteral("""a\nb\tc\rd""")))
    }

    @Test
    fun `decodes unicode escapes`() {
        // Google's own DOM serialization escapes angle brackets this way.
        assertEquals("<title>", decodeJsStringLiteral(jsLiteral("""<title>""")))
    }

    @Test
    fun `returns null for a script that yielded nothing`() {
        assertNull(decodeJsStringLiteral("null"))
        assertNull(decodeJsStringLiteral(null))
    }

    @Test
    fun `returns null for an unquoted or truncated value`() {
        assertNull(decodeJsStringLiteral("not quoted"))
        assertNull(decodeJsStringLiteral("\""))
        assertNull(decodeJsStringLiteral(""))
    }

    @Test
    fun `does not drop a trailing lone backslash`() {
        assertEquals("""a\""", decodeJsStringLiteral(jsLiteral("""a\""")))
    }

    @Test
    fun `leaves a malformed unicode escape intact rather than losing characters`() {
        val decoded = decodeJsStringLiteral(jsLiteral("""\uZZZZ tail"""))
        assertTrue("expected the tail to survive, got: $decoded", decoded!!.contains("tail"))
    }

    // ------------------------------------------------- the property that actually matters

    @Test
    fun `a sign-in page survives decoding and is still recognized as sign-in`() {
        // The interstitial as evaluateJavascript hands it back: escaped quotes, newlines between
        // elements, unicode-escaped brackets.
        val body = """<html>\n<title>Sign in - Google Accounts""" +
            """</title>\n<input id=\"identifierId\">\n</html>"""
        val html = decodeJsStringLiteral(jsLiteral(body))
        assertTrue(
            "decoded HTML must still be classified as a sign-in page, got: $html",
            parser.isSignInPage(html!!),
        )
    }

    @Test
    fun `escaped attribute markers are recognized after decoding`() {
        // identifierId arrives inside an escaped attribute. BetaHtmlParser decodes \uXXXX itself,
        // so this composes with, rather than duplicates, the parser's own normalization.
        val html = decodeJsStringLiteral(jsLiteral("""<input id=\"identifierId\">"""))
        assertEquals("""<input id="identifierId">""", html)
        assertTrue(parser.isSignInPage(html!!))
    }

    @Test
    fun `an authenticated play page is not treated as sign-in`() {
        val html = decodeJsStringLiteral(
            jsLiteral("""<html>Your orders and subscriptions</html>"""),
        )
        assertFalse(parser.isSignInPage(html!!))
    }

    // ------------------------------------------------- the reported bug

    @Test
    fun `login never lands on a beta testing surface`() {
        // The landing page was /apps/testing/com.google.android.gms: it renders the very copy the
        // parser keys on, and it put a live "become a tester" button in front of a user who was
        // only trying to sign in.
        assertFalse(
            "login must not start on a Play beta testing page",
            LOGIN_START_URL.contains("apps/testing"),
        )
        assertFalse(
            "the Play verification page must not be a beta testing page either",
            PLAY_VERIFY_URL.contains("apps/testing"),
        )
    }

    @Test
    fun `login urls are reachable through the origin allowlist`() {
        assertTrue(isAllowedLoginUrl(LOGIN_START_URL))
        assertTrue(isAllowedLoginUrl(PLAY_VERIFY_URL))
    }

    @Test
    fun `the verify page is requested in english without disturbing the host checks`() {
        // isSignInPage's prose markers are English. A localized interstitial leaves only the
        // structural markers, so the page that proves the session asks for English explicitly.
        val query = URI(PLAY_VERIFY_URL).rawQuery.orEmpty()
        assertTrue("verify URL must request English, got: $PLAY_VERIFY_URL", "hl=en" in query.split('&'))
        // The phase-1 check and the in-page hostname guard both compare against PLAY_HOST; the
        // query string must not change what either of them sees.
        assertEquals(PLAY_HOST, loginUrlHost(PLAY_VERIFY_URL))
        assertEquals(PLAY_HOST, URI(PLAY_VERIFY_URL).host)
    }

    @Test
    fun `the page snapshot script refuses anything but a finished play document`() {
        // Both guards have to live in the JS, not in Kotlin state: currentUrl is written from
        // onPageStarted, which fires *before* the new document commits, so a poll landing in that
        // window would otherwise serialize the previous accounts.google.com page — not a sign-in
        // page, and therefore wrongly accepted as proof the session works against Play.
        assertTrue(PAGE_HTML_JS.contains("document.readyState === 'complete'"))
        assertTrue(PAGE_HTML_JS.contains("location.hostname === '$PLAY_HOST'"))
        // The rejection value must be falsy for the caller's isNullOrBlank() guard: an empty string
        // trivially passes `!isSignInPage(...)` and would be read as success.
        assertTrue(PAGE_HTML_JS.trimEnd().endsWith("''"))
    }

    @Test
    fun `login starts on the page that proves the session`() {
        // EmbeddedSetup was the start page in 0.1.0. It is Android's device-setup flow: it yields an
        // oauth_token and no web session, so sign-in hung after "I agree". Starting on the proof page
        // makes Google's own `continue` redirect bring the user back to it.
        assertEquals(PLAY_VERIFY_URL, LOGIN_START_URL)
        assertFalse(LOGIN_START_URL.contains("EmbeddedSetup"))
        // Google refuses its OAuth authorization endpoint inside embedded WebViews.
        assertFalse(LOGIN_START_URL.contains("/o/oauth2/"))
    }
}
