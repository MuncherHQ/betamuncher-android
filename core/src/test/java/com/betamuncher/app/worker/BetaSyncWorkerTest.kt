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
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.AutoEnrollService
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SyncResult
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.NotificationHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
 *   Just as important, the upload must draw from `getVisibleWithBetas()` â€” the OPEN/ENROLLED/FULL,
 *   non-hidden query â€” and never `getAllVisible()`, which is effectively the installed-app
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
        coEvery { autoEnrollService.enroll(any(), any()) } returns Result.success(Unit)
        every { notificationHelper.showNewBetasNotification(any()) } returns true
        every { notificationHelper.showSlotOpenedNotification(any()) } returns true
        every { notificationHelper.showWishlistOpenNotification(any()) } returns true
        every { notificationHelper.showSignInReminder() } returns true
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
        // Nothing was announced, so nothing may be marked as announced â€” otherwise re-enabling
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
    fun `a beta discovered in the foreground is announced even when this sync finds nothing new`() = runTest {
        settings(notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(beta("com.foreground", "OPEN")))
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(0, 0)

        worker().doWork()
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showNewBetasNotification(any()) }
        assertNotNull(db.betaDao().getByPackage("com.foreground")!!.notifiedAt)
    }

    @Test
    fun `reenabling notifications delivers the pending beta backlog without new discoveries`() = runTest {
        settings(notificationsEnabled = false)
        db.betaDao().upsertAll(listOf(beta("com.pending", "OPEN")))

        worker().doWork()
        settings(notificationsEnabled = true)
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showNewBetasNotification(any()) }
        assertNotNull(db.betaDao().getByPackage("com.pending")!!.notifiedAt)
    }

    @Test
    fun `notifications blocked by Android remain pending until posting is allowed`() = runTest {
        settings(notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(beta("com.new", "OPEN"), slotOpened("com.slot")))
        wishlistDao.upsert(WishlistEntity(packageName = "com.wish", addedAt = 1, currentStatus = "OPEN"))
        every { notificationHelper.showNewBetasNotification(any()) } returns false
        every { notificationHelper.showSlotOpenedNotification(any()) } returns false
        every { notificationHelper.showWishlistOpenNotification(any()) } returns false

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        assertNull(db.betaDao().getByPackage("com.new")!!.notifiedAt)
        assertNull(db.betaDao().getByPackage("com.slot")!!.slotOpenedNotifiedAt)
        assertNull(wishlistDao.getByPackage("com.wish")!!.notifiedAt)

        every { notificationHelper.showNewBetasNotification(any()) } returns true
        every { notificationHelper.showSlotOpenedNotification(any()) } returns true
        every { notificationHelper.showWishlistOpenNotification(any()) } returns true

        worker().doWork()
        worker().doWork()

        coVerify(exactly = 2) { notificationHelper.showNewBetasNotification(any()) }
        coVerify(exactly = 2) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 2) { notificationHelper.showWishlistOpenNotification(any()) }
        assertNotNull(db.betaDao().getByPackage("com.new")!!.notifiedAt)
        assertNotNull(db.betaDao().getByPackage("com.slot")!!.slotOpenedNotifiedAt)
        assertNotNull(wishlistDao.getByPackage("com.wish")!!.notifiedAt)
    }

    @Test
    fun `hidden installed apps are neither announced nor auto-enrolled`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(
            listOf(beta("com.hidden.new", "OPEN", isHidden = true), slotOpened("com.hidden.slot").copy(isHidden = true)),
        )

        worker().doWork()

        coVerify(exactly = 0) { notificationHelper.showNewBetasNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 0) { autoEnrollService.enroll(any(), any()) }
        assertNull(db.betaDao().getByPackage("com.hidden.new")!!.notifiedAt)
        assertNull(db.betaDao().getByPackage("com.hidden.slot")!!.slotOpenedNotifiedAt)
    }

    @Test
    fun `a FULL to OPEN slot opening notifies exactly once across runs`() = runTest {
        settings(notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot")))
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(newOpenCount = 0, slotOpenedCount = 1)

        val notified = slot<List<BetaStatusEntity>>()
        every { notificationHelper.showSlotOpenedNotification(capture(notified)) } returns true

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

        coVerify(exactly = 0) { autoEnrollService.enroll(any(), any()) }
        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
    }

    @Test
    fun `auto-enroll handles installed and wishlist openings when notifications are disabled`() = runTest {
        settings(notificationsEnabled = false, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot")))
        wishlistDao.upsert(
            WishlistEntity(packageName = "com.wish", appName = "Wish", addedAt = 1, currentStatus = "OPEN"),
        )

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 1) { autoEnrollService.enroll("com.slot", any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.wish", any()) }
        coVerify(exactly = 0) { notificationHelper.showNewBetasNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showWishlistOpenNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showAutoEnrolledNotification(any()) }
        assertNull(db.betaDao().getByPackage("com.slot")!!.slotOpenedNotifiedAt)
        assertNull(wishlistDao.getByPackage("com.wish")!!.notifiedAt)
    }

    @Test
    fun `a package in both opening lists is auto-enrolled only once per run`() = runTest {
        settings(notificationsEnabled = false, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.shared")))
        wishlistDao.upsert(
            WishlistEntity(packageName = "com.shared", appName = "Shared", addedAt = 1, currentStatus = "OPEN"),
        )

        worker().doWork()

        coVerify(exactly = 1) { autoEnrollService.enroll("com.shared", any()) }
    }

    @Test
    fun `notification stamps do not overwrite auto-enrollment state or suppress a later wishlist opening`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.shared")))
        wishlistDao.upsert(WishlistEntity(packageName = "com.shared", addedAt = 1, currentStatus = "OPEN"))
        coEvery { autoEnrollService.enroll("com.shared", any()) } coAnswers {
            // Successful enrollment commits ENROLLED before any alert is assembled.
            db.betaDao().upsertAll(listOf(db.betaDao().getByPackage("com.shared")!!.copy(status = "ENROLLED")))
            wishlistDao.remove("com.shared")
            Result.success(Unit)
        }

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        assertNull(db.betaDao().getByPackage("com.shared")!!.slotOpenedNotifiedAt)
        assertNull(wishlistDao.getByPackage("com.shared"))
        coVerify(exactly = 0) { notificationHelper.showWishlistOpenNotification(any()) }

        // Uninstalled and put back on the list later.
        settings(notificationsEnabled = true, autoEnrollEnabled = false)
        db.betaDao().deleteByPackages(listOf("com.shared"))
        wishlistDao.upsert(WishlistEntity(packageName = "com.shared", addedAt = 2, currentStatus = "OPEN"))
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showWishlistOpenNotification(any()) }
        assertNotNull(wishlistDao.getByPackage("com.shared")!!.notifiedAt)
    }

    @Test
    fun `a first opening is announced once, as a slot, and not again by the next run`() = runTest {
        settings(notificationsEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot").copy(notifiedAt = null), beta("com.new", "OPEN")))

        worker().doWork()
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(match { it.single().packageName == "com.slot" }) }
        coVerify(exactly = 1) { notificationHelper.showNewBetasNotification(any()) }
        coVerify(exactly = 1) { notificationHelper.showNewBetasNotification(match { it.single().packageName == "com.new" }) }
    }

    @Test
    fun `an opening auto-enroll joins is not announced as open`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        // NONE -> OPEN is both a new open beta and a slot opening, so it sits in both queues.
        db.betaDao().upsertAll(listOf(slotOpened("com.slot").copy(previousStatus = "NONE", notifiedAt = null)))
        wishlistDao.upsert(WishlistEntity(packageName = "com.wish", addedAt = 1, currentStatus = "OPEN"))
        coEvery { autoEnrollService.enroll(any(), any()) } coAnswers {
            // What a verified success persists through BetaRepository.recordEnrollmentStatus.
            val pkg = firstArg<String>()
            db.betaDao().getByPackage(pkg)?.let { db.betaDao().upsertAll(listOf(it.copy(status = "ENROLLED"))) }
            wishlistDao.getByPackage(pkg)?.let { wishlistDao.upsert(it.copy(currentStatus = "ENROLLED")) }
            Result.success(Unit)
        }

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 1) { autoEnrollService.enroll("com.slot", any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.wish", any()) }
        // "Enroll now!" for a beta the user was just enrolled in is wrong on its face.
        coVerify(exactly = 0) { notificationHelper.showNewBetasNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 0) { notificationHelper.showWishlistOpenNotification(any()) }
    }

    @Test
    fun `a joined opening is left out of alerts even if its row still reads OPEN`() = runTest {
        // The exclusion must not depend on how AutoEnrollService persists its verified status:
        // the default stub here reports success without touching the database.
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.joined"), slotOpened("com.failed")))
        wishlistDao.upsert(WishlistEntity(packageName = "com.joined", addedAt = 1, currentStatus = "OPEN"))
        coEvery { autoEnrollService.enroll("com.failed", any()) } returns Result.failure(IOException("nope"))

        val announced = slot<List<BetaStatusEntity>>()
        every { notificationHelper.showSlotOpenedNotification(capture(announced)) } returns true

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        assertEquals(listOf("com.failed"), announced.captured.map { it.packageName })
        coVerify(exactly = 0) { notificationHelper.showWishlistOpenNotification(any()) }
        // Left out of the alert, so left unstamped; the failed opening was announced and stamped.
        assertNull(db.betaDao().getByPackage("com.joined")!!.slotOpenedNotifiedAt)
        assertNotNull(db.betaDao().getByPackage("com.failed")!!.slotOpenedNotifiedAt)
    }

    @Test
    fun `successful auto-enrollments get their own notification naming each app`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(
            listOf(slotOpened("com.slot").copy(appName = "Slot App"), slotOpened("com.failed")),
        )
        wishlistDao.upsert(WishlistEntity(packageName = "com.wish", appName = "Wish", addedAt = 1, currentStatus = "OPEN"))
        // A wishlist entry may not have a label yet; its package name stands in.
        wishlistDao.upsert(WishlistEntity(packageName = "com.unlabelled", addedAt = 1, currentStatus = "OPEN"))
        coEvery { autoEnrollService.enroll("com.failed", any()) } returns Result.failure(IOException("nope"))

        val joined = slot<List<String>>()
        every { notificationHelper.showAutoEnrolledNotification(capture(joined)) } returns true

        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showAutoEnrolledNotification(any()) }
        assertEquals(setOf("Slot App", "Wish", "com.unlabelled"), joined.captured.toSet())
        assertEquals(3, joined.captured.size)
    }

    @Test
    fun `a beta joined through both lists is named once, by its installed label`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.shared").copy(appName = "Installed Label")))
        wishlistDao.upsert(
            WishlistEntity(packageName = "com.shared", appName = "Wishlist Label", addedAt = 1, currentStatus = "OPEN"),
        )

        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showAutoEnrolledNotification(listOf("Installed Label")) }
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

        coVerify(exactly = 1) { autoEnrollService.enroll("com.a", any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.b", any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.c", any()) }
    }

    @Test
    fun `a failing auto-enroll does not block the notification or the remaining packages`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        coEvery { autoEnrollService.enroll("com.a", any()) } returns Result.failure(IOException("nope"))
        db.betaDao().upsertAll(listOf(slotOpened("com.a"), slotOpened("com.b")))

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 1) { autoEnrollService.enroll("com.b", any()) }
        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
    }

    @Test
    fun `failed and rate limited enrollments retry after notification without repeating the alert`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.failed")))
        wishlistDao.upsert(WishlistEntity(packageName = "com.limited", addedAt = 1, currentStatus = "OPEN"))
        coEvery { autoEnrollService.enroll("com.failed", any()) } returns Result.failure(IOException("temporarily unavailable"))
        coEvery { autoEnrollService.enroll("com.limited", any()) } returns Result.failure(IllegalStateException("Rate limited"))

        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertNotNull(db.betaDao().getByPackage("com.failed")!!.slotOpenedNotifiedAt)
        assertNotNull(wishlistDao.getByPackage("com.limited")!!.notifiedAt)
        coVerify(exactly = 0) { notificationHelper.showAutoEnrolledNotification(any()) }

        coEvery { autoEnrollService.enroll("com.failed", any()) } coAnswers {
            db.betaDao().upsertAll(listOf(db.betaDao().getByPackage("com.failed")!!.copy(status = "ENROLLED")))
            Result.success(Unit)
        }
        coEvery { autoEnrollService.enroll("com.limited", any()) } coAnswers {
            wishlistDao.upsert(wishlistDao.getByPackage("com.limited")!!.copy(currentStatus = "ENROLLED"))
            Result.success(Unit)
        }

        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 2) { autoEnrollService.enroll("com.failed", any()) }
        coVerify(exactly = 2) { autoEnrollService.enroll("com.limited", any()) }
        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 1) { notificationHelper.showWishlistOpenNotification(any()) }
        // The run that finally joined both says so, once.
        coVerify(exactly = 1) { notificationHelper.showAutoEnrolledNotification(listOf("com.failed", "com.limited")) }
        assertEquals("ENROLLED", db.betaDao().getByPackage("com.failed")!!.status)
        assertEquals("ENROLLED", wishlistDao.getByPackage("com.limited")!!.currentStatus)
    }

    @Test
    fun `enabling auto-enrollment after opening alerts still enrolls available slots`() = runTest {
        settings(notificationsEnabled = true, autoEnrollEnabled = false)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot")))
        wishlistDao.upsert(WishlistEntity(packageName = "com.wish", addedAt = 1, currentStatus = "OPEN"))

        worker().doWork()
        coVerify(exactly = 0) { autoEnrollService.enroll(any(), any()) }
        assertTrue(db.betaDao().getSlotOpenedBetas().isEmpty())
        assertTrue(wishlistDao.getUnnotifiedOpenWishlist().isEmpty())

        settings(notificationsEnabled = true, autoEnrollEnabled = true)
        worker().doWork()

        coVerify(exactly = 1) { autoEnrollService.enroll("com.slot", any()) }
        coVerify(exactly = 1) { autoEnrollService.enroll("com.wish", any()) }
        coVerify(exactly = 1) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 1) { notificationHelper.showWishlistOpenNotification(any()) }
    }

    @Test
    fun `closed and enrolled wishlist entries are excluded from auto-enrollment`() = runTest {
        settings(autoEnrollEnabled = true)
        for (status in listOf("FULL", "NONE", "UNKNOWN", "ENROLLED")) {
            wishlistDao.upsert(
                WishlistEntity(packageName = "com.wish.${status.lowercase()}", addedAt = 1, currentStatus = status),
            )
        }

        worker().doWork()

        coVerify(exactly = 0) { autoEnrollService.enroll(any(), any()) }
    }

    // ----------------------------------------------------------- retry policy

    @Test
    fun `worker cancellation is propagated instead of requesting a retry`() = runTest {
        coEvery { betaRepository.syncAll(any()) } throws CancellationException("work stopped")

        try {
            worker().doWork()
            fail("Worker cancellation must propagate")
        } catch (expected: CancellationException) {
            assertEquals("work stopped", expected.message)
        }

        coVerify(exactly = 0) { notificationHelper.showNewBetasNotification(any()) }
    }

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
        // practice â€” but the upload sits *before* the notification block inside one try/catch, so
        // if it ever did throw the user would lose the alerts they actually care about and the run
        // would burn a retry. Pinning today's ordering so a change to it is visible.
        assertEquals(ListenableWorker.Result.retry(), worker(runAttemptCount = 0).doWork())
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
    }

    // ------------------------------------------------------------- lost session

    @Test
    fun `a lost session ends the run without a retry or any further work`() = runTest {
        settings(consentCompleted = true, crowdsourceEnabled = true, notificationsEnabled = true, autoEnrollEnabled = true)
        db.betaDao().upsertAll(listOf(slotOpened("com.slot")))
        coEvery { betaRepository.syncAll(any()) } throws AuthenticationRequiredException()

        // BetaChecker has already cleared the cookies, so no retry can succeed before the user
        // signs in again. The attempt budget must not be spent finding that out three times.
        assertEquals(ListenableWorker.Result.failure(), worker(runAttemptCount = 0).doWork())

        coVerify(exactly = 0) { backendSyncService.sync(any()) }
        coVerify(exactly = 0) { autoEnrollService.enroll(any(), any()) }
        coVerify(exactly = 0) { notificationHelper.showSlotOpenedNotification(any()) }
        coVerify(exactly = 1) { notificationHelper.showSignInReminder() }
    }

    @Test
    fun `a session lost during the wishlist scan is handled the same way`() = runTest {
        settings(notificationsEnabled = true)
        coEvery { betaRepository.syncWishlist(any()) } throws AuthenticationRequiredException()

        assertEquals(ListenableWorker.Result.failure(), worker().doWork())

        coVerify(exactly = 1) { notificationHelper.showSignInReminder() }
    }

    @Test
    fun `the sign-in reminder is posted once per lost session`() = runTest {
        settings(notificationsEnabled = true)
        coEvery { betaRepository.syncAll(any()) } throws AuthenticationRequiredException()

        worker().doWork()
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showSignInReminder() }
        assertEquals(true, signInReminderPosted())
    }

    @Test
    fun `a sync Play accepts re-arms the reminder for the next lost session`() = runTest {
        settings(notificationsEnabled = true)
        coEvery { betaRepository.syncAll(any()) } throws AuthenticationRequiredException()
        worker().doWork()

        // Only a fresh sign-in gets a later scan past Play.
        coEvery { betaRepository.syncAll(any()) } returns SyncResult(0, 0)
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        worker().doWork()

        assertNull(signInReminderPosted())
        // A reminder left on screen by a user who signed in from the launcher is withdrawn, once.
        coVerify(exactly = 1) { notificationHelper.cancelSignInReminder() }

        coEvery { betaRepository.syncAll(any()) } throws AuthenticationRequiredException()
        worker().doWork()

        coVerify(exactly = 2) { notificationHelper.showSignInReminder() }
    }

    @Test
    fun `no sign-in reminder when the user turned notifications off`() = runTest {
        settings(notificationsEnabled = false)
        coEvery { betaRepository.syncAll(any()) } throws AuthenticationRequiredException()

        assertEquals(ListenableWorker.Result.failure(), worker().doWork())

        coVerify(exactly = 0) { notificationHelper.showSignInReminder() }
        // Nothing was shown, so nothing was consumed: turning notifications back on while still
        // signed out delivers the reminder on the next run.
        assertNull(signInReminderPosted())

        settings(notificationsEnabled = true)
        worker().doWork()

        coVerify(exactly = 1) { notificationHelper.showSignInReminder() }
    }

    @Test
    fun `a sign-in reminder Android refuses to post stays pending`() = runTest {
        settings(notificationsEnabled = true)
        coEvery { betaRepository.syncAll(any()) } throws AuthenticationRequiredException()
        every { notificationHelper.showSignInReminder() } returns false

        worker().doWork()
        assertNull(signInReminderPosted())

        every { notificationHelper.showSignInReminder() } returns true
        worker().doWork()
        worker().doWork()

        coVerify(exactly = 2) { notificationHelper.showSignInReminder() }
        assertEquals(true, signInReminderPosted())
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
            scheduler = mockk(relaxed = true),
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

    private suspend fun signInReminderPosted(): Boolean? = settingsDataStore.data.first()[PreferencesKeys.SIGN_IN_REMINDER_POSTED]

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
