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

    /**
     * Authoritative session check. Reading the cookie store decrypts from disk, so it runs on
     * [Dispatchers.IO] — callers on the main thread (startup / composition) must use this,
     * never [isLoggedIn].
     */
    suspend fun checkLoggedIn(): Boolean = withContext(Dispatchers.IO) { cookieStore.hasCookies() }

    /**
     * Blocking session check for the few callers that cannot suspend. Performs a synchronous
     * encrypted read, so it must not be called from the main thread; prefer [checkLoggedIn].
     */
    fun isLoggedIn(): Boolean = cookieStore.hasCookies()

    /**
     * Persists the session login captured. Returns false when the encrypted store could not keep
     * it; the caller must then not treat the user as signed in, because every later session check
     * would read "no session" and send them straight back to Login.
     */
    suspend fun saveSession(cookies: String): Boolean = cookieStore.saveCookies(cookies)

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
