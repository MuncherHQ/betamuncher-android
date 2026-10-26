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
                if (resp.isRedirect || resp.code in REDIRECT_CODES) {
                    cookieStore.clear()
                    throw AuthenticationRequiredException()
                }

                if (resp.code == 404) {
                    return@withContext BetaInfo(BetaStatus.NONE)
                }

                if (resp.request.url.host.contains("accounts.google.com")) {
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
            throw BetaCheckUnavailableException(packageName, e)
        }
    }

    /**
     * Check multiple packages with rate limiting (200-500ms between requests).
     */
    suspend fun checkBatch(packages: List<String>, onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> }): Map<String, BetaStatus> =
        checkBatchDetailed(packages, onProgress).mapValues { (_, info) -> info.status }

    /**
     * Check multiple packages with detailed info (version, changelog).
     * Rate limited (200-500ms between requests).
     */
    suspend fun checkBatchDetailed(
        packages: List<String>,
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<String, BetaInfo> = withContext(ioDispatcher) {
        val results = mutableMapOf<String, BetaInfo>()
        packages.forEachIndexed { index, pkg ->
            if (index > 0) paceRequests()
            try {
                results[pkg] = checkBetaDetailed(pkg)
            } catch (_: BetaCheckUnavailableException) {
                // Skip transient failures — leave the cached status untouched.
            }
            onProgress(index + 1, packages.size)
        }
        results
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

        private val REDIRECT_CODES = 301..303

        /** Hard ceiling on how much of a Play response is buffered (2 MiB). */
        private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024
    }
}

/**
 * Thrown when a beta check fails for a transient reason (network error, timeout).
 * Callers should skip the package and preserve any previously cached status rather
 * than downgrading it to [BetaStatus.UNKNOWN].
 */
class BetaCheckUnavailableException(packageName: String, cause: Throwable) : Exception("Beta check unavailable for $packageName", cause)
