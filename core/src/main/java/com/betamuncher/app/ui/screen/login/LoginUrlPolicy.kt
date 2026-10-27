package com.betamuncher.app.ui.screen.login

/** Neutral page the WebView is parked on when a navigation is rejected. */
internal const val BLANK_PAGE_URL = "about:blank"

/**
 * Google-owned registrable domains the sign-in WebView is allowed to reach.
 *
 * Stored **without** a leading dot and matched as `host == domain || host.endsWith(".$domain")`.
 * The suffix form is what rejects `accounts.google.com.evil.tld`; the equality form is what makes
 * the apex itself (`google.com`, `youtube.com`) reachable — a bare `endsWith(".google.com")`
 * check blocks the apex, which sign-in and consent flows do hit.
 */
internal val LOGIN_ALLOWED_DOMAINS = setOf(
    "google.com",
    "google.co.uk",
    "google.co.in",
    "googleapis.com",
    "gstatic.com",
    "youtube.com",
)

/** Whether [host] is on [LOGIN_ALLOWED_DOMAINS]. Case- and trailing-dot-insensitive. */
internal fun isAllowedLoginHost(host: String?): Boolean {
    val normalized = host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return false
    return LOGIN_ALLOWED_DOMAINS.any { normalized == it || normalized.endsWith(".$it") }
}

/** Lowercased scheme of [url], or null when it has none. */
internal fun loginUrlScheme(url: String?): String? {
    val schemeEnd = url?.indexOf("://") ?: return null
    if (schemeEnd <= 0) return null
    return url.substring(0, schemeEnd).lowercase()
}

/**
 * Host of [url], parsed leniently on purpose: this runs against whatever string the WebView
 * reports, and a strict [java.net.URI] parse throws on URLs containing characters Google's auth
 * redirects do not always escape. Userinfo is stripped (`https://accounts.google.com@evil.tld`
 * has host `evil.tld`), as are port and IPv6 brackets.
 */
internal fun loginUrlHost(url: String?): String? {
    val schemeEnd = url?.indexOf("://") ?: return null
    if (schemeEnd <= 0) return null
    val authority = url.substring(schemeEnd + 3)
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    val hostPort = authority.substringAfterLast('@')
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringAfter('[').substringBefore(']')
    } else {
        hostPort.substringBefore(':')
    }
    return host.lowercase().trimEnd('.').takeIf { it.isNotEmpty() }
}

/**
 * Whether the WebView may display [url]. Requires https on an allowlisted Google domain;
 * [BLANK_PAGE_URL] is permitted because it is where a rejected navigation is parked.
 */
internal fun isAllowedLoginUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    if (url == BLANK_PAGE_URL) return true
    if (loginUrlScheme(url) != "https") return false
    return isAllowedLoginHost(loginUrlHost(url))
}
