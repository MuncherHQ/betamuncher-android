package com.betamuncher.app.ui.screen.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.remote.PlayCookieHelper
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.util.DemoMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LoginMode {
    EXPLANATION,
    WEB_VIEW,
}

data class LoginState(
    val loginMode: LoginMode = LoginMode.EXPLANATION,
    val loginComplete: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state.asStateFlow()

    /**
     * Begins sign-in in the in-app WebView.
     *
     * A Chrome Custom Tab was tried first here until it was found to be structurally incapable of
     * completing the flow: a Custom Tab runs in the browser's process and writes to *its* cookie
     * jar, while [PlayCookieHelper] can only read `android.webkit.CookieManager` — the app's own
     * WebView jar. No Android API bridges the two. The Custom Tab therefore never yielded a
     * session, and users signed in twice: once in Chrome for nothing, then again in the WebView.
     * See `docs/adr/0011-webview-as-sole-login-surface.md`.
     */
    fun startLogin() {
        _state.value = LoginState(loginMode = LoginMode.WEB_VIEW)
    }

    fun onCookiesObtained(cookies: String) {
        viewModelScope.launch {
            // A real session supersedes any developer demo session.
            if (DemoMode.IS_SUPPORTED) DemoMode.reset()
            sessionRepository.saveSession(cookies)
            _state.value = _state.value.copy(loginComplete = true)
        }
    }

    /**
     * Enter developer demo mode — **debug builds only**; a no-op in release, where
     * [DemoMode.IS_SUPPORTED] is a compile-time const false.
     *
     * Deliberately does NOT call [SessionRepository.saveSession]: writing a sentinel string into
     * the encrypted credential store would make `isLoggedIn()` report a session the user never
     * established. Demo mode is an in-memory flag only, so it dies with the process.
     */
    fun enableDemoMode() {
        if (!DemoMode.IS_SUPPORTED) return
        DemoMode.activate()
        _state.value = _state.value.copy(loginComplete = true)
    }
}
