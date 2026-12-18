package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.PackageNameValidator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import kotlin.random.Random

class BetaChecker internal constructor(
    private val okHttpClient: OkHttpClient,
    private val cookieStore: CookieStore,
    private val parser: BetaHtmlParser,
    private val ioDispatcher: CoroutineDispatcher,
) {
    @Inject
    constructor(
        @Named("play") okHttpClient: OkHttpClient,
        cookieStore: CookieStore,
        parser: BetaHtmlParser,
    ) : this(okHttpClient, cookieStore, parser, Dispatchers.IO)

    /**
     * Check beta status for a single package.
     * Throws [AuthenticationRequiredException] when cookies are missing or expired.
     */
    suspend fun checkBeta(packageName: String): BetaStatus = withContext(ioDispatcher) {
        checkBetaDetailed(packageName).status
    }

    /**
     * Check beta status for a single package with detailed info (version, changelog).
     */
    suspend fun checkBetaDetailed(packageName: String): BetaInfo = withContext(ioDispatcher) {
        if (!PackageNameValidator.isValid(packageName)) return@withContext BetaInfo(BetaStatus.UNKNOWN)

        // Debug-only demo mode. Checked before the cookie lookup so the demo UI works without a
        // session, and never persisted anywhere. Folds away in release (IS_SUPPORTED is const).
        if (DemoMode.IS_SUPPORTED && DemoMode.isActive) {
            return@withContext DemoMode.betaInfo(packageName)
        }

        val cookies = cookieStore.getCookies() ?: throw AuthenticationRequiredException()

        val request = Request.Builder()
            .url(testingPageUrl(packageName))
            .header("Cookie", cookies)
            .header("User-Agent", PlayHttpConstants.USER_AGENT)
            .header("Accept-Language", BetaHtmlParser.ACCEPT_LANGUAGE)
            .build()

        try {
            val response = okHttpClient.newCall(request).execute()
            response.use { resp ->
                if (resp.isRedirect) throwForRedirect(packageName, PlayRedirects.target(resp))

                if (resp.code == 404) {
                    return@withContext BetaInfo(BetaStatus.NONE)
                }

                if (resp.code == HTTP_TOO_MANY_REQUESTS) {
                    throw BetaCheckRateLimitedException(packageName, "HTTP ${resp.code}")
                }

                // A 403, a 5xx or anything else outside 2xx is an error page, not a beta page.
                // Parsed, it comes out UNKNOWN, and persisting that would wipe a known status
                // together with the FULL→OPEN marker that drives slot alerts and auto-enroll.
                if (!resp.isSuccessful) {
                    throw BetaCheckUnavailableException(packageName, "HTTP ${resp.code}")
                }

                if (PlayRedirects.isSignIn(resp.request.url)) {
                    cookieStore.clear()
                    throw AuthenticationRequiredException()
                }

                // peekBody caps how much of the response is pulled into memory. An unbounded
                // body?.string() on a hostile or malfunctioning response could OOM the sync
                // worker; a Play beta page is orders of magnitude below this ceiling.
                val body = resp.body?.let { resp.peekBody(MAX_RESPONSE_BYTES).string() }
                    ?: return@withContext BetaInfo(BetaStatus.UNKNOWN)
                val info = parser.parseDetailed(body)
                if (info.status == BetaStatus.UNKNOWN && parser.isSignInPage(body)) {
                    cookieStore.clear()
                    throw AuthenticationRequiredException()
                }
                info
            }
        } catch (e: AuthenticationRequiredException) {
            throw e
        } catch (e: IOException) {
            // Transient failure (connectivity blip, timeout). Do NOT return UNKNOWN —
            // the caller would persist it and clobber a previously-known status.
            throw BetaCheckUnavailableException(packageName, "network error", e)
        }
    }

    /**
     * Only a redirect to Google's sign-in means the session is gone. Anywhere else — the
     * `/sorry/` page Google throttles with, an unknown target, no `Location` at all — is not an
     * answer, so it must cost neither the session nor the cached status.
     */
    private suspend fun throwForRedirect(packageName: String, target: HttpUrl?): Nothing {
        if (PlayRedirects.isSignIn(target)) {
            cookieStore.clear()
            throw AuthenticationRequiredException()
        }
        if (PlayRedirects.isRateLimit(target)) {
            throw BetaCheckRateLimitedException(packageName, "redirected to ${target?.encodedPath}")
        }
        throw BetaCheckUnavailableException(packageName, "unexpected redirect to ${target?.host ?: "nowhere"}")
    }

    /**
     * Check multiple packages with rate limiting (200-500ms between requests), collected into one
     * map. Same loop as [checkBatchDetailed], so it stops at a rate limit too.
     */
    suspend fun checkBatch(packages: List<String>, onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> }): Map<String, BetaStatus> {
        val results = mutableMapOf<String, BetaStatus>()
        checkBatchDetailed(packages, onProgress = onProgress) { chunk -> chunk.mapValuesTo(results) { (_, info) -> info.status } }
        return results
    }

    /**
     * Check [packages] in order with detailed info (version, changelog), handing results to
     * [onChunk] after every [chunkSize] packages and once more after the last. Rate limited
     * (200-500ms between requests, across chunk boundaries too); [onProgress] counts over the
     * whole batch, not per chunk.
     *
     * Chunks let a caller persist a long scan as it goes, so a scan stopped part-way — by
     * WorkManager's 10-minute limit or a cancelled refresh — keeps every chunk already handed
     * over. Unavailable packages are simply absent from their chunk, so their cached status
     * survives; a chunk left with no results is not delivered.
     *
     * Returns true if throttled. Stops at the first [BetaCheckRateLimitedException], still delivering what the current chunk
     * holds: once Play is throttling, every further request only deepens the block.
     * [AuthenticationRequiredException] propagates, and chunks delivered before it stand.
     */
    suspend fun checkBatchDetailed(
        packages: List<String>,
        chunkSize: Int = Int.MAX_VALUE,
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
        onChunk: suspend (results: Map<String, BetaInfo>) -> Unit,
    ): Boolean {
        require(chunkSize > 0) { "chunkSize must be positive, was $chunkSize" }
        return withContext(ioDispatcher) {
            var rateLimited = false
            val pending = mutableMapOf<String, BetaInfo>()
            for ((index, pkg) in packages.withIndex()) {
                if (index > 0) paceRequests()
                try {
                    pending[pkg] = checkBetaDetailed(pkg)
                } catch (_: BetaCheckRateLimitedException) {
                    rateLimited = true
                    break
                } catch (_: BetaCheckUnavailableException) {
                    // Skip transient failures — leave the cached status untouched.
                }
                onProgress(index + 1, packages.size)
                if ((index + 1) % chunkSize == 0 && pending.isNotEmpty()) {
                    onChunk(pending.toMap())
                    pending.clear()
                }
            }
            if (pending.isNotEmpty()) {
                onChunk(pending.toMap())
            }
            rateLimited
        }
    }

    /**
     * The single definition of scan pacing (ADR-0006): a random 200–500 ms between consecutive
     * Play requests. Jitter rather than a fixed gap, so many installs do not settle into a
     * synchronized request pattern.
     */
    private suspend fun paceRequests() = delay(Random.nextLong(MIN_REQUEST_GAP_MS, MAX_REQUEST_GAP_MS))

    /**
     * The testing page this checker scrapes — the only place it is built. Assembled with
     * [HttpUrl.Builder] so the package name is encoded as a single path segment rather than
     * spliced into the URL, and pinned to English because [BetaHtmlParser] only reads English.
     * Not shared with `PlayStoreUrls`, which is UI navigation; see its KDoc.
     */
    private fun testingPageUrl(packageName: String): HttpUrl = HttpUrl.Builder()
        .scheme("https")
        .host("play.google.com")
        .addPathSegments("apps/testing")
        .addPathSegment(packageName)
        .addQueryParameter("hl", BetaHtmlParser.PAGE_LANGUAGE)
        .build()

    companion object {
        private const val MIN_REQUEST_GAP_MS = 200L
        private const val MAX_REQUEST_GAP_MS = 500L

        private const val HTTP_TOO_MANY_REQUESTS = 429

        /** Hard ceiling on how much of a Play response is buffered (2 MiB). */
        private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024
    }
}

/**
 * Thrown when a beta check produced no answer: a network error or timeout, a status outside 2xx
 * other than 404, or a redirect that is not a sign-in. Callers should skip the package and preserve
 * any previously cached status rather than downgrading it to [BetaStatus.UNKNOWN] (ADR-0006).
 */
open class BetaCheckUnavailableException(packageName: String, reason: String, cause: Throwable? = null) :
    Exception("Beta check unavailable for $packageName: $reason", cause)

/**
 * Play is throttling this client: HTTP 429, or a redirect to Google's `/sorry/` page. Unlike other
 * unavailability this is not about one package, so a batch stops at the first one instead of
 * moving on to the next request.
 */
class BetaCheckRateLimitedException(packageName: String, reason: String) : BetaCheckUnavailableException(packageName, reason)

/**
 * Reads where a Play response points. The `play` client never follows redirects (ADR-0006), so a
 * redirect's target is the only evidence of what it means, and only one kind of target means the
 * session is over. Treating every redirect as a sign-out logged users out whenever Google bounced
 * a request anywhere else — including to the `/sorry/` page it serves while rate limiting.
 *
 * Shared by [BetaChecker] and [BetaEnrollmentService] so a check and an enrollment can never
 * disagree about whether the same redirect ended the session.
 */
internal object PlayRedirects {

    private const val ACCOUNTS_HOST = "accounts.google.com"

    /** Where [response] redirects to, resolved against its request; null without a `Location`. */
    fun target(response: Response): HttpUrl? = response.header("Location")?.let { response.request.url.resolve(it) }

    /**
     * True only for Google's sign-in surface: anything on `accounts.google.com`, or a sign-in path
     * such as `/accounts/ServiceLogin` on another Google host.
     */
    fun isSignIn(url: HttpUrl?): Boolean {
        if (url == null || !isGoogleHost(url.host)) return false
        if (url.host == ACCOUNTS_HOST) return true
        val segments = url.pathSegments
        return segments.first() == "accounts" || segments.any { it.startsWith("ServiceLogin") }
    }

    /** True for Google's `/sorry/` interstitial, which it serves to clients it is throttling. */
    fun isRateLimit(url: HttpUrl?): Boolean = url != null && isGoogleHost(url.host) && url.pathSegments.first() == "sorry"

    private fun isGoogleHost(host: String): Boolean = host == "google.com" || host.endsWith(".google.com")
}
