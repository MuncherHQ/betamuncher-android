package com.betamuncher.app.ui.screen.login

import androidx.lifecycle.ViewModel
import com.betamuncher.app.data.remote.CookieStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

data class LoginState(
    val showWebView: Boolean = false,
    val loginComplete: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val cookieStore: CookieStore,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state.asStateFlow()

    fun startLogin() {
        _state.value = _state.value.copy(showWebView = true)
    }

    fun onCookiesObtained(cookies: String) {
        cookieStore.saveCookies(cookies)
        _state.value = _state.value.copy(loginComplete = true)
    }
}
