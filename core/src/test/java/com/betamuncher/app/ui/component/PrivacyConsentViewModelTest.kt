package com.betamuncher.app.ui.component

import androidx.datastore.preferences.core.preferencesOf
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.remote.TestPreferencesDataStore
import com.betamuncher.app.util.AnalyticsManager
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
 * The first-run privacy gate: what it reads from the settings store, and what accepting writes.
 *
 * Uses the in-memory [TestPreferencesDataStore] rather than the `Context.settingsDataStore`
 * delegate, which caches one store per process and goes stale across Robolectric tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivacyConsentViewModelTest {

    private val settings = TestPreferencesDataStore()
    private val analyticsManager = mockk<AnalyticsManager>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a stored answer opens the gate`() = runTest {
        settings.data.value = preferencesOf(PreferencesKeys.PRIVACY_CONSENT_COMPLETED to true)
        val viewModel = viewModel()

        observe(viewModel)

        assertTrue(viewModel.consentCompleted.value)
    }

    @Test
    fun `no stored answer keeps the gate closed`() = runTest {
        val viewModel = viewModel()

        observe(viewModel)

        assertFalse(viewModel.consentCompleted.value)
    }

    @Test
    fun `accepting stores every choice and opens the gate`() = runTest {
        val viewModel = viewModel()
        observe(viewModel)

        viewModel.accept(crashReporting = true, analytics = false, crowdsource = true)

        val prefs = settings.data.value
        assertEquals(true, prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED])
        assertEquals(true, prefs[PreferencesKeys.CRASH_REPORTING_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.ANALYTICS_ENABLED])
        assertEquals(true, prefs[PreferencesKeys.CROWDSOURCE_ENABLED])
        verify(exactly = 1) { analyticsManager.setConsent(crashReporting = true, analytics = false) }
        assertTrue(viewModel.consentCompleted.value)
    }

    /** The state is shared WhileSubscribed, so it only tracks the store while someone collects it. */
    private fun TestScope.observe(viewModel: PrivacyConsentViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.consentCompleted.collect {}
        }
    }

    private fun viewModel() = PrivacyConsentViewModel(
        settingsDataStore = settings,
        analyticsManager = analyticsManager,
    )
}
