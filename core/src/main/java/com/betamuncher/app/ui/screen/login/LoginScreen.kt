package com.betamuncher.app.ui.screen.login

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import kotlinx.coroutines.delay

/** Taps on the lock icon needed to enter developer demo mode (debug builds only). */
private const val DEMO_MODE_TAP_COUNT = 5

@Composable
fun LoginScreen(onLoginSuccess: () -> Unit, viewModel: LoginViewModel = hiltViewModel()) {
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

        LoginMode.SAVE_FAILED -> {
            LoginSaveFailed(
                saving = state.savingSession,
                onRetry = { viewModel.retrySaveSession() },
                onStartOver = { viewModel.startLogin() },
            )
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
            // The activity draws edge to edge. Without this inset the host sits under the status
            // bar's clock, which defeats the point of showing it.
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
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

/** The manual "I have finished signing in" action, with its 2-step hint, below the page. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginContinueBar(showHint: Boolean, onContinue: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            // safeDrawing includes the keyboard, so the page above shrinks instead of hiding the
            // focused password field behind it.
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showHint) {
                Text(
                    text = stringResource(R.string.login_2fa_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            FilledTonalButton(
                onClick = onContinue,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.login_continue_after_auth))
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
                .weight(1f)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            // Keep WebView always in composition to avoid destroying it on error
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        webViewRef = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // The one place the User-Agent is derived: this WebView has already loaded
                        // the provider, so asking it is cheap. The result is persisted, and the
                        // background checks reuse it so they present what the session was made under.
                        PlayHttpConstants.deriveFromLoginWebView(context)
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
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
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
                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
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

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                currentUrl = url
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                currentUrl = url
                                // Never harvest cookies off a page we would not have allowed.
                                if (!isAllowedLoginUrl(url)) return
                                attemptLoginCompletion(view, url)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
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
        }

        // Manual continue, needed when 2FA completes but the page stays on accounts.google.com.
        // Below the page rather than over it: as an overlay it covered Google's own buttons on
        // short screens, and its hint was unreadable on Google's dark pages.
        if (!loginCompleted && loadError == null) {
            LoginContinueBar(
                showHint = loginUrlHost(currentUrl)?.startsWith("accounts.google.") == true,
                onContinue = {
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
            )
        }
    }
}
