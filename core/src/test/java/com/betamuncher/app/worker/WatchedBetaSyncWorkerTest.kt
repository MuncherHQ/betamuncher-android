package com.betamuncher.app.worker

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.AutoEnrollService
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.NotificationHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** `BetaSyncWorker`'s hourly run for full betas on the Watchlist. The periodic run is in [BetaSyncWorkerTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WatchedBetaSyncWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Plain (non-test) scope: DataStore's coroutines must not be awaited by `runTest`. */
    private val dataStoreScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private lateinit var settingsDataStore: DataStore<Preferences>
    private lateinit var db: AppDatabase
    private lateinit var betaDao: BetaDao
    private lateinit var wishlistDao: WishlistDao

    private val scheduler = mockk<SyncScheduler>(relaxed = true)
    private val betaRepository = mockk<BetaRepository>()
    private val notificationHelper = mockk<NotificationHelper>(relaxed = true)
    private val backendSyncService = mockk<BackendSyncService>(relaxed = true)
    private val autoEnrollService = mockk<AutoEnrollService>()
    private val analyticsManager = mockk<AnalyticsManager>(relaxed = true)

    @Before
    fun setUp() {
        val prefsFile = tempFolder.newFile("settings.preferences_pb").also { it.delete() }
        settingsDataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) { prefsFile }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        betaDao = db.betaDao()
        wishlistDao = db.wishlistDao()
        coEvery { autoEnrollService.enroll(any(), any()) } returns Result.success(Unit)
        every { notificationHelper.showSlotOpenedNotification(any()) } returns true
        every { notificationHelper.showSignInReminder() } returns true
    }

    @After
    fun tearDown() {
        db.close()
        dataStoreScope.cancel()
    }

    @Test
    fun `an hourly run checks watched betas only and still announces the opening`() = runTest {
        settings(consentCompleted = true, crowdsourceEnabled = true, notificationsEnabled = true)
        coEvery { betaRepository.syncWatched() } coAnswers {
            betaDao.upsertAll(listOf(slotOpened("com.slot")))
        }
        // Listed as well as installed, with a status left over from before it was installed.
        wishlistDao.upsert(WishlistEntity(packageName = "com.slot", addedAt = 1, currentStatus = "OPEN"))

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 0) { betaRepository.syncAll(any()) }
        coVerify(exactly = 0) { betaRepository.syncWishlist(any()) }
        coVerify(exactly = 0) { backendSyncService.sync(any()) }
        coVerify(exactly = 0) { analyticsManager.capture(any(), any()) }
        coVerify(exactly = 1) {
            notificationHelper.showSlotOpenedNotification(match { it.single().packageName == "com.slot" })
        }
        coVerify(exactly = 0) { notificationHelper.showWishlistOpenNotification(any()) }
    }

    @Test
    fun `an hourly run auto-enrolls the watchlist only`() = runTest {
        settings(autoEnrollEnabled = true)
        coEvery { betaRepository.syncWatched() } returns Unit
        betaDao.upsertAll(listOf(slotOpened("com.watched"), slotOpened("com.other")))
        wishlistDao.upsert(WishlistEntity(packageName = "com.watched", addedAt = 1))
        wishlistDao.upsert(WishlistEntity(packageName = "com.wish", addedAt = 1, currentStatus = "OPEN"))

        worker().doWork()

        coVerify(exactly = 2) { autoEnrollService.enroll(any(), any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.wish", any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.watched", any()) }
    }

    @Test
    fun `an hourly run leaves retrying to the next hour`() = runTest {
        settings()
        coEvery { betaRepository.syncWatched() } throws IOException("connectivity blip")

        assertEquals(ListenableWorker.Result.failure(), worker().doWork())
    }

    @Test
    fun `an hourly run does not re-arm the sign-in reminder`() = runTest {
        settings(notificationsEnabled = true)
        coEvery { betaRepository.syncWatched() } throws AuthenticationRequiredException()
        worker().doWork()

        // Nothing due: the run succeeds without having asked Play anything.
        coEvery { betaRepository.syncWatched() } returns Unit
        worker().doWork()

        assertEquals(true, signInReminderPosted())
        coVerify(exactly = 0) { notificationHelper.cancelSignInReminder() }
    }

    @Test
    fun `joining the last watch retires hourly work after the alert without Home`() = runTest {
        settings(autoEnrollEnabled = true, notificationsEnabled = true)
        coEvery { betaRepository.syncWatched() } returns Unit
        wishlistDao.upsert(WishlistEntity(packageName = "com.wish", addedAt = 1, currentStatus = "OPEN"))
        coEvery { autoEnrollService.enroll("com.wish", any()) } coAnswers {
            wishlistDao.remove("com.wish")
            Result.success(Unit)
        }

        worker().doWork()

        io.mockk.verifyOrder {
            notificationHelper.showAutoEnrolledNotification(any())
            scheduler.cancelWatchedSync()
        }
    }

    private fun worker(): BetaSyncWorker {
        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.inputData } returns workDataOf(BetaSyncWorker.KEY_WATCHED_ONLY to true)
        return WatchedBetaSyncWorker(
            context = ApplicationProvider.getApplicationContext<Context>(),
            params = params,
            betaRepository = betaRepository,
            betaDao = betaDao,
            wishlistDao = wishlistDao,
            notificationHelper = notificationHelper,
            backendSyncService = backendSyncService,
            autoEnrollService = autoEnrollService,
            analyticsManager = analyticsManager,
            settingsDataStore = settingsDataStore,
            scheduler = scheduler,
        )
    }

    private suspend fun settings(
        consentCompleted: Boolean = false,
        crowdsourceEnabled: Boolean = false,
        notificationsEnabled: Boolean = false,
        autoEnrollEnabled: Boolean = false,
    ) {
        settingsDataStore.edit {
            it[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = consentCompleted
            it[PreferencesKeys.CROWDSOURCE_ENABLED] = crowdsourceEnabled
            it[PreferencesKeys.NOTIFICATIONS_ENABLED] = notificationsEnabled
            it[PreferencesKeys.AUTO_ENROLL_ENABLED] = autoEnrollEnabled
        }
    }

    private suspend fun signInReminderPosted(): Boolean? = settingsDataStore.data.first()[PreferencesKeys.SIGN_IN_REMINDER_POSTED]

    private fun slotOpened(pkg: String) = BetaStatusEntity(
        packageName = pkg,
        appName = pkg,
        status = "OPEN",
        checkedAt = 1L,
        previousStatus = "FULL",
        notifiedAt = 1L,
    )
}
