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
import io.mockk.MockKAnswerScope
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BetaRepositoryWatchlistTest {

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
        coEvery { betaDao.getAllVisible() } returns emptyList()
        coEvery { wishlistDao.getAll() } returns emptyList()
        coEvery { wishlistDao.getByPackage(any()) } returns null
        coEvery { wishlistDao.remove(any()) } just Runs

        repository = BetaRepository(betaDao, betaVersionDao, wishlistDao, betaChecker, appRepository, db)
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    @Test
    fun `a watched scan checks only watchlist betas that wait for a slot and are due`() = runTest {
        val now = System.currentTimeMillis()
        val due = now - 45 * 60 * 1000L
        val rows = arrayOf(
            entity("com.example.due", "FULL", due),
            entity("com.example.unreadable", "UNKNOWN", now),
            entity("com.example.fresh", "FULL", now),
            entity("com.example.open", "OPEN", 0L),
            entity("com.example.unwatched", "FULL", 0L),
        )
        storeRows(*rows)
        coEvery { betaDao.getAllVisible() } returns rows.toList()
        // Installed apps carry no status of their own here; the last three are not installed.
        coEvery { wishlistDao.getAll() } returns
            rows.map { wish(it.packageName) }.filterNot { it.packageName == "com.example.unwatched" } +
            wish("com.wish.due", "FULL", due) + wish("com.wish.fresh", "FULL", now) + wish("com.wish.open", "OPEN", 0L)
        coEvery { appRepository.getInstalledUserApps() } returns
            rows.map { InstalledApp(it.packageName, it.appName) } + InstalledApp("com.example.new", "New")
        stubScans(emptyMap())
        coEvery { betaChecker.checkBatch(any(), any()) } returns emptyMap()

        repository.syncWatched()

        coVerify(exactly = 1) {
            betaChecker.checkBatchDetailed(listOf("com.example.due", "com.example.unreadable"), any(), any(), any())
        }
        coVerify(exactly = 1) { betaChecker.checkBatch(listOf("com.wish.due"), any()) }
    }

    @Test
    fun `an opening keeps an installed app on the watchlist, joining takes it off`() = runTest {
        val stored = storeRows(entity("com.example.a", "FULL", checkedAt = 0L))
        coEvery { wishlistDao.getAll() } returns listOf(wish("com.example.a"))
        coEvery { appRepository.getInstalledUserApps() } returns listOf(InstalledApp("com.example.a", "App A"))
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.OPEN)))

        assertEquals(SyncResult(newOpenCount = 1, slotOpenedCount = 1), repository.syncAll())

        val opened = stored.getValue("com.example.a")
        assertEquals("FULL", opened.previousStatus)
        // The slot can close again before the user joins.
        coVerify(exactly = 0) { wishlistDao.remove(any()) }

        // Joined on the Play page, so only a later scan finds out.
        stored["com.example.a"] = opened.copy(checkedAt = 0L)
        stubScans(mapOf("com.example.a" to BetaInfo(BetaStatus.ENROLLED)))
        repository.syncAll()

        coVerify(exactly = 1) { wishlistDao.remove("com.example.a") }
    }

    @Test
    fun `joining removes an uninstalled app, but one added while enrolled stays listed`() = runTest {
        coEvery { wishlistDao.getAll() } returns listOf(wish("com.joined", "OPEN", 0L), wish("com.added"))
        coEvery { wishlistDao.upsert(any()) } just Runs
        coEvery { betaChecker.checkBatch(any(), any()) } returns
            mapOf("com.joined" to BetaStatus.ENROLLED, "com.added" to BetaStatus.ENROLLED)

        repository.syncWishlist()

        coVerify(exactly = 1) { wishlistDao.remove(any()) }
        coVerify(exactly = 1) { wishlistDao.remove("com.joined") }
        coVerify(exactly = 1) { wishlistDao.upsert(match { it.packageName == "com.added" && it.currentStatus == "ENROLLED" }) }
    }

    @Test
    fun `watching an app keeps its name and does not reset an existing entry`() = runTest {
        coEvery { betaDao.getByPackage("com.example.a") } returns entity("com.example.a", "FULL").copy(appName = "App A")
        coEvery { wishlistDao.getByPackage("com.example.a") } returnsMany listOf(null, wish("com.example.a"))
        coEvery { wishlistDao.upsert(any()) } just Runs

        repository.setWatched("com.example.a", true)
        repository.setWatched("com.example.a", true)
        repository.setWatched("com.example.a", false)

        coVerify(exactly = 1) { wishlistDao.upsert(any()) }
        coVerify(exactly = 1) { wishlistDao.upsert(match { it.appName == "App A" }) }
        coVerify(exactly = 1) { wishlistDao.remove("com.example.a") }
    }

    @Test
    fun `looking at a full beta on play keeps it on the watchlist`() = runTest {
        // Installed: the entry has no status of its own, which must not read as a change.
        coEvery { betaDao.getByPackage("com.example.a") } returns entity("com.example.a", "FULL")
        coEvery { wishlistDao.getByPackage("com.example.a") } returns wish("com.example.a")
        coEvery { betaChecker.checkBeta("com.example.a") } returns BetaStatus.FULL
        assertNull(repository.recheck("com.example.a"))
        coVerify(exactly = 0) { betaDao.upsertAll(any()) }

        // A slot opened meanwhile, and the user did not take it.
        coEvery { wishlistDao.upsert(any()) } just Runs
        coEvery { betaChecker.checkBeta("com.example.a") } returns BetaStatus.OPEN
        assertEquals(BetaStatus.OPEN, repository.recheck("com.example.a"))
        coVerify(exactly = 0) { wishlistDao.remove(any()) }

        coEvery { betaChecker.checkBeta("com.example.a") } returns BetaStatus.ENROLLED
        assertEquals(BetaStatus.ENROLLED, repository.recheck("com.example.a"))
        coVerify(exactly = 1) { wishlistDao.remove("com.example.a") }
    }

    @Test
    fun `a verified leave clears the watch even after a scan already wrote open`() = runTest {
        coEvery { betaDao.getByPackage("com.a") } returns entity("com.a", "OPEN")
        coEvery { wishlistDao.getByPackage("com.a") } returns wish("com.a")

        repository.recordEnrollmentStatus("com.a", BetaStatus.OPEN)

        coVerify { wishlistDao.remove("com.a") }
    }

    @Test
    fun `first observation of enrolled on return from Play preserves the watch`() = runTest {
        coEvery { betaChecker.checkBeta("com.a") } returns BetaStatus.ENROLLED
        coEvery { betaDao.getByPackage("com.a") } returns null
        coEvery { wishlistDao.getByPackage("com.a") } returns wish("com.a")
        coEvery { wishlistDao.upsert(any()) } just Runs

        repository.recheck("com.a")

        coVerify { wishlistDao.upsert(match { it.currentStatus == "ENROLLED" }) }
        coVerify(exactly = 0) { wishlistDao.remove(any()) }
    }

    @Test
    fun `newly installed watch uses installed batch and throttling stops the second phase`() = runTest {
        storeRows()
        coEvery { appRepository.getInstalledUserApps() } returns listOf(InstalledApp("com.a", "A"))
        coEvery { wishlistDao.getAll() } returns listOf(wish("com.a"), wish("com.b"))
        coEvery { betaChecker.checkBatchDetailed(listOf("com.a"), any(), any(), any()) } returns true

        repository.syncWatched()

        coVerify { betaChecker.checkBatchDetailed(listOf("com.a"), any(), any(), any()) }
        coVerify(exactly = 0) { betaChecker.checkBatch(any(), any()) }
    }

    private fun wish(packageName: String, status: String? = null, checkedAt: Long? = null) =
        WishlistEntity(packageName = packageName, addedAt = 1, currentStatus = status, lastCheckedAt = checkedAt)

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
                false
            } else {
                deliver(if (remaining.size > 1) remaining.removeFirst() else remaining.first())
            }
        }
    }

    /** Hands [chunk] to the onChunk callback the stubbed checkBatchDetailed was called with. */
    private suspend fun MockKAnswerScope<*, *>.deliver(chunk: Map<String, BetaInfo>): Boolean {
        arg<suspend (Map<String, BetaInfo>) -> Unit>(3).invoke(chunk)
        return false
    }
}
