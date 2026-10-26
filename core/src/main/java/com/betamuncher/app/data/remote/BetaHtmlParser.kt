package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import javax.inject.Inject

data class BetaInfo(
    val status: BetaStatus,
    val version: String? = null,
    val versionCode: Long? = null,
    val changelog: String? = null,
)

class BetaHtmlParser @Inject constructor() {

    fun parse(html: String): BetaStatus = parseDetailed(html).status

    fun parseDetailed(html: String): BetaInfo {
        val lower = normalizedSearchText(html)

        val status = when {
            lower.containsAny(
                "app not available",
                "not currently eligible",
                "isn't currently eligible",
                "not eligible for this app",
                "not eligible for this app's testing program",
            ) -> BetaStatus.FULL

            lower.containsAny(
                "become a tester",
                "join the beta",
                "join beta",
                "opt in",
                "join the test",
                "join testing",
            ) -> BetaStatus.OPEN

            lower.containsAny(
                "you're a tester",
                "you are a tester",
                "you're already a beta tester",
                "you are already a beta tester",
                "already a beta tester",
                "already a tester",
                "you're in the beta",
                "you are in the beta",
                "leave the program",
                "leave beta",
                "opt out",
            ) -> BetaStatus.ENROLLED

            lower.containsAny(
                "program is full",
                "beta is full",
                "no spots available",
                "temporarily closed",
                "currently closed",
                "not accepting testers",
                "closed for now",
                "beta program is full",
            ) -> BetaStatus.FULL

            lower.containsAny(
                "not found",
                "no tests",
                "doesn't have a testing program",
                "doesn't have an open testing program",
                "does not have a testing program",
                "no testing program",
                "this item isn't available",
            ) -> BetaStatus.NONE

            else -> BetaStatus.UNKNOWN
        }

        val version = VERSION_REGEX.find(html)?.groupValues?.get(1)
        val versionCode = VERSION_CODE_REGEX.find(html)?.groupValues?.get(1)?.toLongOrNull()
        val changelog = CHANGELOG_REGEX.find(html)?.groupValues?.get(1)
            // Line breaks carry meaning in release notes — Play separates bullets with <br>, so
            // stripping them outright would run the bullets together into one sentence.
            ?.replace(BR_TAG_REGEX, "\n")
            ?.replace(HTML_TAG_REGEX, "")
            ?.lineSequence()
            ?.joinToString("\n") { it.trim() }
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        return BetaInfo(
            status = status,
            version = version,
            versionCode = versionCode,
            changelog = changelog,
        )
    }

    /**
     * Detects a Google sign-in page. Authenticated Play beta pages often embed
     * accounts.google.com links — those must not be treated as sign-in.
     */
    fun isSignInPage(html: String): Boolean {
        val lower = normalizedSearchText(html)

        // Unambiguous markers: `identifierid` is the sign-in form's own input id and the title is
        // Google's own. Neither appears on an authenticated beta page, so they outrank the
        // beta-page guard below — an expired session served as HTTP 200 on the original URL is
        // still a sign-in page no matter what it links to.
        if (lower.contains("identifierid") || lower.contains("sign in - google accounts")) {
            return true
        }

        // The remaining signals are ordinary prose and can appear incidentally, so they only count
        // once we've ruled out an authenticated beta page (which commonly links to
        // accounts.google.com).
        if (isBetaTestingPage(lower)) return false

        return (lower.contains("email or phone") && lower.contains("forgot email")) ||
            (lower.contains("sign in") && lower.contains("use your google account"))
    }

    internal fun isBetaTestingPage(html: String): Boolean = isBetaTestingPageNormalized(
        normalizedSearchText(html)
    )

    /**
     * Every needle here must be user-visible copy that only a real beta page renders.
     *
     * `"apps/testing"` used to be in this list and was a bug: it is a URL fragment, not page copy,
     * so a sign-in interstitial carrying `continue=https://play.google.com/apps/testing/<pkg>`
     * matched it. That made [isSignInPage] return false for a genuine expired session, so cookies
     * were never cleared, `AuthenticationRequiredException` was never thrown, the user was never
     * sent back to Login, and — because UNKNOWN is deliberately not cached — the app refetched the
     * same interstitial on every sync forever. A link to a page is not evidence of being on it.
     */
    private fun isBetaTestingPageNormalized(lower: String): Boolean = lower.containsAny(
        "become a tester",
        "already a beta tester",
        "already a tester",
        "you're a tester",
        "you are a tester",
        "leave the program",
        "join the beta",
        "testing program",
        "beta program",
    )

    internal fun normalizedSearchText(html: String): String {
        var text = decodeUnicodeEscapes(html)
        text = text
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
        return text.lowercase()
    }

    private fun decodeUnicodeEscapes(input: String): String {
        val builder = StringBuilder(input.length)
        var index = 0
        while (index < input.length) {
            if (input[index] == '\\' &&
                index + 5 < input.length &&
                input[index + 1] == 'u'
            ) {
                val hex = input.substring(index + 2, index + 6)
                val code = hex.toIntOrNull(16)
                if (code != null) {
                    builder.append(code.toChar())
                    index += 6
                    continue
                }
            }
            builder.append(input[index])
            index++
        }
        return builder.toString()
    }

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { contains(it) }

    companion object {
        /**
         * Every phrase this parser matches is English, so every request whose page it reads must
         * ask Play for English. Play otherwise renders in the account's language, and a German or
         * Japanese page parses as UNKNOWN — which is never cached, so a non-English account would
         * re-request its whole app list on every sync and never see a status. `hl` is Play's own
         * language override; `Accept-Language` is sent alongside so no locale is left to fall
         * back on.
         */
        const val PAGE_LANGUAGE = "en"
        const val ACCEPT_LANGUAGE = "en-US,en;q=0.9"

        private val VERSION_REGEX = Regex("""[Vv]ersion\s+(\d+\.\d+(?:\.\d+){0,2})""")
        private val VERSION_CODE_REGEX = Regex("""versionCode["\s:]+(\d+)""")

        /**
         * The capture used to be `([^<]*)`, which stopped dead at the first inline tag — and Play
         * separates release-note bullets with `<br>`, so "Fixed <b>crash</b> on start" surfaced as
         * just "Fixed". It now consumes everything up to the closing `</div>`; inline markup is
         * removed afterwards (which is what made the [HTML_TAG_REGEX] strip reachable at all).
         *
         * The `(?:[^<]|<(?!/div>))*` alternation is unambiguous — a character either is `<` or
         * isn't — so there is no nested-quantifier backtracking to exploit on a hostile page.
         */
        private val CHANGELOG_REGEX = Regex(
            """[Ww]hat's new[^<]*(?:<(?!div[\s>])[^>]*>[^<]*)*<div[^>]*>((?:[^<]|<(?!/div>))*)""",
        )
        private val BR_TAG_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
    }
}
