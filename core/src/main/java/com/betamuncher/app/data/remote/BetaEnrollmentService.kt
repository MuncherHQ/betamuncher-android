package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.PackageNameValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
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

        // Debug-only demo mode: simulate the round-trip against in-memory state. Checked before
        // the cookie lookup so the demo UI works without a session. Folds away in release builds
        // because DemoMode.IS_SUPPORTED is a compile-time const false.
        if (DemoMode.IS_SUPPORTED && DemoMode.isActive) {
            delay(DEMO_ACTION_DELAY_MS)
            DemoMode.setStatus(packageName, if (enroll) BetaStatus.ENROLLED else BetaStatus.OPEN)
            return EnrollmentResult.Success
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
                    // peekBody caps how much of the response is buffered. An unbounded
                    // body?.string() on a hostile or malfunctioning response could OOM the
                    // process; a Play beta page is far below this ceiling.
                    resp.body?.let { resp.peekBody(MAX_RESPONSE_BYTES).string() }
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

    /**
     * Build the `f.req` payload as `[["<package>","<action>"]]`.
     *
     * Built with [JSONArray] rather than string interpolation so the escaping is explicit. The
     * previous interpolated form happened to be safe only because [PackageNameValidator] rejects
     * `"` and `\`; relying on a validator elsewhere for injection safety here is not a guarantee.
     */
    private fun buildActionPayload(packageName: String, action: String): String =
        JSONArray()
            .put(JSONArray().put(packageName).put(action))
            .toString()

    companion object {
        /**
         * Minimum gap between any two enroll/leave actions, enforced here because this service is
         * the single chokepoint every caller passes through. Callers must not duplicate this
         * value — derive from [MIN_ACTION_SPACING_MS] instead. See `docs/adr/0008-*.md`.
         */
        const val RATE_LIMIT_MS = 5_000L

        /**
         * How long a caller driving a sequence of enrollments must wait between them. Deliberately
         * a hair past [RATE_LIMIT_MS] so clock granularity cannot land a call inside the window
         * and burn the attempt on [EnrollmentResult.RateLimited].
         */
        const val MIN_ACTION_SPACING_MS = RATE_LIMIT_MS + 100L

        /**
         * Backoff before the single retry a caller may make after an unexpected
         * [EnrollmentResult.RateLimited]. Comfortably past the window, since by definition the
         * caller's own spacing has already failed at this point.
         */
        const val RATE_LIMIT_RETRY_BACKOFF_MS = RATE_LIMIT_MS + 500L
        private val CSRF_REGEX = Regex("""CSRFToken['":\s]+['"]([^'"]+)['"]""")
        private val REDIRECT_CODES = 301..303

        /** Hard ceiling on how much of a Play response is buffered (2 MiB). */
        private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

        /** Simulated network latency for demo-mode enroll/leave (debug builds only). */
        private const val DEMO_ACTION_DELAY_MS = 1_000L
    }
}
