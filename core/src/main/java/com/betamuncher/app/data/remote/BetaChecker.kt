package com.betamuncher.app.data.remote

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.PackageNameValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
        val cookies = cookieStore.getCookies() ?: throw AuthenticationRequiredException()

        val request = Request.Builder()
            .url("https://play.google.com/apps/testing/$packageName")
            .header("Cookie", cookies)
            .header("User-Agent", PlayHttpConstants.USER_AGENT)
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

                val body = resp.body?.string() ?: return@withContext BetaInfo(BetaStatus.UNKNOWN)
                val info = parser.parseDetailed(body)
                if (info.status == BetaStatus.UNKNOWN && parser.isSignInPage(body)) {
                    cookieStore.clear()
                    throw AuthenticationRequiredException()
                }
                info
            }
        } catch (e: AuthenticationRequiredException) {
            throw e
        } catch (_: IOException) {
            BetaInfo(BetaStatus.UNKNOWN)
        }
    }

    /**
     * Check multiple packages with rate limiting (200-500ms between requests).
     */
    suspend fun checkBatch(
        packages: List<String>,
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<String, BetaStatus> = withContext(Dispatchers.IO) {
        val results = mutableMapOf<String, BetaStatus>()
        packages.forEachIndexed { index, pkg ->
            results[pkg] = checkBeta(pkg)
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
            results[pkg] = checkBetaDetailed(pkg)
            onProgress(index + 1, packages.size)
            if (index < packages.lastIndex) {
                delay(Random.nextLong(200, 500))
            }
        }
        results
    }

    companion object {
        private val REDIRECT_CODES = 301..303
    }
}
