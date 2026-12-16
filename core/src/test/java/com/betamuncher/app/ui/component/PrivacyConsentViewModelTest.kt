package com.betamuncher.app.ui.component

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.remote.TestPreferencesDataStore
import com.betamuncher.app.util.AnalyticsManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The first-run privacy gate: what it reads from the settings store, and what accepting writes.
 *
 * The state that matters most is the one before the store has been read. Treating it as "consent
 * required" flashed the dialog at every cold start for users who had already answered, so it has
 * to stay distinct from both real answers.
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
    fun `the gate holds until the stored answer has been read`() = runTest {
        val unread = MutableSharedFlow<Preferences>()
        val viewModel = viewModel(store = SlowStore(unread))
        observe(viewModel)

        assertEquals(PrivacyConsentState.LOADING, viewModel.state.value)

        unread.emit(preferencesOf(PreferencesKeys.PRIVACY_CONSENT_COMPLETED to true))

        assertEquals(PrivacyConsentState.COMPLETED, viewModel.state.value)
    }

    @Test
    fun `a stored answer opens the gate`() = runTest {
        settings.data.value = preferencesOf(PreferencesKeys.PRIVACY_CONSENT_COMPLETED to true)
        val viewModel = viewModel()

        observe(viewModel)

        assertEquals(PrivacyConsentState.COMPLETED, viewModel.state.value)
        assertEquals("an old answer must not skip the sign-in page", false, viewModel.setupJustFinished)
    }

    @Test
    fun `no stored answer asks for one`() = runTest {
        val viewModel = viewModel()

        observe(viewModel)

        assertEquals(PrivacyConsentState.REQUIRED, viewModel.state.value)
    }

    @Test
    fun `accepting stores every choice and opens the gate`() = runTest {
        every { analyticsManager.canReportCrashes } returns true
        every { analyticsManager.canCaptureAnalytics } returns true
        val viewModel = viewModel()
        observe(viewModel)

        viewModel.accept(SetupChoices(notifications = false, crashReporting = true, crowdsource = true))

        val prefs = settings.data.value
        assertEquals(true, prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED])
        assertEquals(true, prefs[PreferencesKeys.CRASH_REPORTING_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.ANALYTICS_ENABLED])
        assertEquals(true, prefs[PreferencesKeys.CROWDSOURCE_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.NOTIFICATIONS_ENABLED])
        verify(exactly = 1) { analyticsManager.setConsent(crashReporting = true, analytics = false) }
        assertEquals(PrivacyConsentState.COMPLETED, viewModel.state.value)
        assertEquals(true, viewModel.setupJustFinished)
    }

    @Test
    fun `untouched choices share nothing and keep notifications on`() = runTest {
        every { analyticsManager.canReportCrashes } returns true
        every { analyticsManager.canCaptureAnalytics } returns true

        viewModel().accept(SetupChoices())

        val prefs = settings.data.value
        assertEquals(true, prefs[PreferencesKeys.NOTIFICATIONS_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.CROWDSOURCE_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.CRASH_REPORTING_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.ANALYTICS_ENABLED])
    }

    @Test
    fun `an opt-in the build cannot honour is stored as declined`() = runTest {
        // F-Droid, or a Play build without keys: setup never showed these switches.
        every { analyticsManager.canReportCrashes } returns false
        every { analyticsManager.canCaptureAnalytics } returns false
        val viewModel = viewModel()
        observe(viewModel)

        viewModel.accept(SetupChoices(crashReporting = true, analytics = true, crowdsource = true))

        val prefs = settings.data.value
        assertEquals(false, prefs[PreferencesKeys.CRASH_REPORTING_ENABLED])
        assertEquals(false, prefs[PreferencesKeys.ANALYTICS_ENABLED])
        assertEquals(true, prefs[PreferencesKeys.CROWDSOURCE_ENABLED])
        verify(exactly = 1) { analyticsManager.setConsent(crashReporting = false, analytics = false) }
    }

    /** The state is shared WhileSubscribed, so it only tracks the store while someone collects it. */
    private fun TestScope.observe(viewModel: PrivacyConsentViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.state.collect {}
        }
    }

    private fun viewModel(store: DataStore<Preferences> = settings) = PrivacyConsentViewModel(
        settingsDataStore = store,
        analyticsManager = analyticsManager,
    )

    /** A store whose first read has not completed until the test emits it. */
    private class SlowStore(override val data: MutableSharedFlow<Preferences>) : DataStore<Preferences> {
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            error("the gate must not write while it is still loading")
    }
}
