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

private const val PLAY_TESTING_URL = "https://play.google.com/apps/testing/com.google.android.gms"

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
    val playTestingUrl = PLAY_TESTING_URL
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var blockedOrigin by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loginCompleted by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf<String?>(playTestingUrl) }
    var redirectedToPlay by remember { mutableStateOf(false) }

    fun completeLogin(webView: WebView?, cookies: String) {
        loginCompleted = true
        onCookiesObtained(cookies)
        clearSuccessfulLoginWebViewState(webView)
    }

    fun attemptLoginCompletion(webView: WebView?, pageUrl: String?) {
        if (loginCompleted) return
        val cookies = PlayCookieHelper.collectPlayCookies() ?: return
        if (!PlayCookieHelper.hasAuthCookies(cookies)) return

        when {
            pageUrl?.startsWith("https://play.google.com/apps/testing") == true -> {
                completeLogin(webView, cookies)
            }
            pageUrl?.startsWith("https://play.google.com") == true -> {
                completeLogin(webView, cookies)
            }
            pageUrl?.contains("accounts.google.com") == true && !redirectedToPlay -> {
                // Signed in (incl. after 2FA) but still on account/challenge page — open Play once.
                redirectedToPlay = true
                webView?.loadUrl(playTestingUrl)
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

                        loadUrl(playTestingUrl)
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
                            // A blocked origin must not be reloaded — restart from Play instead.
                            val wasBlocked = blockedOrigin
                            loadError = null
                            blockedOrigin = false
                            isLoading = true
                            if (wasBlocked) {
                                redirectedToPlay = true
                                webViewRef?.loadUrl(playTestingUrl)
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
                                    redirectedToPlay = true
                                    webView.loadUrl(playTestingUrl)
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
