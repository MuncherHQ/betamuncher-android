package com.betamuncher.app.donation

/**
 * The project's funding destinations — **F-Droid build only**.
 *
 * This file lives in `app/src/fdroid` on purpose. Google Play's Payments policy exempts only
 * *tax-exempt* donations, and a voluntary tip to a developer is not one; linking out to Sponsors or
 * Ko-fi from a Play build is the anti-steering violation that got a comparable F-Droid+Play app
 * rejected. Keeping the URLs in a flavor source set means the Play variant *cannot* reference them
 * — the compiler enforces it, so a well-meaning move into `core/` fails the build rather than
 * quietly reaching the Play Store. See ADR-0014.
 *
 * Do not move this into `core/`, and do not add a `channel` check to work around it. If Play's
 * policy changes, or the External Content Links program is joined, that is a new ADR.
 */
internal object DonationLinks {
    // TODO: replace <TODO> with the real handles before release. Left as placeholders rather than
    // guessed so a wrong URL cannot ship silently; an unconfigured link is simply not offered.
    private const val GITHUB_SPONSORS = "https://github.com/sponsors/<TODO>"
    private const val KO_FI = "https://ko-fi.com/<TODO>"

    private const val PLACEHOLDER = "<TODO>"

    /**
     * Every link whose handle has actually been filled in.
     *
     * Empty is a normal state — before the handles are set, the F-Droid build shows no support
     * section at all rather than a row leading to a 404.
     */
    fun configured(): List<DonationLink> = listOf(
        DonationLink(DonationLink.Kind.GITHUB_SPONSORS, GITHUB_SPONSORS),
        DonationLink(DonationLink.Kind.KO_FI, KO_FI),
    ).filter { isConfigured(it.url) }

    private fun isConfigured(url: String): Boolean = !url.contains(PLACEHOLDER)
}
