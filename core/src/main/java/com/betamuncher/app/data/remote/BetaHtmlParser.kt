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
        val lower = html.lowercase()

        val status = when {
            lower.containsAny(
                "become a tester",
                "join the beta",
                "opt in",
            ) -> BetaStatus.OPEN

            lower.containsAny(
                "you're a tester",
                "leave the program",
                "you are a tester",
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
            ) -> BetaStatus.FULL

            lower.containsAny(
                "not found",
                "no tests",
                "doesn't have a testing program",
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

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { contains(it) }

    companion object {
        private val VERSION_REGEX = Regex("""[Vv]ersion\s+(\d+\.\d+(?:\.\d+){0,2})""")
        private val VERSION_CODE_REGEX = Regex("""versionCode["\s:]+(\d+)""")
        private val CHANGELOG_REGEX = Regex(
            """[Ww]hat's new.*?<div[^>]*>(.*?)</div>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
    }
}
