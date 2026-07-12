package com.betamuncher.app.ui.screen.login

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import androidx.browser.customtabs.CustomTabsIntent
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.remote.PlayCookieHelper
import com.betamuncher.app.data.remote.PlayHttpConstants
import com.betamuncher.core.R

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
            val context = LocalContext.current
            LoginExplanation(onStart = { viewModel.startLogin(context) })
        }
        LoginMode.CUSTOM_TAB -> {
            LoginCustomTabFlow(
                awaitingReturn = state.awaitingCustomTabReturn,
                onResumeCheck = { viewModel.checkCustomTabLogin() },
                onUseWebViewFallback = { viewModel.useWebViewFallback() },
            )
        }
        LoginMode.WEB_VIEW -> {
            LoginWebView(onCookiesObtained = { viewModel.onCookiesObtained(it) })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginExplanation(onStart: () -> Unit) {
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
            Surface(
                shape = MaterialTheme.shapes.extraLargeIncreased,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(96.dp),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginCustomTabFlow(
    awaitingReturn: Boolean,
    onResumeCheck: () -> Unit,
    onUseWebViewFallback: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var customTabLaunched by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!customTabLaunched) {
            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(PLAY_TESTING_URL))
            customTabLaunched = true
        }
    }

    DisposableEffect(lifecycleOwner, awaitingReturn) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingReturn) {
                onResumeCheck()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.login_custom_tab_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.login_custom_tab_message),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = {
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(PLAY_TESTING_URL))
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.login_custom_tab_reopen))
            }
            Spacer(modifier = Modifier.height(12.dp))
            FilledTonalButton(
                onClick = onUseWebViewFallback,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.login_custom_tab_fallback))
            }
        }
    }
}

/**
 * WebView login is a fallback for cases where Custom Tabs cannot complete the flow.
 * The residual risk is accepted because Google auth cookies are copied immediately,
 * then WebView cookies and local state are cleared before the fallback view is destroyed.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
// JavaScript is required for the Google sign-in flow. File/content access is explicitly
// disabled below and navigation is restricted to Google domains, mitigating the XSS surface.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(onCookiesObtained: (String) -> Unit) {
    val playTestingUrl = PLAY_TESTING_URL
    // Allow all Google-owned domains needed for sign-in (accounts, consent, challenges, gstatic, etc.)
    val allowedSuffixes = remember {
        setOf(".google.com", ".google.co.uk", ".google.co.in", ".googleapis.com", ".gstatic.com", ".youtube.com")
    }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loginCompleted by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf<String?>(null) }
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

    Box(modifier = Modifier.fillMaxSize()) {
        // Keep WebView always in composition to avoid destroying it on error
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    webViewRef = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = PlayHttpConstants.USER_AGENT

                    // Defense-in-depth: this WebView holds live Google auth cookies, so deny
                    // all file/content access. None of it is needed for the https:// login flow,
                    // and allowFileAccess defaults to true on API 26-29.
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
                            val host = request.url.host?.lowercase() ?: return true
                            return !allowedSuffixes.any { host.endsWith(it) }
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            currentUrl = url
                            attemptLoginCompletion(view, url)
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame) {
                                loadError = error.description?.toString() ?: "Failed to load page"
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
                        text = stringResource(R.string.home_error_title),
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
                        loadError = null
                        isLoading = true
                        webViewRef?.reload()
                    }) {
                        Text(stringResource(R.string.action_retry))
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
