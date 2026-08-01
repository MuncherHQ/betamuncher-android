package com.betamuncher.app.donation

import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The F-Droid binding. Its whole job is to serve funding links without pulling in Play Billing, so
 * the tests worth having are: it passes the links through untouched, and it stays inert for
 * everything tipping-related.
 *
 * The Play build's counterpart returning no links is not asserted here — it cannot be. The URLs
 * live in `app/src/fdroid`, so the Play variant cannot reference them at all, which the compiler
 * enforces more strongly than a test could. See ADR-0014.
 */
class ExternalLinksDonationManagerTest {

    private val sponsors = DonationLink(DonationLink.Kind.GITHUB_SPONSORS, "https://github.com/sponsors/acme")
    private val koFi = DonationLink(DonationLink.Kind.KO_FI, "https://ko-fi.com/acme")

    @Test
    fun `serves the links it was given, in order`() {
        val manager = ExternalLinksDonationManager(listOf(sponsors, koFi))

        assertEquals(listOf(sponsors, koFi), manager.externalLinks)
    }

    @Test
    fun `an empty link list is a normal state, not an error`() {
        // What an F-Droid build looks like before the donation handles are filled in: Settings then
        // renders no support section at all rather than a row leading nowhere.
        val manager = ExternalLinksDonationManager(emptyList())

        assertTrue(manager.externalLinks.isEmpty())
    }

    @Test
    fun `offers no tip tiers, so the in-app section never renders`() = runTest {
        val manager = ExternalLinksDonationManager(listOf(sponsors))

        assertTrue(manager.tiers.first().isEmpty())
    }

    @Test
    fun `emits no messages`() = runTest {
        val manager = ExternalLinksDonationManager(listOf(sponsors))

        assertEquals(emptyList<String>(), manager.messages.toList())
    }

    @Test
    fun `donate is inert rather than throwing`() = runTest {
        // Nothing should call this on F-Droid, since tiers is always empty and the UI drives off it.
        // If something does, it must no-op: a crash here would be a crash in Settings.
        val manager = ExternalLinksDonationManager(listOf(sponsors))

        manager.donate(mockk(relaxed = true), "donate_small")
    }
}
