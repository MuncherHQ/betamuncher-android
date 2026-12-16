package com.betamuncher.app.data.repository

import androidx.room.withTransaction
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.BetaChecker
import com.betamuncher.app.data.remote.BetaInfo
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BetaRepositoryTest {

    private val betaDao = mockk<BetaDao>()
    private val betaVersionDao = mockk<BetaVersionDao>()
    private val wishlistDao = mockk<WishlistDao>()
    private val betaChecker = mockk<BetaChecker>()
    private val appRepository = mockk<AppRepository>()
    private val db = mockk<AppDatabase>()

    private lateinit var repository: BetaRepository

    @Before
    fun setUp() {
        // mockkStatic is required: withTransaction is a static extension function in Room KTX
        // and won't be intercepted by the mock object alone without it.
        // mockkStatic is required: withTransaction is a static extension in Room KTX.
        // With mockkStatic, args[0] = receiver (db), args[1] = the transaction block.
        mockkStatic("androidx.room.RoomDatabaseKt")
        coEvery { db.withTransaction<Unit>(any<suspend () -> Unit>()) } coAnswers {
            @Suppress("UNCHECKED_CAST")
            (args[1] as suspend () -> Unit).invoke()
        }

        coEvery { betaDao.getAllFlow() } returns flowOf(emptyList())
        coEvery { betaDao.upsertAll(any()) } just Runs
        coEvery { betaVersionDao.insertAll(any()) } just Runs
        coEvery { betaDao.removeUninstalled(any()) } just Runs

        repository = BetaRepository(betaDao, betaVersionDao, wishlistDao, betaChecker, appRepository, db)
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    @Test
    fun `home snapshot excludes hidden apps just like its observer`() = runTest {
        val visible = entity("com.visible", "OPEN")
        coEvery { betaDao.getAllVisible() } returns listOf(visible)

        assertEquals(listOf(visible), repository.getAllBetaStatuses())

        coVerify(exactly = 0) { betaDao.getAll() }
    }

    @Test
    fun `verified enrollment updates installed and wishlist cache immediately`() = runTest {
        val installed = entity("com.example.a", "OPEN").copy(
            isHidden = true,
            slotOpenedNotifiedAt = 123L,
        )
        val wished = WishlistEntity(packageName = "com.example.a", addedAt = 1, currentStatus = "OPEN")
        coEvery { betaDao.getByPackage("com.example.a") } returns installed
        coEvery { wishlistDao.getByPackage("com.example.a") } returns wished
        coEvery { wishlistDao.upsert(any()) } just Runs

        repository.recordEnrollmentStatus("com.example.a", BetaStatus.ENROLLED)

        coVerify {
            betaDao.upsertAll(
                match {
                    it.single().status == "ENROLLED" && it.single().isHidden &&
                        it.single().slotOpenedNotifiedAt == null
                },
            )
            wishlistDao.upsert(match { it.currentStatus == "ENROLLED" && it.lastCheckedAt != null })
        }
        coVerify(exactly = 0) { betaChecker.checkBatchDetailed(any(), any(), any(), any()) }
    }

    @Test
    fun `verified actions mark a beta as already announced so leaving it is not alerted`() = runTest {
        coEvery { betaDao.getByPackage("com.example.a") } returns entity("com.example.a", "OPEN")
        coEvery { wishlistDao.getByPackage("com.example.a") } returns WishlistEntity(
            packageName = "com.example.a",
            addedAt = 1,
            currentStatus = "ENROLLED",
        )
        coEvery { wishlistDao.upsert(any()) } just Runs

        // Joined before any alert went out, then left: neither table may queue a "now open" alert.
        repository.recordEnrollmentStatus("com.example.a", BetaStatus.OPEN)

        coVerify { betaDao.upsertAll(match { it.single().notifiedAt != null }) }
        coVerify { wishlistDao.upsert(match { it.currentStatus == "OPEN" && it.notifiedAt != null }) }
    }

    @Test
    fun `verified actions keep an existing announcement stamp and clear it for non-open wishlist states`() = runTest {
        coEvery { betaDao.getByPackage("com.example.a") } returns entity("com.example.a", "OPEN").copy(notifiedAt = 5L)
        coEvery { wishlistDao.getByPackage("com.example.a") } returns WishlistEntity(
            packageName = "com.example.a",
            addedAt = 1,
            currentStatus = "OPEN",
            notifiedAt = 5L,
        )
        coEvery { wishlistDao.upsert(any()) } just Runs

        repository.recordEnrollmentStatus("com.example.a", BetaStatus.ENROLLED)

        coVerify { betaDao.upsertAll(match { it.single().notifiedAt == 5L }) }
        // Cleared so a later genuine re-opening of the wishlist entry is announced again.
        coVerify { wishlistDao.upsert(match { it.currentStatus == "ENROLLED" && it.notifiedAt == null }) }
    }

    @Test
    fun `verified leave persists the returned FULL status instead of assuming OPEN`() = runTest {
        coEvery { betaDao.getByPackage("com.example.a") } returns entity("com.example.a", "ENROLLED")
        coEvery { wishlistDao.getByPackage("com.example.a") } returns null

        repository.recordEnrollmentStatus("com.example.a", BetaStatus.FULL)

        coVerify { betaDao.upsertAll(match { it.single().status == "FULL" }) }
    }

    @Test
    fun `verified enrollment is immediate and an older installed scan cannot overwrite it`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var current = entity("com.example.a", "OPEN", checkedAt = 0L)
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } coAnswers { listOf(current) }
        coEvery { betaDao.getByPackage("com.example.a") } coAnswers { current }
        coEvery { wishlistDao.getByPackage("com.example.a") } returns null
        coEvery { betaDao.upsertAll(any()) } answers {
            firstArg<List<BetaStatusEntity>>().singleOrNull()?.let { current = it }
            Unit
        }
        coEvery { betaChecker.checkBatchDetailed(any(), any(), any(), any()) } coAnswers {
            started.complete(Unit)
            release.await()
            deliver(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))
        }
        val scan = async { repository.syncAll() }
        started.await()
        val enrollment = async { repository.recordEnrollmentStatus("com.example.a", BetaStatus.ENROLLED) }
        runCurrent()
        assertTrue(enrollment.isCompleted)
        assertEquals("ENROLLED", current.status)

        release.complete(Unit)
        scan.await()
        enrollment.await()

        assertEquals("ENROLLED", current.status)
    }

    @Test
    fun `wishlist check cannot overwrite a verified enrollment during the request`() = runTest {
        var current = WishlistEntity(packageName = "com.wish", addedAt = 1, currentStatus = "OPEN")
        coEvery { betaDao.getByPackage("com.wish") } returns null
        coEvery { wishlistDao.getByPackage("com.wish") } coAnswers { current }
        coEvery { wishlistDao.getAll() } coAnswers { listOf(current) }
        coEvery { wishlistDao.upsert(any()) } answers { current = firstArg() }
        coEvery { betaChecker.checkBatch(any(), any()) } coAnswers {
            repository.recordEnrollmentStatus("com.wish", BetaStatus.ENROLLED)
            mapOf("com.wish" to BetaStatus.OPEN)
        }

        assertEquals(0, repository.syncWishlist())

        assertEquals("ENROLLED", current.currentStatus)
        coVerify(exactly = 1) { wishlistDao.upsert(any()) }
    }

    @Test
    fun `verified status advances cache timestamps even if the clock has not advanced`() = runTest {
        val timestamp = System.currentTimeMillis() + 1_000L
        coEvery { betaDao.getByPackage("com.example.a") } returns entity("com.example.a", "OPEN", timestamp)
        coEvery { wishlistDao.getByPackage("com.example.a") } returns WishlistEntity(
            packageName = "com.example.a",
            addedAt = 1,
            lastCheckedAt = timestamp,
        )
        coEvery { wishlistDao.upsert(any()) } just Runs

        repository.recordEnrollmentStatus("com.example.a", BetaStatus.ENROLLED)

        coVerify { betaDao.upsertAll(match { it.single().checkedAt > timestamp }) }
        coVerify { wishlistDao.upsert(match { (it.lastCheckedAt ?: 0L) > timestamp }) }
    }

    @Test
    fun `syncAll counts new open betas when package has no prior record`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        // Empty DB — package is new, will be checked
        coEvery { betaDao.getAll() } returns emptyList()
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))

        val result = repository.syncAll()

        assertEquals(1, result.newOpenCount)
        assertEquals(0, result.slotOpenedCount)
    }

    @Test
    fun `syncAll counts slot openings when FULL transitions to OPEN`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } returnsMany listOf(
            listOf(entity("com.example.a", "FULL", checkedAt = 0L)),
            listOf(entity("com.example.a", "FULL", checkedAt = 0L)),
        )
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))

        val result = repository.syncAll()

        assertEquals(1, result.newOpenCount)
        assertEquals(1, result.slotOpenedCount)
    }

    @Test
    fun `syncAll does not count slot opening when UNKNOWN transitions to OPEN`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } returnsMany listOf(
            listOf(entity("com.example.a", "UNKNOWN", checkedAt = 0L)),
            listOf(entity("com.example.a", "UNKNOWN", checkedAt = 0L)),
        )
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))

        val result = repository.syncAll()

        assertEquals(1, result.newOpenCount)
        assertEquals(0, result.slotOpenedCount)
    }

    @Test
    fun `slot opening survives repeated scans even after notification is acknowledged`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))
        for (closedStatus in listOf("FULL", "NONE")) {
            var current = entity("com.example.a", closedStatus, checkedAt = 0L)
            coEvery { betaDao.getAll() } coAnswers { listOf(current) }
            coEvery { betaDao.upsertAll(any()) } answers {
                current = firstArg<List<BetaStatusEntity>>().single()
            }

            assertEquals(1, repository.syncAll().slotOpenedCount)
            current = current.copy(checkedAt = 0L)
            assertEquals(0, repository.syncAll().slotOpenedCount)

            assertEquals(closedStatus, current.previousStatus)
            assertNull(current.slotOpenedNotifiedAt)

            current = current.copy(checkedAt = 0L, slotOpenedNotifiedAt = 123L)
            repository.syncAll()

            assertEquals(closedStatus, current.previousStatus)
            assertEquals(123L, current.slotOpenedNotifiedAt)
        }
    }

    @Test
    fun `manual leave followed by open scans does not create auto-enrollment eligibility`() = runTest {
        var current = entity("com.example.a", "ENROLLED", checkedAt = 0L)
        coEvery { betaDao.getByPackage("com.example.a") } coAnswers { current }
        coEvery { wishlistDao.getByPackage("com.example.a") } returns null
        coEvery { betaDao.getAll() } coAnswers { listOf(current) }
        coEvery { betaDao.upsertAll(any()) } answers {
            current = firstArg<List<BetaStatusEntity>>().single()
        }
        coEvery { appRepository.getInstalledUserApps() } returns listOf(InstalledApp("com.example.a", "App A"))
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))

        repository.recordEnrollmentStatus("com.example.a", BetaStatus.OPEN)
        assertEquals("ENROLLED", current.previousStatus)

        repeat(2) {
            current = current.copy(checkedAt = 0L)
            assertEquals(0, repository.syncAll().slotOpenedCount)
            assertEquals("OPEN", current.previousStatus)
        }
    }

    @Test
    fun `syncAll rechecks packages cached as UNKNOWN`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } returnsMany listOf(
            listOf(entity("com.example.a", "UNKNOWN", checkedAt = System.currentTimeMillis())),
            listOf(entity("com.example.a", "UNKNOWN", checkedAt = System.currentTimeMillis())),
        )
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.NONE)))

        repository.syncAll()

        coVerify(exactly = 1) { betaChecker.checkBatchDetailed(any(), any(), any(), any()) }
    }

    @Test
    fun `syncAll skips packages within cache window`() = runTest {
        val now = System.currentTimeMillis()
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        // checkedAt = now → within 6h cache window
        coEvery { betaDao.getAll() } returns listOf(
            entity("com.example.a", "OPEN", checkedAt = now),
        )

        val result = repository.syncAll()

        assertEquals(0, result.newOpenCount)
        coVerify(exactly = 0) { betaChecker.checkBatchDetailed(any(), any(), any(), any()) }
    }

    @Test
    fun `syncAll skips removeUninstalled when no apps installed`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns emptyList()
        coEvery { betaDao.getAll() } returns emptyList()

        repository.syncAll()

        coVerify(exactly = 0) { betaDao.removeUninstalled(any()) }
    }

    @Test
    fun `syncAll inserts BetaVersionEntity when versionCode changes`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } returnsMany listOf(
            listOf(entity("com.example.a", "OPEN", checkedAt = 0L, versionCode = 10L)),
            listOf(entity("com.example.a", "OPEN", checkedAt = 0L, versionCode = 10L)),
        )
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN, version = "2.0", versionCode = 20L)))

        repository.syncAll()

        coVerify { betaVersionDao.insertAll(match { it.size == 1 && it[0].versionCode == 20L }) }
    }

    @Test
    fun `syncAll does not insert BetaVersionEntity when versionCode unchanged`() = runTest {
        val vc = 10L
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } returnsMany listOf(
            listOf(entity("com.example.a", "OPEN", checkedAt = 0L, versionCode = vc)),
            listOf(entity("com.example.a", "OPEN", checkedAt = 0L, versionCode = vc)),
        )
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN, version = "1.0", versionCode = vc)))

        repository.syncAll()

        coVerify(exactly = 0) { betaVersionDao.insertAll(any()) }
    }

    @Test
    fun `wishlist check queued during foreground scan processes the newly added item`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.installed", "Installed"),
        )
        coEvery { betaDao.getAll() } returns emptyList()
        coEvery { betaChecker.checkBatchDetailed(any(), any(), any(), any()) } coAnswers {
            started.complete(Unit)
            release.await()
            deliver(mapOf("com.installed" to BetaInfo(BetaStatus.OPEN)))
        }
        val foreground = async { repository.syncAll() }
        started.await()
        val wish = WishlistEntity(packageName = "com.wish", addedAt = 1)
        coEvery { wishlistDao.getAll() } returns listOf(wish)
        coEvery { wishlistDao.upsert(any()) } just Runs
        coEvery { betaChecker.checkBatch(any(), any()) } returns mapOf("com.wish" to BetaStatus.OPEN)

        val wishlist = async { repository.syncWishlist() }
        runCurrent()
        assertFalse(wishlist.isCompleted)
        coVerify(exactly = 0) { betaChecker.checkBatch(any(), any()) }

        release.complete(Unit)
        foreground.await()
        assertEquals(1, wishlist.await())
        coVerify(exactly = 1) { betaChecker.checkBatch(listOf("com.wish"), any()) }
        coVerify { wishlistDao.upsert(match { it.packageName == "com.wish" && it.currentStatus == "OPEN" }) }
    }

    @Test
    fun `queued sync waits for foreground scan and reuses its fresh cache`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var cached = emptyList<BetaStatusEntity>()
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } coAnswers { cached }
        coEvery { betaDao.upsertAll(any()) } answers { cached = firstArg() }
        coEvery { betaChecker.checkBatchDetailed(any(), any(), any(), any()) } coAnswers {
            started.complete(Unit)
            release.await()
            deliver(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))
        }
        val foreground = async { repository.syncAll() }
        started.await()

        val background = async { repository.syncAll() }
        runCurrent()
        assertFalse(background.isCompleted)
        coVerify(exactly = 1) { betaChecker.checkBatchDetailed(any(), any(), any(), any()) }

        release.complete(Unit)
        assertEquals(SyncResult(1, 0), foreground.await())
        assertEquals(SyncResult(0, 0), background.await())
        coVerify(exactly = 1) { betaChecker.checkBatchDetailed(any(), any(), any(), any()) }
    }

    @Test
    fun `installed app slot notification resets across two opening cycles`() = runTest {
        var current = entity("com.example.a", "FULL", checkedAt = 0L)
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        coEvery { betaDao.getAll() } coAnswers { listOf(current) }
        coEvery { betaDao.upsertAll(any()) } answers { current = firstArg<List<BetaStatusEntity>>().single() }
        stubScans(
            mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)),
            mapOf("com.example.a" to BetaInfo(BetaStatus.FULL)),
            mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)),
        )

        assertEquals(1, repository.syncAll().slotOpenedCount)
        current = current.copy(slotOpenedNotifiedAt = 123L, checkedAt = 0L)

        repository.syncAll()
        assertNull(current.slotOpenedNotifiedAt)
        current = current.copy(checkedAt = 0L)

        assertEquals(1, repository.syncAll().slotOpenedCount)
        assertEquals("FULL", current.previousStatus)
        assertNull(current.slotOpenedNotifiedAt)
    }

    @Test
    fun `hidden apps are not scanned until they are unhidden`() = runTest {
        val stored = storeRows(
            entity("com.example.hidden", "UNKNOWN", checkedAt = 0L).copy(isHidden = true),
            entity("com.example.visible", "OPEN", checkedAt = 0L),
        )
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.hidden", "Hidden"),
            InstalledApp("com.example.visible", "Visible"),
        )
        stubScans(mapOf("com.example.visible" to BetaInfo(BetaStatus.OPEN)))

        repository.syncAll()

        // Neither staleness nor UNKNOWN, which is otherwise always rechecked, brings it back.
        coVerify(exactly = 1) { betaChecker.checkBatchDetailed(listOf("com.example.visible"), any(), any(), any()) }

        stored["com.example.hidden"] = stored.getValue("com.example.hidden").copy(isHidden = false)
        stubScans(mapOf("com.example.hidden" to BetaInfo(BetaStatus.OPEN)))

        repository.syncAll()

        // Its checkedAt went stale while hidden, so the first scan after unhiding checks it.
        coVerify(exactly = 1) { betaChecker.checkBatchDetailed(listOf("com.example.hidden"), any(), any(), any()) }
        assertEquals("OPEN", stored.getValue("com.example.hidden").status)
    }

    // ------------------------------------------------- chunked persistence of long scans

    /**
     * A few hundred paced requests outlast WorkManager's 10-minute limit. With a single write at
     * the end, the stopped worker saved nothing and every later run started over and died too.
     */
    @Test
    fun `a scan stopped after its first chunk keeps that chunk`() = runTest {
        val stored = storeRows()
        coEvery { appRepository.getInstalledUserApps() } returns (1..3).map { InstalledApp("com.example.app$it", "App $it") }
        val secondChunkRunning = CompletableDeferred<Unit>()
        coEvery { betaChecker.checkBatchDetailed(any(), any(), any(), any()) } coAnswers {
            deliver(mapOf("com.example.app1" to BetaInfo(BetaStatus.OPEN)))
            secondChunkRunning.complete(Unit)
            awaitCancellation()
        }

        val scan = async { repository.syncAll() }
        secondChunkRunning.await()
        scan.cancelAndJoin()

        assertEquals(setOf("com.example.app1"), stored.keys)
        assertEquals("OPEN", stored.getValue("com.example.app1").status)
        // Chunked well below the size of a scan that could outlast the worker.
        coVerify { betaChecker.checkBatchDetailed(any(), match { it in 1..50 }, any(), any()) }
    }

    @Test
    fun `opening counts add up across chunks`() = runTest {
        val stored = storeRows(
            entity("com.example.full", "FULL", checkedAt = 0L),
            entity("com.example.none", "NONE", checkedAt = 0L),
        )
        coEvery { appRepository.getInstalledUserApps() } returns listOf("com.example.full", "com.example.new", "com.example.none")
            .map { InstalledApp(it, it) }
        stubScans(
            mapOf("com.example.full" to BetaInfo(BetaStatus.OPEN)),
            mapOf("com.example.new" to BetaInfo(BetaStatus.OPEN), "com.example.none" to BetaInfo(BetaStatus.OPEN)),
            chunked = true,
        )

        assertEquals(SyncResult(newOpenCount = 3, slotOpenedCount = 2), repository.syncAll())
        assertEquals(setOf("OPEN"), stored.values.map { it.status }.toSet())
    }

    @Test
    fun `a later chunk cannot overwrite an enrollment verified between chunks`() = runTest {
        val stored = storeRows(
            entity("com.example.first", "NONE", checkedAt = 0L),
            entity("com.example.second", "OPEN", checkedAt = 0L),
        )
        coEvery { betaDao.getByPackage(any()) } coAnswers { stored[firstArg()] }
        coEvery { wishlistDao.getByPackage(any()) } returns null
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.first", "First"),
            InstalledApp("com.example.second", "Second"),
        )
        coEvery { betaChecker.checkBatchDetailed(any(), any(), any(), any()) } coAnswers {
            deliver(mapOf("com.example.first" to BetaInfo(BetaStatus.OPEN)))
            repository.recordEnrollmentStatus("com.example.second", BetaStatus.ENROLLED)
            // Requested before the enrollment landed, so it still reports the beta as open.
            deliver(mapOf("com.example.second" to BetaInfo(BetaStatus.OPEN)))
        }

        assertEquals(SyncResult(newOpenCount = 1, slotOpenedCount = 1), repository.syncAll())

        assertEquals("OPEN", stored.getValue("com.example.first").status)
        assertEquals("ENROLLED", stored.getValue("com.example.second").status)
    }

    private fun entity(packageName: String, status: String, checkedAt: Long = System.currentTimeMillis(), versionCode: Long? = null) =
        BetaStatusEntity(
            packageName = packageName,
            appName = packageName,
            status = status,
            checkedAt = checkedAt,
            versionCode = versionCode,
        )

    /** Backs getAll/upsertAll with a map, so each chunk's transaction reads what earlier ones wrote. */
    private fun storeRows(vararg rows: BetaStatusEntity): MutableMap<String, BetaStatusEntity> {
        val stored = rows.associateByTo(mutableMapOf()) { it.packageName }
        coEvery { betaDao.getAll() } coAnswers { stored.values.toList() }
        coEvery { betaDao.upsertAll(any()) } answers {
            firstArg<List<BetaStatusEntity>>().forEach { stored[it.packageName] = it }
        }
        return stored
    }

    /**
     * Stubs the installed-app check. By default each syncAll call delivers the next of [scans] as
     * its only chunk, the last one repeating; with [chunked], one call delivers every scan in turn.
     */
    private fun stubScans(vararg scans: Map<String, BetaInfo>, chunked: Boolean = false) {
        val remaining = ArrayDeque(scans.asList())
        coEvery { betaChecker.checkBatchDetailed(any(), any(), any(), any()) } coAnswers {
            if (chunked) {
                scans.forEach { deliver(it) }
            } else {
                deliver(if (remaining.size > 1) remaining.removeFirst() else remaining.first())
            }
        }
    }

    /** Hands [chunk] to the onChunk callback the stubbed checkBatchDetailed was called with. */
    private suspend fun MockKAnswerScope<*, *>.deliver(chunk: Map<String, BetaInfo>) {
        arg<suspend (Map<String, BetaInfo>) -> Unit>(3).invoke(chunk)
    }

    // ------------------------------------------------------- wishlist re-open (ADR-0012)

    @Test
    fun `leaving OPEN clears notifiedAt so a re-opened slot is announced again`() = runTest {
        // BetaSyncWorker finds wishlist openings with `currentStatus = OPEN AND notifiedAt IS
        // NULL`. Carrying the stamp forward unconditionally meant an OPEN -> FULL -> OPEN item was
        // announced once and then silently never again. This is the invariant that let
        // AutoEnrollWorker (which diffed statuses instead) be deleted.
        val stamped = WishlistEntity(
            packageName = "com.wish",
            appName = "Wish",
            addedAt = 1,
            lastCheckedAt = null,
            currentStatus = "OPEN",
            notifiedAt = 999L,
        )
        coEvery { wishlistDao.getAll() } returns listOf(stamped)
        coEvery { betaChecker.checkBatch(any(), any()) } returns mapOf("com.wish" to BetaStatus.FULL)
        val saved = mutableListOf<WishlistEntity>()
        coEvery { wishlistDao.upsert(capture(saved)) } just Runs

        repository.syncWishlist()

        assertNull(saved.single().notifiedAt)
    }

    @Test
    fun `staying OPEN keeps notifiedAt so the same opening is not announced twice`() = runTest {
        val stamped = WishlistEntity(
            packageName = "com.wish",
            appName = "Wish",
            addedAt = 1,
            lastCheckedAt = null,
            currentStatus = "OPEN",
            notifiedAt = 999L,
        )
        coEvery { wishlistDao.getAll() } returns listOf(stamped)
        coEvery { betaChecker.checkBatch(any(), any()) } returns mapOf("com.wish" to BetaStatus.OPEN)
        val saved = mutableListOf<WishlistEntity>()
        coEvery { wishlistDao.upsert(capture(saved)) } just Runs

        repository.syncWishlist()

        assertEquals(999L, saved.single().notifiedAt)
    }

    @Test
    fun `wishlist sync does not restore an item removed during the check`() = runTest {
        val original = WishlistEntity(packageName = "com.wish", addedAt = 1)
        coEvery { wishlistDao.getAll() } returnsMany listOf(listOf(original), emptyList())
        coEvery { betaChecker.checkBatch(any(), any()) } returns mapOf("com.wish" to BetaStatus.OPEN)

        assertEquals(0, repository.syncWishlist())

        coVerify(exactly = 0) { wishlistDao.upsert(any()) }
    }

    @Test
    fun `wishlist sync preserves a name and notification changed during the check`() = runTest {
        val original = WishlistEntity(
            packageName = "com.wish",
            addedAt = 1,
            currentStatus = "OPEN",
        )
        val fresh = original.copy(appName = "New name", notifiedAt = 123L)
        coEvery { wishlistDao.getAll() } returnsMany listOf(listOf(original), listOf(fresh))
        coEvery { betaChecker.checkBatch(any(), any()) } returns mapOf("com.wish" to BetaStatus.OPEN)
        coEvery { wishlistDao.upsert(any()) } just Runs

        repository.syncWishlist()

        coVerify {
            wishlistDao.upsert(match { it.appName == "New name" && it.notifiedAt == 123L })
        }
    }

    @Test
    fun `recheck persists a status that changed on play`() = runTest {
        coEvery { betaDao.getByPackage("com.a") } returns entity("com.a", "OPEN")
        coEvery { wishlistDao.getByPackage("com.a") } returns null
        coEvery { betaChecker.checkBeta("com.a") } returns BetaStatus.ENROLLED

        assertEquals(BetaStatus.ENROLLED, repository.recheck("com.a"))

        coVerify { betaDao.upsertAll(match { it.single().status == "ENROLLED" }) }
    }

    @Test
    fun `recheck leaves an unchanged row and its opening marker alone`() = runTest {
        coEvery { betaDao.getByPackage("com.a") } returns entity("com.a", "OPEN").copy(previousStatus = "FULL")
        coEvery { wishlistDao.getByPackage("com.a") } returns null
        coEvery { betaChecker.checkBeta("com.a") } returns BetaStatus.OPEN

        assertNull(repository.recheck("com.a"))

        coVerify(exactly = 0) { betaDao.upsertAll(any()) }
    }

    @Test
    fun `recheck never replaces a known status with unknown`() = runTest {
        coEvery { betaChecker.checkBeta("com.a") } returns BetaStatus.UNKNOWN

        assertNull(repository.recheck("com.a"))

        coVerify(exactly = 0) { betaDao.upsertAll(any()) }
    }
}
