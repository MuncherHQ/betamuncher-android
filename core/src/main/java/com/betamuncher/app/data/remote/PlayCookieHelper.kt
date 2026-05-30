package com.betamuncher.app.data.remote

import android.webkit.CookieManager

/**
 * Collects Google session cookies from the WebView cookie jar and validates
 * that the session includes auth tokens needed for Play Store requests.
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

    fun collectPlayCookies(): String? {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()

        val seenNames = mutableSetOf<String>()
        val parts = mutableListOf<String>()

        for (url in COOKIE_URLS) {
            val raw = cookieManager.getCookie(url) ?: continue
            for (segment in raw.split(";")) {
                val trimmed = segment.trim()
                if (trimmed.isEmpty()) continue
                val name = trimmed.substringBefore("=").trim()
                if (name.isNotEmpty() && seenNames.add(name)) {
                    parts.add(trimmed)
                }
            }
        }

        return parts.joinToString("; ").takeIf { it.isNotEmpty() }
    }

    fun hasAuthCookies(cookieHeader: String): Boolean {
        val names = cookieHeader.split(";")
            .map { it.trim().substringBefore("=").lowercase() }
        return AUTH_COOKIE_NAMES.any { authName ->
            names.any { it == authName.lowercase() }
        }
    }
}
