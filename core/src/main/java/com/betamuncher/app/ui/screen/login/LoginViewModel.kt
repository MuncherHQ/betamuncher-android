package com.betamuncher.app.ui.screen.login

import android.content.Context
import androidx.browser.customtabs.CustomTabsClient
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.remote.PlayCookieHelper
import com.betamuncher.app.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LoginMode {
    EXPLANATION,
    CUSTOM_TAB,
    WEB_VIEW,
}

data class LoginState(
    val loginMode: LoginMode = LoginMode.EXPLANATION,
    val awaitingCustomTabReturn: Boolean = false,
    val loginComplete: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state.asStateFlow()

    fun startLogin(context: Context) {
        val customTabsAvailable = CustomTabsClient.getPackageName(context, null) != null
        _state.value = if (customTabsAvailable) {
            LoginState(loginMode = LoginMode.CUSTOM_TAB, awaitingCustomTabReturn = true)
        } else {
            LoginState(loginMode = LoginMode.WEB_VIEW)
        }
    }

    fun useWebViewFallback() {
        _state.value = _state.value.copy(
            loginMode = LoginMode.WEB_VIEW,
            awaitingCustomTabReturn = false,
        )
    }

    fun checkCustomTabLogin() {
        if (!_state.value.awaitingCustomTabReturn || _state.value.loginComplete) return
        val cookies = PlayCookieHelper.collectPlayCookies() ?: return
        if (PlayCookieHelper.hasAuthCookies(cookies)) {
            onCookiesObtained(cookies)
        }
    }

    fun onCookiesObtained(cookies: String) {
        viewModelScope.launch {
            sessionRepository.saveSession(cookies)
            _state.value = _state.value.copy(
                loginComplete = true,
                awaitingCustomTabReturn = false,
            )
        }
    }
}
