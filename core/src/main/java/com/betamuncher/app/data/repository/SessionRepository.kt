package com.betamuncher.app.data.repository

import android.webkit.CookieManager
import com.betamuncher.app.data.remote.CookieStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the Google login session lifecycle. Centralizes cookie knowledge here so the UI layer
 * never touches [CookieStore] or the WebView cookie jar directly.
 */
@Singleton
class SessionRepository @Inject constructor(
    private val cookieStore: CookieStore,
) {

    fun isLoggedIn(): Boolean = cookieStore.hasCookies()

    suspend fun saveSession(cookies: String) = cookieStore.saveCookies(cookies)

    /** Full logout: clear the encrypted cookie store and the WebView cookie jar. */
    suspend fun logout() {
        cookieStore.clear()
        withContext(Dispatchers.IO) {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
        }
    }
}
