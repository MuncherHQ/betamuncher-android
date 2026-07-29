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
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SyncResult
import com.betamuncher.app.data.remote.AutoEnrollService
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.NotificationHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * `BetaSyncWorker` is where the app's two loudest promises are actually kept, and neither is
 * visible from any other class:
 *
 * * **Nothing leaves the device unless the user said yes.** Consent must be *completed* and
 *   crowdsourcing must be *on* (both default to false), and debug demo data is excluded outright.
 *   Just as important, the upload must draw from `getVisibleWithBetas()` — the OPEN/ENROLLED/FULL,
 *   non-hidden query — and never `getAllVisible()`, which is effectively the installed-app
 *   inventory. That distinction is one identifier away from shipping "every app this device has"
 *   to a server, and it has been wrong before, so it is pinned by call-recording rather than by
 *   reading the resulting list.
 * * **A user is told about a slot exactly once.** The notify-then-mark pair has to be atomic
 *   enough that the next run sees the row as handled; otherwise a periodic worker re-notifies the
 *   same opening every sync until the status changes.
 *
 * The DAO here is a real Room instance wrapped in a recording decorator rather than a mock, so the
 * dedup test exercises the actual `markSlotOpenedNotified` SQL instead of a stubbed return value.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BetaSyncWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Plain (non-test) scope: DataStore's coroutines must not be awaited by `runTest`. */
    private val dataStoreScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private lateinit var settingsDataStore: DataStore<Preferences>

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var betaDao: RecordingBetaDao
    private lateinit var wishlistDao: WishlistDao

    private val betaRepository = mockk<BetaRepository>()
    private val notificationHelper = mockk<NotificationHelper>(relaxed = true)
    private val backendSyncService = mockk<BackendSyncService>(relaxed = true)
    private val autoEnrollService = mockk<AutoEnrollService>(relaxed = true)
    private val analyticsManager = mockk<AnalyticsManager>(relaxed = true)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Per-test store: the Context.settingsDataStore delegate caches one instance per process
        // and would leak state between tests.
        val prefsFile = tempFolder.newFile("settings.preferences_pb").also { it.delete() }
        settingsDataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) { prefsFile }
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        betaDao = RecordingBetaDao(db.betaDao())
        wishlistDao = db.wishlistDao()

        coEvery { betaRepository.syncAll(any()) } returns SyncResult(0, 0)
        coEvery { betaRepository.syncWishlist(any()) } returns 0
        coEvery { autoEnrollService.enroll(any()) } returns Result.success(Unit)
        DemoMode.reset()
    }

    @After
    fun tearDown() {
        db.close()
        dataStoreScope.cancel()
        DemoMode.reset()
    }

    // ------------------------------------------------------- crowdsource gating

    @Test
    fun `no upload when both privacy toggles are left at their defaults`() = runTest {
        clearSettings()
        seedUploadableBeta()

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 0) { backendSyncService.sync(any()) }
    }

    @Test
    fun `no upload when the privacy consent flow was never completed`() = runTest {
        // Crowdsourcing on but consent unfinished: the user has not been shown what sharing means,
        // so the flag alone must not be enough to start uploading.
        settings(consentCompleted = false, crowdsourceEnabled = true)
        seedUploadableBeta()

        worker().doWork()

        coVerify(exactly = 0) { backendSyncService.sync(any()) }
    }

    @Test
    fun `no upload when crowdsourcing is disabled`() = runTest {
        settings(consentCompleted = true, crowdsourceEnabled = false)
        seedUploadableBeta()

        worker().doWork()

        coVerify(exactly = 0) { backendSyncService.sync(any()) }
    }

    @Test
    fun `no upload while demo mode is active`() = runTest {
        // Demo statuses are fabricated; uploading them would poison the public dataset.
        settings(consentCompleted = true, crowdsourceEnabled = true)
        seedUploadableBeta()
        DemoMode.activate()

        worker().doWork()

        coVerify(exactly = 0) { backendSyncService.sync(any()) }
    }

    @Test
    fun `upload reads the beta-bearing query and never the full app inventory`() = runTest {
        settings(consentCompleted = true, crowdsourceEnabled = true)
        db.betaDao().upsertAll(
            listOf(
                beta("com.open", "OPEN"),
                beta("com.enrolled", "ENROLLED"),
                beta("com.full", "FULL"),
                beta("com.none", "NONE"),
                beta("com.unknown", "UNKNOWN"),
                beta("com.hidden", "OPEN", isHidden = true),
            ),
        )

        val uploaded = slot<List<BetaStatusEntity>>()
        coEvery { backendSyncService.sync(capture(uploaded)) } returns Unit

        worker().doWork()

        assertEquals(1, betaDao.calls.count { it == "getVisibleWithBetas" })
        assertEquals(
            "getAllVisible() is the installed-app inventory and must never feed the uploader",
            0,
            betaDao.calls.count { it == "getAllVisible" },
        )
        assertEquals(
            setOf("com.open", "com.enrolled", "com.full"),
            uploaded.captured.map { it.packageName }.toSet(),
        )
    }

    // ------------------------------------------------------------ notifications

    @Test
    fun `no notifications when the user turned them off`() = runTest {
        settings(notificationsEnabled = false)
        db.betaDao().upsertAll(listOf(beta("com.open", "OPEN"), slotOpened("com.slot")))
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(newOpenCount = 1, slotOpenedCount = 1)

        worker().doWork()

        coVerify(exactly = 0) { notificationHelper.showNewBetasNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
        // Nothing was announced, so nothing may be marked as announced — otherwise re-enabling
        // notifications would silently swallow the backlog.
        assertNull(db.betaDao().getByPackage("com.open")!!.notifiedAt)
        assertNull(db.betaDao().getByPackage("com.slot")!!.slotOpenedNotifiedAt)
    }

    @Test
    fun `a new open beta notifies once and is marked notified`() = runTest {
        settings(notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(beta("com.open", "OPEN")))
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(newOpenCount = 1, slotOpenedCount = 0)

        worker().doWork()
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showNewBetasNotification(any()) }
        assertNotNull(db.betaDao().getByPackage("com.open")!!.notifiedAt)
    }

    @Test
    fun `a FULL to OPEN slot opening notifies exactly once across runs`() = runTest {
        settings(notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot")))
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(newOpenCount = 0, slotOpenedCount = 1)

        val notified = slot<List<BetaStatusEntity>>()
        every { notificationHelper.showSlotOpenedNotification(capture(notified)) } returns Unit

        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
        assertEquals(listOf("com.slot"), notified.captured.map { it.packageName })
        assertNotNull(
            "the row must be marked so the next periodic run does not re-notify",
            db.betaDao().getByPackage("com.slot")!!.slotOpenedNotifiedAt,
        )

        // Second run: same DB state, worker must stay quiet.
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
        assertTrue(db.betaDao().getSlotOpenedBetas().isEmpty())
    }

    @Test
    fun `wishlist open betas are notified and stamped`() = runTest {
        // Wishlist monitoring used to be gated on an active subscription. ADR-0012 removed the
        // paid tier, so every build gets this.
        settings(notificationsEnabled = true)
        wishlistDao.upsert(
            WishlistEntity(packageName = "com.wish", appName = "Wish", addedAt = 1, currentStatus = "OPEN"),
        )

        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showWishlistOpenNotification(any()) }
        coVerify(exactly = 1) { betaRepository.syncWishlist(any()) }
        // Stamped, so the same opening is not announced twice.
        assertTrue(wishlistDao.getUnnotifiedOpenWishlist().isEmpty())
        assertNotNull(wishlistDao.getByPackage("com.wish")!!.notifiedAt)
    }

    @Test
    fun `a wishlist app that is already notified is not announced again`() = runTest {
        settings(notificationsEnabled = true)
        wishlistDao.upsert(
            WishlistEntity(
                packageName = "com.wish",
                appName = "Wish",
                addedAt = 1,
                currentStatus = "OPEN",
                notifiedAt = 999L,
            ),
        )

        worker().doWork()

        coVerify(exactly = 0) { notificationHelper.showWishlistOpenNotification(any()) }
    }

    // ------------------------------------------------------------- auto-enroll

    @Test
    fun `auto-enroll is skipped unless the user opted in`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = false)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot")))

        worker().doWork()

        coVerify(exactly = 0) { autoEnrollService.enroll(any()) }
        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
    }

    @Test
    fun `every opened slot is auto-enrolled, not just the first`() = runTest {
        // BetaEnrollmentService rate-limits to one action per 5s; the worker spaces its calls so
        // the 2nd and 3rd packages are not silently dropped as RateLimited.
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(
            listOf(slotOpened("com.a"), slotOpened("com.b"), slotOpened("com.c")),
        )

        worker().doWork()

        coVerify(exactly = 1) { autoEnrollService.enroll("com.a") }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.b") }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.c") }
    }

    @Test
    fun `a failing auto-enroll does not block the notification or the remaining packages`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        coEvery { autoEnrollService.enroll("com.a") } returns Result.failure(IOException("nope"))
        db.betaDao().upsertAll(listOf(slotOpened("com.a"), slotOpened("com.b")))

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 1) { autoEnrollService.enroll("com.b") }
        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
    }

    // ----------------------------------------------------------- retry policy

    @Test
    fun `a transient sync failure asks WorkManager to retry`() = runTest {
        settings()
        coEvery { betaRepository.syncAll(any()) } throws IOException("connectivity blip")

        assertEquals(ListenableWorker.Result.retry(), worker(runAttemptCount = 0).doWork())
        assertEquals(ListenableWorker.Result.retry(), worker(runAttemptCount = 2).doWork())
    }

    @Test
    fun `retries stop once the attempt budget is spent`() = runTest {
        settings()
        coEvery { betaRepository.syncAll(any()) } throws IOException("still broken")

        assertEquals(ListenableWorker.Result.failure(), worker(runAttemptCount = 3).doWork())
    }

    @Test
    fun `an upload failure aborts the run before any notification is shown`() = runTest {
        settings(consentCompleted = true, crowdsourceEnabled = true, notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(beta("com.open", "OPEN"), slotOpened("com.slot")))
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(newOpenCount = 1, slotOpenedCount = 1)
        coEvery { backendSyncService.sync(any()) } throws IOException("backend down")

        // `BackendSyncService.postChunk` swallows its own errors, so this should not happen in
        // practice — but the upload sits *before* the notification block inside one try/catch, so
        // if it ever did throw the user would lose the alerts they actually care about and the run
        // would burn a retry. Pinning today's ordering so a change to it is visible.
        assertEquals(ListenableWorker.Result.retry(), worker(runAttemptCount = 0).doWork())
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
    }

    // ------------------------------------------------------------------ helpers

    private fun worker(runAttemptCount: Int = 0): BetaSyncWorker {
        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.runAttemptCount } returns runAttemptCount
        return BetaSyncWorker(
            context = context,
            params = params,
            betaRepository = betaRepository,
            betaDao = betaDao,
            wishlistDao = wishlistDao,
            notificationHelper = notificationHelper,
            backendSyncService = backendSyncService,
            autoEnrollService = autoEnrollService,
            analyticsManager = analyticsManager,
            settingsDataStore = settingsDataStore,
        )
    }

    /** Writes every key the worker reads, so no test depends on leftovers from another. */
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

    private suspend fun clearSettings() {
        settingsDataStore.edit { it.clear() }
    }

    private suspend fun seedUploadableBeta() {
        db.betaDao().upsertAll(listOf(beta("com.open", "OPEN")))
    }

    private fun beta(pkg: String, status: String, isHidden: Boolean = false) = BetaStatusEntity(
        packageName = pkg,
        appName = pkg,
        status = status,
        checkedAt = 1L,
        isHidden = isHidden,
    )

    private fun slotOpened(pkg: String) = BetaStatusEntity(
        packageName = pkg,
        appName = pkg,
        status = "OPEN",
        checkedAt = 1L,
        previousStatus = "FULL",
        notifiedAt = 1L,
        slotOpenedNotifiedAt = null,
    )

    /**
     * Delegating decorator that records which read query the worker used. A mock would let the
     * privacy assertion pass against stubbed data; this keeps the real SQL in the loop while still
     * proving `getAllVisible()` is never touched.
     */
    private class RecordingBetaDao(private val delegate: BetaDao) : BetaDao by delegate {
        val calls = mutableListOf<String>()

        override suspend fun getAllVisible(): List<BetaStatusEntity> {
            calls += "getAllVisible"
            return delegate.getAllVisible()
        }

        override suspend fun getVisibleWithBetas(): List<BetaStatusEntity> {
            calls += "getVisibleWithBetas"
            return delegate.getVisibleWithBetas()
        }

        override suspend fun getAll(): List<BetaStatusEntity> {
            calls += "getAll"
            return delegate.getAll()
        }
    }
}
