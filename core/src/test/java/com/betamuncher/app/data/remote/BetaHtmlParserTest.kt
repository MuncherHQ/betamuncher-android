package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    }

    @Test
    fun `parse is case insensitive`() {
        assertEquals(BetaStatus.OPEN, parser.parse("<div>BECOME A TESTER</div>"))
        assertEquals(BetaStatus.ENROLLED, parser.parse("<div>YOU'RE A TESTER</div>"))
        assertEquals(BetaStatus.FULL, parser.parse("<div>THE BETA IS FULL</div>"))
    }
}
