package com.betamuncher.app.ui.screen.login

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.remote.BetaHtmlParser
import com.betamuncher.app.data.remote.PlayCookieHelper
import com.betamuncher.app.data.remote.PlayHttpConstants
import com.betamuncher.app.util.DemoMode
import com.betamuncher.core.R

/** Taps on the lock icon needed to enter developer demo mode (debug builds only). */
private const val DEMO_MODE_TAP_COUNT = 5

@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.loginComplete) {
        if (state.loginComplete) onLoginSuccess()
    }

    when (state.loginMode) {
        LoginMode.EXPLANATION -> {
            LoginExplanation(
                onStart = { viewModel.startLogin() },
                onDemoMode = { viewModel.enableDemoMode() },
            )
        }
        LoginMode.WEB_VIEW -> {
            LoginWebView(onCookiesObtained = { viewModel.onCookiesObtained(it) })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginExplanation(onStart: () -> Unit, onDemoMode: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Hidden developer gesture: five taps on the lock enters demo mode. Debug builds only
            // — DemoMode.IS_SUPPORTED is a compile-time const false in release, so the gesture is
            // not wired up at all there (and LoginViewModel.enableDemoMode() no-ops regardless).
            var clickCount by remember { mutableStateOf(0) }
            val lockModifier = if (DemoMode.IS_SUPPORTED) {
                Modifier
                    .size(96.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        clickCount++
                        if (clickCount >= DEMO_MODE_TAP_COUNT) {
                            clickCount = 0
                            onDemoMode()
                        }
                    }
            } else {
                Modifier.size(96.dp)
            }
            Surface(
                shape = MaterialTheme.shapes.extraLargeIncreased,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = lockModifier,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(24.dp),
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = stringResource(R.string.login_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.login_description),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.login_security_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(40.dp))

            Button(
                onClick = onStart,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(
                    text = stringResource(R.string.login_continue),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            val context = LocalContext.current
            val linkColor = MaterialTheme.colorScheme.primary
            val legalPrefix = stringResource(R.string.login_legal_prefix)
            val legalTerms = stringResource(R.string.login_legal_terms)
            val legalAnd = stringResource(R.string.login_legal_and)
            val legalPrivacy = stringResource(R.string.login_legal_privacy)
            val legalText = buildAnnotatedString {
                append(legalPrefix)
                withLink(
                    LinkAnnotation.Clickable("terms") {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://betamuncher.com/terms")),
                        )
                    },
                ) {
                    pushStyle(SpanStyle(color = linkColor))
                    append(legalTerms)
                    pop()
                }
                append(legalAnd)
                withLink(
                    LinkAnnotation.Clickable("privacy") {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://betamuncher.com/privacy")),
                        )
                    },
                ) {
                    pushStyle(SpanStyle(color = linkColor))
                    append(legalPrivacy)
                    pop()
                }
            }
            Text(
                text = legalText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Where sign-in starts.
 *
 * This is **not** an OAuth endpoint and **not** `ServiceLogin`. Google blocks its OAuth
 * authorization endpoint in embedded WebViews (`disallowed_useragent`, enforced since 2021 and
 * tightened in 2023), so any `accounts.google.com/o/oauth2/...` or `ServiceLogin?service=...`
 * landing would be refused outright. `EmbeddedSetup` is the interactive sign-in surface Android's
 * own device provisioning uses; it is the one flow that still completes inside a WebView, and it is
 * what microG and Aurora Store depend on for exactly this reason.
 *
 * It also must not be a `play.google.com/apps/testing/<pkg>` page. That was the previous landing
 * and it collided with beta detection two ways: the page renders the very "become a tester" /
 * "testing program" copy [BetaHtmlParser] exists to interpret, and it put a live enroll button for
 * Google Play Services in front of a user who was only trying to sign in.
 * See `docs/adr/0013-login-lands-off-the-beta-surface.md`.
 */
internal const val LOGIN_START_URL = "https://accounts.google.com/EmbeddedSetup"

/**
 * Neutral Play page used to *prove* the harvested session actually authenticates against
 * play.google.com before login is declared complete. Deliberately not a beta page — it carries no
 * enroll button and none of the copy the parser keys on.
 */
internal const val PLAY_VERIFY_URL = "https://play.google.com/store/account"

/** Host that [PLAY_VERIFY_URL] must land on before a session is trusted. */
internal const val PLAY_HOST = "play.google.com"

/**
 * Hands the rendered document to [BetaHtmlParser] — but only once the WebView is actually showing a
 * finished document served by [PLAY_HOST]. Anything else yields the empty string, which the caller
 * treats as "no proof yet".
 *
 * Reading the DOM rather than re-requesting the URL matters: a second HTTP request would not carry
 * the WebView's in-flight session state, so it could disagree with what the user is looking at.
 *
 * Both guards are evaluated *in the page* rather than against Kotlin state, and that is
 * load-bearing. `currentUrl` is written from `onPageStarted`, which fires before the new document
 * commits, so a poll landing in that window would otherwise serialize the *previous* page —
 * typically the signed-in accounts.google.com step, which is genuinely not a sign-in page and would
 * therefore be accepted as proof the session works against Play. That false success is the very
 * thing this two-phase check exists to eliminate.
 */
internal const val PAGE_HTML_JS =
    "(document.readyState === 'complete' && location.hostname === '$PLAY_HOST')" +
        " ? document.documentElement.outerHTML : ''"

/**
 * Decodes the JSON string literal `evaluateJavascript` hands back, or null when the script returned
 * nothing usable.
 *
 * Needed because the raw callback value is a *quoted, escaped* literal. [BetaHtmlParser] already
 * decodes `\uXXXX` and the common HTML entities itself, so this handles the JSON-specific escapes
 * it does not — `\"`, `\\`, `\n`, `\t` — and strips the surrounding quotes. The goal is that the
 * parser classifies the same text the user is looking at, rather than a lightly mangled copy.
 */
internal fun decodeJsStringLiteral(raw: String?): String? {
    if (raw == null || raw == "null") return null
    if (raw.length < 2 || !raw.startsWith('"') || !raw.endsWith('"')) return null
    val body = raw.substring(1, raw.length - 1)
    val out = StringBuilder(body.length)
    var index = 0
    while (index < body.length) {
        val char = body[index]
        if (char != '\\' || index == body.length - 1) {
            out.append(char)
            index++
            continue
        }
        when (val escape = body[index + 1]) {
            'n' -> { out.append('\n'); index += 2 }
            'r' -> { out.append('\r'); index += 2 }
            't' -> { out.append('\t'); index += 2 }
            'b' -> { out.append('\b'); index += 2 }
            'f' -> { out.append('\u000C'); index += 2 }
            'u' -> {
                val code = if (index + 6 <= body.length) {
                    body.substring(index + 2, index + 6).toIntOrNull(16)
                } else {
                    null
                }
                if (code != null) {
                    out.append(code.toChar())
                    index += 6
                } else {
                    out.append(char)
                    index++
                }
            }
            // Covers `\"`, `\\`, `\/` and anything else: the escaped char stands for itself.
            else -> { out.append(escape); index += 2 }
        }
    }
    return out.toString()
}

/** Neutral page the WebView is parked on when a navigation is rejected. */
internal const val BLANK_PAGE_URL = "about:blank"

/**
 * Google-owned registrable domains the sign-in WebView is allowed to reach.
 *
 * Stored **without** a leading dot and matched as `host == domain || host.endsWith(".$domain")`.
 * The suffix form is what rejects `accounts.google.com.evil.tld`; the equality form is what makes
 * the apex itself (`google.com`, `youtube.com`) reachable — a bare `endsWith(".google.com")`
 * check blocks the apex, which sign-in and consent flows do hit.
 */
internal val LOGIN_ALLOWED_DOMAINS = setOf(
    "google.com",
    "google.co.uk",
    "google.co.in",
    "googleapis.com",
    "gstatic.com",
    "youtube.com",
)

/** Whether [host] is on [LOGIN_ALLOWED_DOMAINS]. Case- and trailing-dot-insensitive. */
internal fun isAllowedLoginHost(host: String?): Boolean {
    val normalized = host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return false
    return LOGIN_ALLOWED_DOMAINS.any { normalized == it || normalized.endsWith(".$it") }
}

/** Lowercased scheme of [url], or null when it has none. */
internal fun loginUrlScheme(url: String?): String? {
    val schemeEnd = url?.indexOf("://") ?: return null
    if (schemeEnd <= 0) return null
    return url.substring(0, schemeEnd).lowercase()
}

/**
 * Host of [url], parsed leniently on purpose: this runs against whatever string the WebView
 * reports, and a strict [java.net.URI] parse throws on URLs containing characters Google's auth
 * redirects do not always escape. Userinfo is stripped (`https://accounts.google.com@evil.tld`
 * has host `evil.tld`), as are port and IPv6 brackets.
 */
internal fun loginUrlHost(url: String?): String? {
    val schemeEnd = url?.indexOf("://") ?: return null
    if (schemeEnd <= 0) return null
    val authority = url.substring(schemeEnd + 3)
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    val hostPort = authority.substringAfterLast('@')
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringAfter('[').substringBefore(']')
    } else {
        hostPort.substringBefore(':')
    }
    return host.lowercase().trimEnd('.').takeIf { it.isNotEmpty() }
}

/**
 * Whether the WebView may display [url]. Requires https on an allowlisted Google domain;
 * [BLANK_PAGE_URL] is permitted because it is where a rejected navigation is parked.
 */
internal fun isAllowedLoginUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    if (url == BLANK_PAGE_URL) return true
    if (loginUrlScheme(url) != "https") return false
    return isAllowedLoginHost(loginUrlHost(url))
}

/**
 * Always-visible origin indicator above the login WebView.
 *
 * The WebView is chromeless and collects a Google password, so the user needs a fixed place to
 * read the origin they are typing into. It is intentionally not dismissible and sits outside the
 * error overlay so it stays on screen in every state.
 */
@Composable
private fun LoginOriginBar(url: String?) {
    val host = loginUrlHost(url)
    val secure = loginUrlScheme(url) == "https"
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (secure) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = stringResource(
                    if (secure) R.string.login_origin_secure else R.string.login_origin_insecure,
                ),
                tint = if (secure) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = host ?: stringResource(R.string.login_origin_unknown),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.login_origin_caption),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun clearSuccessfulLoginWebViewState(webView: WebView?) {
    CookieManager.getInstance().apply {
        removeAllCookies(null)
        flush()
    }
    webView?.clearCache(true)
    webView?.clearHistory()
    webView?.clearFormData()
}

private fun destroyLoginWebView(webView: WebView?) {
    webView ?: return
    webView.stopLoading()
    (webView.parent as? ViewGroup)?.removeView(webView)
    webView.destroy()
}

/**
 * The app's only sign-in surface. A Chrome Custom Tab was attempted first until it proved
 * structurally unable to deliver a session — it writes cookies to the browser's jar, which
 * [PlayCookieHelper] cannot read. See `docs/adr/0011-webview-as-sole-login-surface.md`.
 *
 * The residual risk of an in-app WebView is accepted because Google auth cookies are copied
 * immediately, then WebView cookies and local state are cleared before the view is destroyed.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
// JavaScript is required for the Google sign-in flow. File/content access is explicitly
// disabled below and navigation is restricted to Google domains, mitigating the XSS surface.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(onCookiesObtained: (String) -> Unit) {
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var blockedOrigin by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loginCompleted by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf<String?>(LOGIN_START_URL) }
    var verifyRequested by remember { mutableStateOf(false) }

    // The same parser BetaChecker uses. Login and checking must agree on what "authenticated"
    // means; when they disagreed, login accepted a session BetaChecker then rejected, and the user
    // was bounced straight back here — a sign-in loop.
    val parser = remember { BetaHtmlParser() }

    fun completeLogin(webView: WebView?, cookies: String) {
        loginCompleted = true
        onCookiesObtained(cookies)
        clearSuccessfulLoginWebViewState(webView)
    }

    /**
     * Two-phase completion: **cookies, then proof.**
     *
     * Auth-cookie *names* being present says almost nothing — Google sets SID-family cookies
     * during partial and expired sessions too. And a URL prefix says nothing either: Play serves a
     * sign-in interstitial at HTTP 200 on the very URL you asked for, which is precisely why
     * [BetaHtmlParser.isSignInPage] exists and why it cannot key on the URL.
     *
     * So once auth cookies appear, navigate once to a neutral Play page and require the rendered
     * document to *not* be a sign-in page before saving the session. That makes login's success
     * condition the same condition `BetaChecker` will apply a moment later.
     */
    fun attemptLoginCompletion(webView: WebView?, pageUrl: String?) {
        if (loginCompleted) return
        val cookies = PlayCookieHelper.collectPlayCookies() ?: return
        if (!PlayCookieHelper.hasAuthCookies(cookies)) return

        // Phase 1: signed in somewhere on Google, but not yet proven against Play.
        if (loginUrlHost(pageUrl) != PLAY_HOST) {
            // Latch only once the navigation is actually issued. Setting the flag against a null
            // WebView would spend the single retry without going anywhere, and every later pass
            // would then return early — leaving no automatic route to Play at all.
            if (!verifyRequested && webView != null) {
                verifyRequested = true
                webView.loadUrl(PLAY_VERIFY_URL)
            }
            return
        }

        // Phase 2: on Play with auth cookies. Ask the page itself, not the URL.
        webView ?: return
        webView.evaluateJavascript(PAGE_HTML_JS) { encoded ->
            val html = decodeJsStringLiteral(encoded)
            // Blank means the guards in PAGE_HTML_JS rejected the document — still loading, or not
            // the Play page yet — and an empty string trivially satisfies "not a sign-in page", so
            // it must never count as proof. Unreadable or still a sign-in page: leave the WebView
            // where it is so the user can finish (2FA, consent, account picker). The poll re-checks.
            if (!html.isNullOrBlank() && !parser.isSignInPage(html)) {
                completeLogin(webView, cookies)
            }
        }
    }

    // Poll after 2FA: notification approval may not reload the WebView automatically.
    LaunchedEffect(loginCompleted) {
        while (!loginCompleted) {
            delay(1500)
            attemptLoginCompletion(webViewRef, currentUrl)
        }
    }

    // Handle system back button — navigate WebView history first
    BackHandler(enabled = webViewRef?.canGoBack() == true) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            destroyLoginWebView(webViewRef)
            webViewRef = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Fixed, non-dismissible origin indicator. The WebView is chromeless and asks for a
        // Google password, so the origin has to be readable at all times — including after a
        // POST navigation or an open redirect that lands somewhere unexpected.
        LoginOriginBar(currentUrl)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            // Keep WebView always in composition to avoid destroying it on error
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        webViewRef = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = PlayHttpConstants.USER_AGENT

                        // Defense-in-depth: this WebView holds live Google auth cookies, so deny
                        // all file/content access. None of it is needed for the https:// login
                        // flow, and allowFileAccess defaults to true on API 26-29.
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false

                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                isLoading = newProgress < 100
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean {
                                val url = request.url
                                val allowed = url.scheme?.lowercase() == "https" &&
                                    isAllowedLoginHost(url.host)
                                return !allowed
                            }

                            /**
                             * Second, authoritative origin check.
                             *
                             * [shouldOverrideUrlLoading] is documented as not being invoked for
                             * POST-method navigations, so it cannot be the only gate. This runs
                             * for every main-frame load: an off-allowlist origin is stopped,
                             * parked on a blank page and surfaced as an error rather than
                             * silently rendering a credential prompt.
                             */
                            override fun onPageStarted(
                                view: WebView,
                                url: String,
                                favicon: Bitmap?,
                            ) {
                                currentUrl = url
                                if (url == BLANK_PAGE_URL) return
                                if (!isAllowedLoginUrl(url)) {
                                    view.stopLoading()
                                    blockedOrigin = true
                                    isLoading = false
                                    loadError = context.getString(R.string.login_blocked_origin)
                                    view.loadUrl(BLANK_PAGE_URL)
                                    return
                                }
                                isLoading = true
                            }

                            override fun doUpdateVisitedHistory(
                                view: WebView,
                                url: String,
                                isReload: Boolean,
                            ) {
                                currentUrl = url
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                currentUrl = url
                                // Never harvest cookies off a page we would not have allowed.
                                if (!isAllowedLoginUrl(url)) return
                                attemptLoginCompletion(view, url)
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: WebResourceError,
                            ) {
                                if (request.isForMainFrame && !blockedOrigin) {
                                    loadError = error.description?.toString()
                                        ?: context.getString(R.string.login_load_failed)
                                }
                            }
                        }

                        loadUrl(LOGIN_START_URL)
                    }
                },
                onRelease = { webView ->
                    if (webViewRef === webView) webViewRef = null
                    destroyLoginWebView(webView)
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Loading indicator overlay
            if (isLoading && loadError == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }

            // Error overlay (WebView stays alive underneath for retry)
            if (loadError != null) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(48.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(
                                if (blockedOrigin) {
                                    R.string.login_blocked_origin_title
                                } else {
                                    R.string.home_error_title
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = loadError ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        FilledTonalButton(onClick = {
                            // A blocked origin must not be reloaded — restart the whole flow.
                            val wasBlocked = blockedOrigin
                            loadError = null
                            blockedOrigin = false
                            isLoading = true
                            if (wasBlocked) {
                                verifyRequested = false
                                webViewRef?.loadUrl(LOGIN_START_URL)
                            } else {
                                webViewRef?.reload()
                            }
                        }) {
                            Text(
                                stringResource(
                                    if (blockedOrigin) {
                                        R.string.login_blocked_origin_action
                                    } else {
                                        R.string.action_retry
                                    },
                                ),
                            )
                        }
                    }
                }
            }

            // Manual continue — needed when 2FA completes but WebView stays on accounts.google.com
            if (!loginCompleted && loadError == null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (currentUrl?.contains("accounts.google.com") == true) {
                        Text(
                            text = stringResource(R.string.login_2fa_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            val webView = webViewRef
                            if (webView != null) {
                                attemptLoginCompletion(webView, currentUrl)
                                if (!loginCompleted) {
                                    // Force the Play-side verification rather than assuming.
                                    verifyRequested = true
                                    webView.loadUrl(PLAY_VERIFY_URL)
                                }
                            }
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.login_continue_after_auth))
                    }
                }
            }
        }
    }
}
