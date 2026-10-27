package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.PackageNameValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed class EnrollmentResult {
    data class Success(val status: BetaStatus) : EnrollmentResult()
    data class Error(val message: String) : EnrollmentResult()
    data object RateLimited : EnrollmentResult()
    data object NoCookies : EnrollmentResult()
}

@Singleton
class BetaEnrollmentService internal constructor(
    private val okHttpClient: OkHttpClient,
    private val cookieStore: CookieStore,
    private val parser: BetaHtmlParser,
    private val clock: () -> Long,
) {
    @Inject
    constructor(
        @Named("play") okHttpClient: OkHttpClient,
        cookieStore: CookieStore,
        parser: BetaHtmlParser,
    ) : this(okHttpClient, cookieStore, parser, System::currentTimeMillis)

    private val mutex = Mutex()
    private val activePackages = mutableSetOf<String>()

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

    private suspend fun performAction(packageName: String, enroll: Boolean): EnrollmentResult {
        if (!PackageNameValidator.isValid(packageName)) {
            return EnrollmentResult.Error("Invalid package name")
        }

        // Debug-only demo mode: simulate the round-trip against in-memory state. Checked before
        // the cookie lookup so the demo UI works without a session. Folds away in release builds
        // because DemoMode.IS_SUPPORTED is a compile-time const false.
        if (DemoMode.IS_SUPPORTED && DemoMode.isActive) {
            delay(DEMO_ACTION_DELAY_MS)
            val status = if (enroll) BetaStatus.ENROLLED else BetaStatus.OPEN
            DemoMode.setStatus(packageName, status)
            return EnrollmentResult.Success(status)
        }

        val cookies = cookieStore.getCookies()
            ?: return EnrollmentResult.NoCookies

        // Rate limit: 1 action per 5 seconds and one active action per package. Only the
        // reservation is guarded by the mutex —
        // the network round-trips below run unlocked so a manual enroll never blocks behind a
        // background auto-enroll's in-flight request.
        val reserved = mutex.withLock {
            val now = clock()
            if (packageName in activePackages || now - lastActionTime < RATE_LIMIT_MS) {
                false
            } else {
                lastActionTime = now
                activePackages.add(packageName)
                true
            }
        }
        if (!reserved) return EnrollmentResult.RateLimited

        return try {
            withContext(Dispatchers.IO) {
                try {
                    performNetworkAction(packageName, cookies, enroll)
                } catch (e: IOException) {
                    EnrollmentResult.Error(e.message ?: "Network error")
                }
            }
        } finally {
            withContext(NonCancellable) {
                mutex.withLock { activePackages.remove(packageName) }
            }
        }
    }

    private suspend fun performNetworkAction(packageName: String, cookies: String, enroll: Boolean): EnrollmentResult {
        // Step 1: Fetch the beta page to extract CSRF token.
        // The action POST and the verification GET are both derived from this request, so they
        // inherit its English-pinned URL and Accept-Language header with it.
        val pageRequest = Request.Builder()
            .url(testingPageUrl(packageName))
            .header("Cookie", cookies)
            .header("User-Agent", PlayHttpConstants.USER_AGENT)
            .header("Accept-Language", BetaHtmlParser.ACCEPT_LANGUAGE)
            .build()

        val pageBody = okHttpClient.newCall(pageRequest).execute().use { resp ->
            // followRedirects(false) — session expiry surfaces as redirect, not final URL.
            if (resp.isRedirect) return unexpectedRedirect(resp, "Unexpected beta page redirect")
            if (!resp.isSuccessful) {
                return EnrollmentResult.Error("Failed to load beta page (${resp.code})")
            }
            if (PlayRedirects.isSignIn(resp.request.url)) {
                cookieStore.clear()
                return EnrollmentResult.NoCookies
            }
            // Keep the same response cap as beta checks so a malformed page cannot exhaust memory.
            resp.body?.let { resp.peekBody(MAX_RESPONSE_BYTES).string() }
                ?: return EnrollmentResult.Error("Empty response")
        }

        return if (parser.isSignInPage(pageBody)) {
            cookieStore.clear()
            EnrollmentResult.NoCookies
        } else {
            val csrfToken = extractCsrfToken(pageBody)
            if (csrfToken == null) {
                EnrollmentResult.Error("Could not extract CSRF token")
            } else {
                submitAction(pageRequest, packageName, csrfToken, enroll) ?: verifyAction(pageRequest, enroll)
            }
        }
    }

    private suspend fun submitAction(pageRequest: Request, packageName: String, csrfToken: String, enroll: Boolean): EnrollmentResult? {
        currentCoroutineContext().ensureActive()
        // Step 2: Submit enrollment/leave action with the same URL, cookies, and User-Agent.
        val actionValue = if (enroll) "1" else "0"
        val formBody = FormBody.Builder()
            .add("f.req", buildActionPayload(packageName, actionValue))
            .build()
        val actionRequest = pageRequest.newBuilder()
            .header("X-Same-Domain", "1")
            .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
            .header("X-CSRFToken", csrfToken)
            .post(formBody)
            .build()

        return okHttpClient.newCall(actionRequest).execute().use { resp ->
            lastActionTime = clock()
            val actionBody = resp.body?.let { resp.peekBody(MAX_RESPONSE_BYTES).string() }.orEmpty()
            val redirectUrl = PlayRedirects.target(resp)
            if (PlayRedirects.isSignIn(resp.request.url) || PlayRedirects.isSignIn(redirectUrl) || parser.isSignInPage(actionBody)) {
                cookieStore.clear()
                return EnrollmentResult.NoCookies
            }
            if (resp.isRedirect) {
                // Accept only this beta page as a redirect target; verification still must follow.
                if (!isSameBetaPage(redirectUrl, pageRequest.url)) {
                    return EnrollmentResult.Error("Unexpected action redirect")
                }
            } else if (!resp.isSuccessful) {
                return EnrollmentResult.Error("Action failed (${resp.code})")
            }
            null
        }
    }

    private suspend fun verifyAction(pageRequest: Request, enroll: Boolean): EnrollmentResult {
        currentCoroutineContext().ensureActive()
        // A 2xx or same-page redirect only acknowledges the request. Verify the account's
        // resulting state before recording enrollment history or reporting success.
        return okHttpClient.newCall(pageRequest).execute().use { resp ->
            if (resp.isRedirect) return unexpectedRedirect(resp, "Unexpected verification redirect")
            if (PlayRedirects.isSignIn(resp.request.url)) {
                cookieStore.clear()
                return EnrollmentResult.NoCookies
            }
            if (!resp.isSuccessful) {
                return EnrollmentResult.Error("Could not verify action (${resp.code})")
            }
            val body = resp.body?.let { resp.peekBody(MAX_RESPONSE_BYTES).string() }
                ?: return EnrollmentResult.Error("Empty verification response")
            if (parser.isSignInPage(body)) {
                cookieStore.clear()
                return EnrollmentResult.NoCookies
            }
            val status = parser.parse(body)
            val verified = if (enroll) {
                status == BetaStatus.ENROLLED
            } else {
                status == BetaStatus.OPEN || status == BetaStatus.FULL || status == BetaStatus.NONE
            }
            if (verified) {
                EnrollmentResult.Success(status)
            } else {
                EnrollmentResult.Error("Could not verify beta ${if (enroll) "enrollment" else "departure"}")
            }
        }
    }

    /**
     * A redirect where the beta page was expected. Only a redirect to Google sign-in ends the
     * session; anything else — the `/sorry/` page Google rate-limits with, an unknown target, no
     * `Location` — fails this attempt and must not wipe the cookies of a still-valid session.
     */
    private suspend fun unexpectedRedirect(resp: Response, message: String): EnrollmentResult {
        if (!PlayRedirects.isSignIn(PlayRedirects.target(resp))) return EnrollmentResult.Error(message)
        cookieStore.clear()
        return EnrollmentResult.NoCookies
    }

    private fun extractCsrfToken(html: String): String? = CSRF_REGEX.find(html)?.groupValues?.get(1)

    /**
     * The testing page this service acts on — the only place it is built. Assembled with
     * [HttpUrl.Builder] so the package name is encoded as a single path segment, and pinned to
     * English because verification parses the page with [BetaHtmlParser]. Not shared with
     * `PlayStoreUrls`, which is UI navigation; see its KDoc.
     */
    private fun testingPageUrl(packageName: String): HttpUrl = HttpUrl.Builder()
        .scheme("https")
        .host("play.google.com")
        .addPathSegments("apps/testing")
        .addPathSegment(packageName)
        .addQueryParameter("hl", BetaHtmlParser.PAGE_LANGUAGE)
        .build()

    // Compares paths only: a redirect back to the page without the `hl` query is still this page.
    private fun isSameBetaPage(redirect: HttpUrl?, page: HttpUrl): Boolean {
        if (redirect == null || redirect.username.isNotEmpty() || redirect.password.isNotEmpty()) return false
        return redirect.scheme == page.scheme && redirect.host == page.host &&
            redirect.port == page.port && redirect.encodedPath == page.encodedPath
    }

    /**
     * Build the `f.req` payload as `[["<package>","<action>"]]`.
     *
     * Built with [JSONArray] rather than string interpolation so the escaping is explicit. The
     * previous interpolated form happened to be safe only because [PackageNameValidator] rejects
     * `"` and `\`; relying on a validator elsewhere for injection safety here is not a guarantee.
     */
    private fun buildActionPayload(packageName: String, action: String): String = JSONArray()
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

        /** Hard ceiling on how much of a Play response is buffered (2 MiB). */
        private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

        /** Simulated network latency for demo-mode enroll/leave (debug builds only). */
        private const val DEMO_ACTION_DELAY_MS = 1_000L
    }
}
