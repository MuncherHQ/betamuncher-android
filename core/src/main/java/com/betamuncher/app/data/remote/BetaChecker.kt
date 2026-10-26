package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.PackageNameValidator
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

class BetaChecker @Inject constructor(
    @Named("play") private val okHttpClient: OkHttpClient,
    private val cookieStore: CookieStore,
    private val parser: BetaHtmlParser,
) {

    /**
     * Check beta status for a single package.
     * Throws [AuthenticationRequiredException] when cookies are missing or expired.
     */
    suspend fun checkBeta(packageName: String): BetaStatus = withContext(Dispatchers.IO) {
        checkBetaDetailed(packageName).status
    }

    /**
     * Check beta status for a single package with detailed info (version, changelog).
     */
    suspend fun checkBetaDetailed(packageName: String): BetaInfo = withContext(Dispatchers.IO) {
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
        withContext(Dispatchers.IO) {
            val results = mutableMapOf<String, BetaStatus>()
            packages.forEachIndexed { index, pkg ->
                try {
                    results[pkg] = checkBeta(pkg)
                } catch (_: BetaCheckUnavailableException) {
                    // Skip transient failures — leave the cached status untouched.
                }
                onProgress(index + 1, packages.size)
                if (index < packages.lastIndex) {
                    delay(Random.nextLong(200, 500))
                }
            }
            results
        }

    /**
     * Check multiple packages with detailed info (version, changelog).
     * Rate limited (200-500ms between requests).
     */
    suspend fun checkBatchDetailed(
        packages: List<String>,
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<String, BetaInfo> = withContext(Dispatchers.IO) {
        val results = mutableMapOf<String, BetaInfo>()
        packages.forEachIndexed { index, pkg ->
            try {
                results[pkg] = checkBetaDetailed(pkg)
            } catch (_: BetaCheckUnavailableException) {
                // Skip transient failures — leave the cached status untouched.
            }
            onProgress(index + 1, packages.size)
            if (index < packages.lastIndex) {
                delay(Random.nextLong(200, 500))
            }
        }
        results
    }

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
