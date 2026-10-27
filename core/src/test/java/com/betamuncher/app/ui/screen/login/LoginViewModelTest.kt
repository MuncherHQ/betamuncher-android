package com.betamuncher.app.ui.screen.login

import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.util.DemoMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Login may only complete once the session is confirmed on disk.
 *
 * When the encrypted store could not persist it, login used to complete anyway: Home then found no
 * session and sent the user back to sign in, forever, with nothing on screen to say why. These
 * tests pin the replacement — an explained failure state, a retry that rewrites the session the
 * WebView already handed over, and a start-over that genuinely discards it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LoginViewModelTest {

    private val session = mockk<SessionRepository>()
    private var viewModel: LoginViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        viewModel?.viewModelScope?.cancel()
        Dispatchers.resetMain()
        DemoMode.reset()
    }

    @Test
    fun `a confirmed save completes login`() = runTest {
        coEvery { session.saveSession(SESSION) } returns true
        val vm = signingIn()

        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()

        assertTrue(vm.state.value.loginComplete)
        assertFalse(vm.state.value.savingSession)
    }

    @Test
    fun `a failed save does not complete login and explains why`() = runTest {
        coEvery { session.saveSession(SESSION) } returns false
        val vm = signingIn()

        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()

        assertFalse("a session that is not on disk must not count as signed in", vm.state.value.loginComplete)
        assertEquals(LoginMode.SAVE_FAILED, vm.state.value.loginMode)
        assertFalse(vm.state.value.savingSession)
    }

    @Test
    fun `retry rewrites the handed-over session without a second sign-in`() = runTest {
        // The WebView clears its own cookie jar as soon as it hands the session over, so the retry
        // has to come from the copy the view model kept, not from another trip through Google.
        coEvery { session.saveSession(SESSION) } returnsMany listOf(false, true)
        val vm = signingIn()
        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()

        vm.retrySaveSession()
        advanceUntilIdle()

        assertTrue(vm.state.value.loginComplete)
        coVerify(exactly = 2) { session.saveSession(SESSION) }
    }

    @Test
    fun `a retry that fails again stays on the explained failure`() = runTest {
        coEvery { session.saveSession(SESSION) } returns false
        val vm = signingIn()
        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()

        vm.retrySaveSession()
        advanceUntilIdle()

        assertFalse(vm.state.value.loginComplete)
        assertEquals(LoginMode.SAVE_FAILED, vm.state.value.loginMode)
        assertFalse(vm.state.value.savingSession)
    }

    @Test
    fun `a session handed over twice is written once`() = runTest {
        // Two page-proof polls can both resolve before the first write finishes.
        coEvery { session.saveSession(SESSION) } returns true
        val vm = signingIn()

        vm.onCookiesObtained(SESSION)
        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()

        coVerify(exactly = 1) { session.saveSession(any()) }
        assertTrue(vm.state.value.loginComplete)
    }

    @Test
    fun `starting over discards the unsaved session`() = runTest {
        coEvery { session.saveSession(SESSION) } returns false
        val vm = signingIn()
        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()

        vm.startLogin()
        // Nothing is held any more, so a stray retry restarts sign-in rather than writing a session
        // the user chose to abandon.
        vm.retrySaveSession()
        advanceUntilIdle()

        assertEquals(LoginMode.WEB_VIEW, vm.state.value.loginMode)
        assertFalse(vm.state.value.loginComplete)
        coVerify(exactly = 1) { session.saveSession(any()) }
    }

    @Test
    fun `starting over while a retry is in flight ignores its late result`() = runTest {
        val retryOutcome = CompletableDeferred<Boolean>()
        coEvery { session.saveSession(SESSION) } returns false
        val vm = signingIn()
        vm.onCookiesObtained(SESSION)
        advanceUntilIdle()
        coEvery { session.saveSession(SESSION) } coAnswers { retryOutcome.await() }
        vm.retrySaveSession()
        advanceUntilIdle()
        assertTrue(vm.state.value.savingSession)

        vm.startLogin()
        retryOutcome.complete(false)
        advanceUntilIdle()

        // The abandoned write must not drag the user out of the fresh sign-in onto the error.
        assertEquals(LoginMode.WEB_VIEW, vm.state.value.loginMode)
        assertFalse(vm.state.value.savingSession)
    }

    private fun signingIn(): LoginViewModel = LoginViewModel(session).also {
        viewModel = it
        it.startLogin()
    }

    private companion object {
        const val SESSION = "SID=abc; __Secure-3PSID=def"
    }
}
