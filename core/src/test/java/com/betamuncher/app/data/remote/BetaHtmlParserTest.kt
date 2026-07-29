package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BetaHtmlParserTest {

    private val parser = BetaHtmlParser()

    @Test
    fun `parse detects open beta from Become a tester`() {
        assertEquals(BetaStatus.OPEN, parser.parse("<div>Become a tester</div>"))
    }

    @Test
    fun `parse detects open beta from Join the beta`() {
        assertEquals(BetaStatus.OPEN, parser.parse("<div>Join the beta</div>"))
    }

    @Test
    fun `parse detects open beta from Opt in`() {
        assertEquals(BetaStatus.OPEN, parser.parse("<div>Opt in</div>"))
    }

    @Test
    fun `parse detects enrolled from You're a tester`() {
        assertEquals(BetaStatus.ENROLLED, parser.parse("<div>You're a tester</div>"))
    }

    @Test
    fun `parse detects enrolled from Leave the program`() {
        assertEquals(BetaStatus.ENROLLED, parser.parse("<div>Leave the program</div>"))
    }

    @Test
    fun `parse detects full from program is full`() {
        assertEquals(BetaStatus.FULL, parser.parse("<div>The program is full</div>"))
    }

    @Test
    fun `parse detects full from beta is full`() {
        assertEquals(BetaStatus.FULL, parser.parse("<div>The beta is full</div>"))
    }

    @Test
    fun `parse detects full from not accepting testers`() {
        assertEquals(BetaStatus.FULL, parser.parse("<div>Not accepting testers</div>"))
    }

    @Test
    fun `parse detects none from no testing program`() {
        assertEquals(BetaStatus.NONE, parser.parse("<div>This app doesn't have a testing program</div>"))
    }

    @Test
    fun `parse returns unknown for unrecognized html`() {
        assertEquals(BetaStatus.UNKNOWN, parser.parse("<div>Something else entirely</div>"))
    }

    @Test
    fun `parseDetailed extracts version`() {
        val html = "<div>Become a tester</div><span>Version 1.2.3</span>"
        val info = parser.parseDetailed(html)
        assertEquals(BetaStatus.OPEN, info.status)
        assertEquals("1.2.3", info.version)
    }

    @Test
    fun `parseDetailed extracts versionCode`() {
        val html = "<div>Become a tester</div><div>versionCode: 42</div>"
        val info = parser.parseDetailed(html)
        assertEquals(42L, info.versionCode)
    }

    @Test
    fun `parseDetailed returns null version when not present`() {
        val html = "<div>Become a tester</div>"
        val info = parser.parseDetailed(html)
        assertNull(info.version)
        assertNull(info.versionCode)
    }

    @Test
    fun `parseDetailed extracts changelog`() {
        val html = """
            <div>Become a tester</div>
            <div>What's new</div><div class="content">Bug fixes and improvements</div>
        """.trimIndent()
        val info = parser.parseDetailed(html)
        assertEquals(BetaStatus.OPEN, info.status)
        // CHANGELOG_REGEX is the most fragile expression in the parser; asserting the status here
        // (as this test used to) exercised none of it.
        assertEquals("Bug fixes and improvements", info.changelog)
    }

    /**
     * Regression guard: the capture used to be `([^<]*)`, so the changelog stopped at the first
     * inline tag and "Fixed <b>crash</b> on start" surfaced as "Fixed".
     */
    @Test
    fun `parseDetailed reads through inline tags in the changelog`() {
        val html = "<div>What's new</div><div class=\"c\">Fixed <b>crash</b> on start</div>"
        assertEquals("Fixed crash on start", parser.parseDetailed(html).changelog)
    }

    /** Play separates release-note bullets with `<br>`; they must not run together. */
    @Test
    fun `parseDetailed preserves bullet breaks in the changelog`() {
        val html = "<div>What's new</div><div class=\"c\">Faster sync<br>Fixed a crash<br/>New icon</div>"
        assertEquals("Faster sync\nFixed a crash\nNew icon", parser.parseDetailed(html).changelog)
    }

    /** The capture must stop at the enclosing block, not swallow the rest of the document. */
    @Test
    fun `parseDetailed stops the changelog at the closing div`() {
        val html = "<div>What's new</div><div class=\"c\">Bug fixes</div><div>Unrelated section</div>"
        assertEquals("Bug fixes", parser.parseDetailed(html).changelog)
    }

    @Test
    fun `parseDetailed returns null changelog when there is no What's new block`() {
        assertNull(parser.parseDetailed("<div>Become a tester</div>").changelog)
    }

    @Test
    fun `parseDetailed returns null changelog for an empty What's new block`() {
        val html = "<div>What's new</div><div class=\"c\">   </div>"
        assertNull(parser.parseDetailed(html).changelog)
    }

    @Test
    fun `parse is case insensitive`() {
        assertEquals(BetaStatus.OPEN, parser.parse("<div>BECOME A TESTER</div>"))
        assertEquals(BetaStatus.ENROLLED, parser.parse("<div>YOU'RE A TESTER</div>"))
        assertEquals(BetaStatus.FULL, parser.parse("<div>THE BETA IS FULL</div>"))
    }

    @Test
    fun `parse detects open beta from unicode escaped json`() {
        val html = "<script>[\"\\u0042\\u0065\\u0063\\u006f\\u006d\\u0065 a tester\"]</script>"
        assertEquals(BetaStatus.OPEN, parser.parse(html))
    }

    @Test
    fun `parse detects none from no open testing program`() {
        assertEquals(
            BetaStatus.NONE,
            parser.parse("<div>This app doesn't have an open testing program</div>"),
        )
    }

    @Test
    fun `parse detects full from app not available for account`() {
        val html = """
            <h1>App not available</h1>
            <p>Your account isn't currently eligible for this app's testing program.</p>
            <div>Become a tester</div>
        """.trimIndent()
        assertEquals(BetaStatus.FULL, parser.parse(html))
    }

    @Test
    fun `parse detects enrolled from already a beta tester`() {
        assertEquals(BetaStatus.ENROLLED, parser.parse("<div>You are already a beta tester</div>"))
    }

    @Test
    fun `isSignInPage detects google accounts sign in`() {
        assertTrue(parser.isSignInPage("<title>Sign in - Google Accounts</title>"))
    }

    @Test
    fun `isSignInPage returns false for authenticated beta page with accounts link`() {
        val html = """
            <div>You are already a beta tester</div>
            <a href="https://accounts.google.com/ServiceLogin?continue=">Sign in</a>
        """.trimIndent()
        assertFalse(parser.isSignInPage(html))
        assertEquals(BetaStatus.ENROLLED, parser.parse(html))
    }

    @Test
    fun `parse returns unknown for sign in page`() {
        assertEquals(BetaStatus.UNKNOWN, parser.parse("<title>Sign in - Google Accounts</title>"))
    }

    // ------------------------------------------------------------------------
    // Realistically-shaped fixtures.
    //
    // The one-line `<div>` cases above are not what this parser meets in production: a Play
    // testing page is tens of thousands of bytes of minified script with the visible strings
    // buried in a partially `\uXXXX`-escaped `AF_initDataCallback` payload. The fixtures below
    // have that shape. They are SYNTHETIC — see core/src/test/resources/html/README.md — so a
    // pass here is weaker evidence than a pass against a real capture, which is still needed.
    // ------------------------------------------------------------------------

    @Test
    fun `parse finds an open beta buried in an escaped data payload`() {
        assertEquals(BetaStatus.OPEN, parser.parse(HtmlFixtures.load(HtmlFixtures.OPEN_BETA)))
    }

    @Test
    fun `parse finds enrolled in an escaped data payload`() {
        assertEquals(BetaStatus.ENROLLED, parser.parse(HtmlFixtures.load(HtmlFixtures.ENROLLED)))
    }

    @Test
    fun `parse finds full in an escaped data payload`() {
        assertEquals(BetaStatus.FULL, parser.parse(HtmlFixtures.load(HtmlFixtures.FULL)))
    }

    @Test
    fun `parse prefers ineligibility over the become-a-tester string on the same page`() {
        assertEquals(BetaStatus.FULL, parser.parse(HtmlFixtures.load(HtmlFixtures.INELIGIBLE)))
    }

    @Test
    fun `parse finds no testing program in an escaped data payload`() {
        assertEquals(BetaStatus.NONE, parser.parse(HtmlFixtures.load(HtmlFixtures.NO_PROGRAM)))
    }

    @Test
    fun `parseDetailed pulls version and changelog out of a full-size page`() {
        val info = parser.parseDetailed(HtmlFixtures.load(HtmlFixtures.OPEN_BETA))
        assertEquals(BetaStatus.OPEN, info.status)
        assertEquals("4.18.2", info.version)
        assertEquals(41802L, info.versionCode)
        assertEquals("Offline playback fixes and a faster cold start.", info.changelog)
    }

    @Test
    fun `an enrolled page with an accounts_google_com sign-out link is not a sign-in page`() {
        val html = HtmlFixtures.load(HtmlFixtures.ENROLLED)
        assertFalse(parser.isSignInPage(html))
        assertEquals(BetaStatus.ENROLLED, parser.parse(html))
    }

    /**
     * **KNOWN BUG — this test fails today. Do not "fix" it by relaxing the assertion.**
     *
     * When a Play session expires, Google serves an `accounts.google.com` sign-in interstitial
     * that carries the page you were heading for in a `continue=` parameter — here
     * `continue=https://play.google.com/apps/testing/<pkg>`.
     *
     * [BetaHtmlParser.isSignInPage] short-circuits to `false` whenever
     * [BetaHtmlParser.isBetaTestingPage] is true, and that helper matches the bare substring
     * `"apps/testing"`. The `continue=` URL contains it, so a genuine sign-in page is classified
     * as a beta page.
     *
     * Consequence chain, all silent:
     * `BetaChecker.checkBetaDetailed` parses the page as [BetaStatus.UNKNOWN], asks
     * `isSignInPage` (false), so it never calls `cookieStore.clear()` and never throws
     * `AuthenticationRequiredException`. `HomeViewModel` therefore never surfaces `NeedAuth`, the
     * user is never sent back to Login, and because `UNKNOWN` is deliberately excluded from the
     * 6h cache the app re-fetches the same interstitial on every sync, forever.
     *
     * The fix belongs in production code (this round's test agent may not touch it): the
     * `"apps/testing"` substring is not evidence of a beta page and should be dropped from
     * `isBetaTestingPage`, or `isSignInPage` should check its positive sign-in signals first and
     * only then consult `isBetaTestingPage`. Re-enable this test with that change.
     */
    @Test
    fun `a real sign-in page whose continue points at apps testing is still a sign-in page`() {
        val html = HtmlFixtures.load(HtmlFixtures.SIGN_IN_CONTINUE_TO_TESTING)

        // Preconditions: this really is a sign-in page and carries no beta wording of its own.
        assertTrue(html.contains("continue=https://play.google.com/apps/testing/"))
        assertTrue(html.contains("identifierId"))
        assertEquals(BetaStatus.UNKNOWN, parser.parse(html))

        assertTrue(
            "expired session goes undetected: cookies are never cleared and status sticks at UNKNOWN",
            parser.isSignInPage(html),
        )
    }

    /**
     * Regression guard for the root cause of the sign-in bug: `"apps/testing"` was once a needle in
     * [BetaHtmlParser.isBetaTestingPage], so a bare `continue=` link was enough to flip the
     * classification and mask an expired session. A link to a page is not evidence of being on it —
     * every needle must be user-visible copy that only a real beta page renders.
     */
    @Test
    fun `isBetaTestingPage ignores a continue URL pointing at apps testing`() {
        val signInOnly =
            "<a href=\"https://accounts.google.com/ServiceLogin?continue=" +
                "https://play.google.com/apps/testing/com.example.app\">Sign in</a>"

        assertFalse(
            "a mere link to apps/testing must not count as proof of a beta page",
            parser.isBetaTestingPage(signInOnly),
        )
    }

    /** The guard must still do its job: real beta copy is still recognised. */
    @Test
    fun `isBetaTestingPage still matches real beta page copy`() {
        assertTrue(
            parser.isBetaTestingPage("<div>You're a tester. You can leave the program anytime.</div>"),
        )
    }
}
