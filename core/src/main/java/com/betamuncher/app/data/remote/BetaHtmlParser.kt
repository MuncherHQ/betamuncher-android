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
            ?.replace(HTML_TAG_REGEX, "")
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
        if (isBetaTestingPage(html)) return false

        val lower = normalizedSearchText(html)
        return lower.contains("sign in - google accounts") ||
            lower.contains("identifierid") ||
            (lower.contains("email or phone") && lower.contains("forgot email")) ||
            (lower.contains("sign in") && lower.contains("use your google account"))
    }

    internal fun isBetaTestingPage(html: String): Boolean {
        val lower = normalizedSearchText(html)
        return lower.containsAny(
            "become a tester",
            "already a beta tester",
            "already a tester",
            "you're a tester",
            "you are a tester",
            "leave the program",
            "join the beta",
            "apps/testing",
            "testing program",
            "beta program",
        )
    }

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
        private val VERSION_REGEX = Regex("""[Vv]ersion\s+(\d+\.\d+(?:\.\d+){0,2})""")
        private val VERSION_CODE_REGEX = Regex("""versionCode["\s:]+(\d+)""")
        private val CHANGELOG_REGEX = Regex(
            """[Ww]hat's new[^<]*(?:<(?!div[\s>])[^>]*>[^<]*)*<div[^>]*>([^<]*)""",
        )
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
    }
}
