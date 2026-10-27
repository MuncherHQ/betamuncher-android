package com.betamuncher.app.ui.screen.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.remote.PlayCookieHelper
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.util.DemoMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LoginMode {
    EXPLANATION,
    WEB_VIEW,
    SAVE_FAILED,
}

data class LoginState(
    val loginMode: LoginMode = LoginMode.EXPLANATION,
    val loginComplete: Boolean = false,
    val savingSession: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(private val sessionRepository: SessionRepository) : ViewModel() {

    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state.asStateFlow()

    /**
     * The session the WebView handed over, held until it is confirmed on disk.
     *
     * The WebView wipes its own cookie jar the moment it hands the session over, so this is the
     * only copy a retry can write. Memory only: putting it in `SavedStateHandle` would persist a
     * live Google session to disk unencrypted, which is exactly what the encrypted store exists to
     * prevent. Process death therefore drops it, and the user simply signs in again.
     */
    private var unsavedSession: String? = null

    private var saveJob: Job? = null

    /**
     * Begins sign-in in the in-app WebView.
     *
     * A Chrome Custom Tab was tried first here until it was found to be structurally incapable of
     * completing the flow: a Custom Tab runs in the browser's process and writes to *its* cookie
     * jar, while [PlayCookieHelper] can only read `android.webkit.CookieManager` — the app's own
     * WebView jar. No Android API bridges the two. The Custom Tab therefore never yielded a
     * session, and users signed in twice: once in Chrome for nothing, then again in the WebView.
     * See `docs/adr/0011-webview-as-sole-login-surface.md`.
     *
     * Also the "start over" path after a failed save: any session still waiting to be written is
     * discarded, and a write still in flight is cancelled so its result cannot pull the user out of
     * the fresh sign-in.
     */
    fun startLogin() {
        saveJob?.cancel()
        saveJob = null
        unsavedSession = null
        _state.value = LoginState(loginMode = LoginMode.WEB_VIEW)
    }

    fun onCookiesObtained(cookies: String) {
        val current = _state.value
        // Two page-proof polls can resolve back to back and hand over the same session twice. One
        // write is enough, and a second must not be able to overturn the first one's outcome.
        if (current.savingSession || current.loginComplete) return
        // A real session supersedes any developer demo session.
        if (DemoMode.IS_SUPPORTED) DemoMode.reset()
        unsavedSession = cookies
        saveSession(cookies)
    }

    /**
     * Writes the held session again after [LoginMode.SAVE_FAILED], without a second sign-in.
     * With nothing held (the user already chose to start over) it restarts sign-in instead.
     */
    fun retrySaveSession() {
        val cookies = unsavedSession ?: return startLogin()
        if (_state.value.savingSession) return
        saveSession(cookies)
    }

    /**
     * Login is complete only once the session is confirmed on disk.
     *
     * Completing on a failed write used to produce a silent loop: Home found no session, sent the
     * user back here, and the next sign-in failed the same way with nothing on screen to say why.
     * A failed write now lands on [LoginMode.SAVE_FAILED], which explains it and offers a retry.
     */
    private fun saveSession(cookies: String) {
        _state.update { it.copy(savingSession = true) }
        saveJob = viewModelScope.launch {
            val saved = sessionRepository.saveSession(cookies)
            if (saved) {
                unsavedSession = null
                _state.update { it.copy(loginComplete = true, savingSession = false) }
            } else {
                _state.update { it.copy(loginMode = LoginMode.SAVE_FAILED, savingSession = false) }
            }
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
