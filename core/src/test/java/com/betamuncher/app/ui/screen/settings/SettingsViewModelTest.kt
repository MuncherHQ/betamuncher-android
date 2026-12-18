package com.betamuncher.app.ui.screen.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.data.repository.UserPreferencesRepository
import com.betamuncher.app.donation.DonationLink
import com.betamuncher.app.donation.DonationManager
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.DeviceDataDeletionScheduler
import com.betamuncher.app.worker.DeviceDataDeletionStatus
import com.betamuncher.app.worker.SyncScheduler
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Turning crowdsourcing off has two independent obligations: sharing stops **immediately and
 * unconditionally**, and the user is offered — but never forced into — deletion of what was
 * already shared. These tests pin both, plus the "don't ask when there is nothing to delete" rule.
 *
 * The DataStore is built per-test against a temp file rather than using the process-wide
 * `Context.settingsDataStore` delegate. That delegate caches a single instance for the lifetime of
 * the process, so it outlives the Robolectric Context it was created from, and from the second
 * test onwards every read hangs on a store pointing at a torn-down directory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()

    /** Plain (non-test) scope: DataStore's internal coroutines must not be awaited by `runTest`. */
    private val dataStoreScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

    private lateinit var dataStore: DataStore<Preferences>

    private val syncScheduler = mockk<SyncScheduler>(relaxed = true)
    private val analyticsManager = mockk<AnalyticsManager>(relaxed = true)
    private val sessionRepository = mockk<SessionRepository>(relaxed = true)
    private val deletionScheduler = mockk<DeviceDataDeletionScheduler>(relaxed = true).also {
        every { it.observeStatus() } returns flowOf(DeviceDataDeletionStatus.NONE)
    }
    private val donationManager = mockk<DonationManager>(relaxed = true).also {
        every { it.tiers } returns flowOf(emptyList())
        every { it.messages } returns emptyFlow()
        every { it.externalLinks } returns emptyList()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val file = tempFolder.newFile("settings.preferences_pb")
        // PreferenceDataStoreFactory insists on creating the file itself.
        file.delete()
        dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) { file }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        dataStoreScope.cancel()
    }

    @Test
    fun `in-app enrollment is on until the user turns it off and auto-enroll is not`() = runTest {
        val preferences = UserPreferencesRepository(dataStore)
        assertTrue(preferences.inAppEnrollmentEnabled.first())
        assertFalse(viewModel().state.first().autoEnrollEnabled)

        dataStore.edit { it[PreferencesKeys.IN_APP_ENROLLMENT] = false }

        assertFalse(preferences.inAppEnrollmentEnabled.first())
    }

    @Test
    fun `turning crowdsourcing off disables it and offers deletion`() = runTest {
        givenPreviouslyCrowdsourcing()
        val viewModel = viewModel()

        viewModel.setCrowdsourceEnabled(false)

        assertFalse(crowdsourceEnabled())
        assertTrue(viewModel.showDeleteSharedDataPrompt.value)
    }

    @Test
    fun `no prompt when crowdsourcing was never enabled`() = runTest {
        dataStore.edit {
            it[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = true
            it[PreferencesKeys.CROWDSOURCE_ENABLED] = false
        }
        val viewModel = viewModel()

        viewModel.setCrowdsourceEnabled(false)

        assertFalse(crowdsourceEnabled())
        assertFalse(viewModel.showDeleteSharedDataPrompt.value)
    }

    @Test
    fun `no prompt when consent was never completed`() = runTest {
        // Nothing can have been uploaded before the consent flow finishes, so there is nothing
        // to offer to delete even if the flag somehow reads as on.
        dataStore.edit {
            it[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = false
            it[PreferencesKeys.CROWDSOURCE_ENABLED] = true
        }
        val viewModel = viewModel()

        viewModel.setCrowdsourceEnabled(false)

        assertFalse(crowdsourceEnabled())
        assertFalse(viewModel.showDeleteSharedDataPrompt.value)
    }

    @Test
    fun `turning crowdsourcing on never prompts`() = runTest {
        givenPreviouslyCrowdsourcing()
        val viewModel = viewModel()

        viewModel.setCrowdsourceEnabled(true)

        assertTrue(crowdsourceEnabled())
        assertFalse(viewModel.showDeleteSharedDataPrompt.value)
    }

    @Test
    fun `confirming enqueues the deletion work and closes the prompt`() = runTest {
        givenPreviouslyCrowdsourcing()
        val viewModel = viewModel()
        viewModel.setCrowdsourceEnabled(false)

        viewModel.confirmDeleteSharedData()

        verify(exactly = 1) { deletionScheduler.requestDeletion() }
        assertFalse(viewModel.showDeleteSharedDataPrompt.value)
        assertFalse(crowdsourceEnabled())
    }

    @Test
    fun `dismissing keeps the shared data and leaves crowdsourcing off`() = runTest {
        givenPreviouslyCrowdsourcing()
        val viewModel = viewModel()
        viewModel.setCrowdsourceEnabled(false)

        viewModel.dismissDeleteSharedDataPrompt()

        verify(exactly = 0) { deletionScheduler.requestDeletion() }
        assertFalse(viewModel.showDeleteSharedDataPrompt.value)
        // The toggle stands regardless of the dialog outcome.
        assertFalse(crowdsourceEnabled())
    }

    @Test
    fun `deletion progress under the crowdsource toggle follows the scheduler`() = runTest {
        // A started deletion blocks uploads until it lands, so Settings has to show one that is
        // still running, and one that stopped, rather than letting sharing silently stay off.
        val status = MutableStateFlow(DeviceDataDeletionStatus.NONE)
        every { deletionScheduler.observeStatus() } returns status
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.deviceDataDeletionStatus.collect {}
        }

        assertEquals(DeviceDataDeletionStatus.NONE, viewModel.deviceDataDeletionStatus.value)

        status.value = DeviceDataDeletionStatus.PENDING
        assertEquals(DeviceDataDeletionStatus.PENDING, viewModel.deviceDataDeletionStatus.value)

        status.value = DeviceDataDeletionStatus.FAILED
        assertEquals(DeviceDataDeletionStatus.FAILED, viewModel.deviceDataDeletionStatus.value)
    }

    @Test
    fun `retrying a stalled deletion requests it again`() = runTest {
        val viewModel = viewModel()

        viewModel.retryDeviceDataDeletion()

        verify(exactly = 1) { deletionScheduler.requestDeletion() }
    }

    @Test
    fun `external funding links are passed through from the binding untouched`() = runTest {
        // The channel decides this, not the ViewModel: the fdroid binding supplies links and the
        // play binding supplies none (ADR-0014). The ViewModel must not filter or reorder them.
        val links = listOf(
            DonationLink(DonationLink.Kind.GITHUB_SPONSORS, "https://github.com/sponsors/acme"),
            DonationLink(DonationLink.Kind.KO_FI, "https://ko-fi.com/acme"),
        )
        every { donationManager.externalLinks } returns links

        assertEquals(links, viewModel().externalLinks)
    }

    @Test
    fun `logout stops background checks before clearing the session`() = runTest {
        var completed = false

        dataStore.edit { it[PreferencesKeys.AUTO_ENROLL_ENABLED] = true }
        viewModel().logout { completed = true }
        assertEquals(false, dataStore.data.first()[PreferencesKeys.AUTO_ENROLL_ENABLED])

        coVerifyOrder {
            syncScheduler.cancelPeriodicSync()
            sessionRepository.logout()
        }
        assertTrue(completed)
    }

    private suspend fun givenPreviouslyCrowdsourcing() {
        dataStore.edit {
            it[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = true
            it[PreferencesKeys.CROWDSOURCE_ENABLED] = true
        }
    }

    private suspend fun crowdsourceEnabled(): Boolean = dataStore.data.first()[PreferencesKeys.CROWDSOURCE_ENABLED] ?: false

    private fun viewModel() = SettingsViewModel(
        settingsDataStore = dataStore,
        syncScheduler = syncScheduler,
        analyticsManager = analyticsManager,
        donationManager = donationManager,
        sessionRepository = sessionRepository,
        deviceDataDeletionScheduler = deletionScheduler,
    )
}
