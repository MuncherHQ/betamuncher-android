package com.betamuncher.app.data.remote

import com.betamuncher.app.util.PackageNameValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed class EnrollmentResult {
    data object Success : EnrollmentResult()
    data class Error(val message: String) : EnrollmentResult()
    data object RateLimited : EnrollmentResult()
    data object NoCookies : EnrollmentResult()
}

@Singleton
class BetaEnrollmentService @Inject constructor(
    @Named("play") private val okHttpClient: OkHttpClient,
    private val cookieStore: CookieStore,
) {
    private val mutex = Mutex()

    @Volatile
    private var lastActionTime = 0L

    /**
     * Enroll in a beta program for the given package.
     * Submits a POST request to Google Play's beta testing page.
     */
    suspend fun enroll(packageName: String): EnrollmentResult = performAction(packageName, enroll = true)

    /**
     * Leave a beta program for the given package.
     */
    suspend fun leave(packageName: String): EnrollmentResult = performAction(packageName, enroll = false)

    private suspend fun performAction(
        packageName: String,
        enroll: Boolean,
    ): EnrollmentResult {
        if (!PackageNameValidator.isValid(packageName)) {
            return EnrollmentResult.Error("Invalid package name")
        }

        val cookies = cookieStore.getCookies()
            ?: return EnrollmentResult.NoCookies

        // Rate limit: 1 action per 5 seconds. Only the reservation is guarded by the mutex —
        // the network round-trips below run unlocked so a manual enroll never blocks behind a
        // background auto-enroll's in-flight request.
        val reserved = mutex.withLock {
            val now = System.currentTimeMillis()
            if (now - lastActionTime < RATE_LIMIT_MS) {
                false
            } else {
                lastActionTime = now
                true
            }
        }
        if (!reserved) return EnrollmentResult.RateLimited

        return withContext(Dispatchers.IO) {
            try {
                // Step 1: Fetch the beta page to extract CSRF token
                val pageRequest = Request.Builder()
                    .url("https://play.google.com/apps/testing/$packageName")
                    .header("Cookie", cookies)
                    .header("User-Agent", PlayHttpConstants.USER_AGENT)
                    .build()

                val pageResponse = okHttpClient.newCall(pageRequest).execute()
                val pageBody = pageResponse.use { resp ->
                    // followRedirects(false) — session expiry surfaces as redirect, not final URL
                    if (resp.isRedirect || resp.code in REDIRECT_CODES) {
                        cookieStore.clear()
                        return@withContext EnrollmentResult.NoCookies
                    }
                    if (!resp.isSuccessful) {
                        return@withContext EnrollmentResult.Error("Failed to load beta page (${resp.code})")
                    }
                    if (resp.request.url.host.contains("accounts.google.com")) {
                        cookieStore.clear()
                        return@withContext EnrollmentResult.NoCookies
                    }
                    resp.body?.string()
                        ?: return@withContext EnrollmentResult.Error("Empty response")
                }

                val csrfToken = extractCsrfToken(pageBody)
                    ?: return@withContext EnrollmentResult.Error("Could not extract CSRF token")

                // Step 2: Submit enrollment/leave action
                val actionValue = if (enroll) "1" else "0"
                val formBody = FormBody.Builder()
                    .add("f.req", buildActionPayload(packageName, actionValue))
                    .build()

                val actionRequest = Request.Builder()
                    .url("https://play.google.com/apps/testing/$packageName")
                    .header("Cookie", cookies)
                    .header("User-Agent", PlayHttpConstants.USER_AGENT)
                    .header("X-Same-Domain", "1")
                    .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                    .header("X-CSRFToken", csrfToken)
                    .post(formBody)
                    .build()

                val actionResponse = okHttpClient.newCall(actionRequest).execute()
                actionResponse.use { resp ->
                    lastActionTime = System.currentTimeMillis()
                    if (resp.isSuccessful || resp.code == 302) {
                        EnrollmentResult.Success
                    } else {
                        EnrollmentResult.Error("Action failed (${resp.code})")
                    }
                }
            } catch (e: IOException) {
                EnrollmentResult.Error(e.message ?: "Network error")
            }
        }
    }

    private fun extractCsrfToken(html: String): String? {
        return CSRF_REGEX.find(html)?.groupValues?.get(1)
    }

    private fun buildActionPayload(packageName: String, action: String): String =
        """[["$packageName","$action"]]"""

    companion object {
        private const val RATE_LIMIT_MS = 5_000L
        private val CSRF_REGEX = Regex("""CSRFToken['":\s]+['"]([^'"]+)['"]""")
        private val REDIRECT_CODES = 301..303
    }
}
