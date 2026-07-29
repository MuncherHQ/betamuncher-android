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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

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

    @Test
    fun `syncAll counts new open betas when package has no prior record`() = runTest {
        coEvery { appRepository.getInstalledUserApps() } returns listOf(
            InstalledApp("com.example.a", "App A"),
        )
        // Empty DB — package is new, will be checked
        coEvery { betaDao.getAll() } returns emptyList()
        coEvery { betaChecker.checkBatchDetailed(any(), any()) } returns mapOf(
            "com.example.a" to BetaInfo(BetaStatus.OPEN),
        )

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
        coEvery { betaChecker.checkBatchDetailed(any(), any()) } returns mapOf(
            "com.example.a" to BetaInfo(BetaStatus.OPEN),
        )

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
        coEvery { betaChecker.checkBatchDetailed(any(), any()) } returns mapOf(
            "com.example.a" to BetaInfo(BetaStatus.OPEN),
        )

        val result = repository.syncAll()

        assertEquals(1, result.newOpenCount)
        assertEquals(0, result.slotOpenedCount)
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
        coEvery { betaChecker.checkBatchDetailed(any(), any()) } returns mapOf(
            "com.example.a" to BetaInfo(BetaStatus.NONE),
        )

        repository.syncAll()

        coVerify(exactly = 1) { betaChecker.checkBatchDetailed(any(), any()) }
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
        coVerify(exactly = 0) { betaChecker.checkBatchDetailed(any(), any()) }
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
        coEvery { betaChecker.checkBatchDetailed(any(), any()) } returns mapOf(
            "com.example.a" to BetaInfo(BetaStatus.OPEN, version = "2.0", versionCode = 20L),
        )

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
        coEvery { betaChecker.checkBatchDetailed(any(), any()) } returns mapOf(
            "com.example.a" to BetaInfo(BetaStatus.OPEN, version = "1.0", versionCode = vc),
        )

        repository.syncAll()

        coVerify(exactly = 0) { betaVersionDao.insertAll(any()) }
    }

    @Test
    fun `syncAll returns 0 counts when concurrent sync already running`() = runTest {
        val field = BetaRepository::class.java.getDeclaredField("syncMutex")
        field.isAccessible = true
        val mutex = field.get(repository) as kotlinx.coroutines.sync.Mutex
        mutex.lock()

        try {
            val result = repository.syncAll()
            assertEquals(SyncResult(0, 0), result)
            coVerify(exactly = 0) { appRepository.getInstalledUserApps() }
        } finally {
            mutex.unlock()
        }
    }

    private fun entity(
        packageName: String,
        status: String,
        checkedAt: Long = System.currentTimeMillis(),
        versionCode: Long? = null,
    ) = BetaStatusEntity(
        packageName = packageName,
        appName = packageName,
        status = status,
        checkedAt = checkedAt,
        versionCode = versionCode,
    )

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
}
