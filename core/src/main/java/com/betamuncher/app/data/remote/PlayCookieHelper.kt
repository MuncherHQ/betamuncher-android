package com.betamuncher.app.data.remote

import android.webkit.CookieManager

/**
 * Collects Google session cookies from the WebView cookie jar and validates
 * that the session includes auth tokens needed for Play Store requests.
 *
 * Collection is **allowlisted by cookie name** ([RETAINED_COOKIE_NAMES]). The WebView jar after
 * a Google sign-in holds far more than `play.google.com/apps/testing` needs — notably the
 * `accounts.google.com`-scoped login cookies (`LSID`, `__Host-GAPS`, `__Host-3PLSID`, …) and a
 * pile of ads/measurement cookies. Persisting those would put credentials on disk that this app
 * has no use for, so anything not on the list is discarded before it ever reaches [CookieStore].
 */
object PlayCookieHelper {

    private val COOKIE_URLS = listOf(
        "https://play.google.com",
        "https://google.com",
        "https://accounts.google.com",
    )

    private val AUTH_COOKIE_NAMES = setOf(
        "SID",
        "HSID",
        "SSID",
        "APISID",
        "SAPISID",
    )

    /**
     * The only cookie names persisted from the sign-in WebView.
     *
     * Deliberately conservative: dropping a cookie Google actually checks breaks sign-in for
     * every user, so the whole `*PSID`/`*PAPISID`/`*PSIDCC`/`*PSIDTS` family is kept even though
     * only some members are strictly required. What is dropped is everything scoped to
     * `accounts.google.com` (the login-flow credentials) and everything used for ads,
     * measurement or search personalisation.
     */
    internal val RETAINED_COOKIE_NAMES = setOf(
        // Classic web-session auth triple + the SAPISIDHASH pair. play.google.com authenticates
        // requests with these; `hasAuthCookies` also keys off them.
        "SID",
        "HSID",
        "SSID",
        "APISID",
        "SAPISID",
        // Partitioned (first-party / third-party) equivalents of SID and SAPISID. Modern Google
        // endpoints increasingly require these rather than the bare SID.
        "__Secure-1PSID",
        "__Secure-3PSID",
        "__Secure-1PAPISID",
        "__Secure-3PAPISID",
        // Session continuity / rotation companions. Google rejects a session whose SIDTS is
        // missing once it has issued one, so they travel with the SIDs above.
        "SIDCC",
        "__Secure-1PSIDCC",
        "__Secure-3PSIDCC",
        "__Secure-1PSIDTS",
        "__Secure-3PSIDTS",
        // Non-credential, but required for the page to render without a consent interstitial.
        "NID",
        "CONSENT",
        "SOCS",
    )

    private val RETAINED_COOKIE_NAMES_LOWER = RETAINED_COOKIE_NAMES.map { it.lowercase() }.toSet()

    fun collectPlayCookies(): String? {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()

        // Order matters: play.google.com wins ties, since that is the host we replay against.
        val raw = COOKIE_URLS.mapNotNull { cookieManager.getCookie(it) }.joinToString("; ")
        return filterRetainedCookies(raw)
    }

    /** Whether a cookie named [name] is one of the few this app is allowed to persist. */
    internal fun isRetainedCookie(name: String): Boolean =
        name.lowercase() in RETAINED_COOKIE_NAMES_LOWER

    /**
     * Filters a raw `name=value; name=value` header down to [RETAINED_COOKIE_NAMES], preserving
     * the order and the first occurrence of each name. Returns null when nothing survives.
     */
    internal fun filterRetainedCookies(cookieHeader: String): String? {
        val seenNames = mutableSetOf<String>()
        return cookieHeader.split(";")
            .map { it.trim() }
            .filter { segment ->
                if (segment.isEmpty()) return@filter false
                val name = segment.substringBefore("=").trim()
                name.isNotEmpty() && isRetainedCookie(name) && seenNames.add(name.lowercase())
            }
            .joinToString("; ")
            .takeIf { it.isNotEmpty() }
    }

    fun hasAuthCookies(cookieHeader: String): Boolean {
        val names = cookieHeader.split(";")
            .map { it.trim().substringBefore("=").lowercase() }
        return AUTH_COOKIE_NAMES.any { authName ->
            names.any { it == authName.lowercase() }
        }
    }
}
