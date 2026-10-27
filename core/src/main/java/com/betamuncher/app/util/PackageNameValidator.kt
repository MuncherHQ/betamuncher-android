package com.betamuncher.app.util

import java.net.URI
import java.net.URISyntaxException

object PackageNameValidator {
    // Android package name: segments of [a-zA-Z][a-zA-Z0-9_]* separated by dots, at least 2 segments
    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    private const val PLAY_HOST = "play.google.com"
    private const val STORE_LISTING_PATH = "/store/apps/details"
    private const val TESTING_PATH_PREFIX = "/apps/testing/"

    fun isValid(packageName: String): Boolean = packageName.length <= 255 && PACKAGE_NAME_REGEX.matches(packageName)

    /**
     * What a user typed or pasted, reduced to the package name it stands for: the id of a
     * recognised Play link (see [extractFromPlayUrl]), otherwise the text itself, trimmed.
     *
     * Case is never touched. Package names are case-sensitive and real ones carry capitals
     * (`com.UCMobile.intl`), so lowercasing input makes those apps impossible to add. The result
     * is not validated either; callers still pass it through [isValid].
     */
    fun fromUserInput(input: String): String {
        val trimmed = input.trim()
        return extractFromPlayUrl(trimmed) ?: trimmed
    }

    /**
     * The package name a Google Play link points at, or null when [input] is not one.
     *
     * Recognises the three forms a user can copy: a web store listing
     * (`https://play.google.com/store/apps/details?id=…`, whose parameters Play's share sheet and
     * browsers emit in any order), a beta testing page
     * (`https://play.google.com/apps/testing/<pkg>`), and the Play app's `market://details?id=…`.
     * Any other host, path or scheme yields null rather than a guess, so a link that merely
     * carries an `id` parameter is not mistaken for one.
     */
    fun extractFromPlayUrl(input: String): String? {
        val uri = try {
            URI(input.trim())
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.rawPath.orEmpty().removeSuffix("/")
        val isPlayWebLink = (scheme == "https" || scheme == "http") && host == PLAY_HOST

        val packageName = when {
            scheme == "market" && host == "details" && path.isEmpty() -> queryParameter(uri, "id")
            !isPlayWebLink -> null
            path == STORE_LISTING_PATH -> queryParameter(uri, "id")
            path.startsWith(TESTING_PATH_PREFIX) -> path.removePrefix(TESTING_PATH_PREFIX).takeIf { '/' !in it }
            else -> null
        }
        return packageName?.takeIf { it.isNotEmpty() }
    }

    private fun queryParameter(uri: URI, name: String): String? {
        val pair = uri.rawQuery?.split('&')?.firstOrNull { it.substringBefore('=') == name && '=' in it }
        return pair?.substringAfter('=')
    }
}
