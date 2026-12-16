package com.betamuncher.app.data.local.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BetaDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: BetaDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.betaDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(
        pkg: String,
        status: String,
        previousStatus: String? = null,
        notifiedAt: Long? = null,
        slotOpenedNotifiedAt: Long? = null,
        isHidden: Boolean = false,
    ) = BetaStatusEntity(
        packageName = pkg,
        appName = pkg,
        status = status,
        checkedAt = 0L,
        notifiedAt = notifiedAt,
        previousStatus = previousStatus,
        slotOpenedNotifiedAt = slotOpenedNotifiedAt,
        isHidden = isHidden,
    )

    @Test
    fun `getSlotOpenedBetas returns only OPEN transitions from FULL or NONE that are unnotified`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.full", status = "OPEN", previousStatus = "FULL"),
                entity("b.none", status = "OPEN", previousStatus = "NONE"),
                entity("c.wasopen", status = "OPEN", previousStatus = "OPEN"),
                entity("d.notified", status = "OPEN", previousStatus = "FULL", slotOpenedNotifiedAt = 123L),
                entity("e.stillfull", status = "FULL", previousStatus = "NONE"),
                entity("f.hidden", status = "OPEN", previousStatus = "FULL", isHidden = true),
            ),
        )

        val slots = dao.getSlotOpenedBetas().map { it.packageName }.toSet()

        assertEquals(setOf("a.full", "b.none"), slots)
    }

    @Test
    fun `auto-enrollment includes announced slots and excludes hidden closed new or manually left apps`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.full", status = "OPEN", previousStatus = "FULL", slotOpenedNotifiedAt = 123L),
                entity("b.none", status = "OPEN", previousStatus = "NONE"),
                entity("c.new", status = "OPEN"),
                entity("d.left", status = "OPEN", previousStatus = "ENROLLED"),
                entity("e.full", status = "FULL", previousStatus = "NONE"),
                entity("f.hidden", status = "OPEN", previousStatus = "FULL", isHidden = true),
                entity("g.enrolled", status = "ENROLLED", previousStatus = "FULL"),
            ),
        )

        assertEquals(setOf("a.full", "b.none"), dao.getAutoEnrollCandidates().map { it.packageName }.toSet())
        assertEquals(setOf("b.none"), dao.getSlotOpenedBetas().map { it.packageName }.toSet())
    }

    @Test
    fun `the watchlist makes any visible open app an auto-enroll candidate, and lists it once`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.watched", status = "OPEN").copy(appName = "A", checkedAt = 5L),
                entity("b.unwatched", status = "OPEN"),
                entity("c.hidden", status = "OPEN", isHidden = true),
            ),
        )
        val wishlist = db.wishlistDao()
        wishlist.upsert(WishlistEntity(packageName = "a.watched", addedAt = 3, currentStatus = "OPEN"))
        wishlist.upsert(WishlistEntity(packageName = "c.hidden", addedAt = 2, currentStatus = "FULL"))
        wishlist.upsert(WishlistEntity(packageName = "d.uninstalled", appName = "D", addedAt = 1, currentStatus = "OPEN"))

        assertEquals(listOf("a.watched"), dao.getAutoEnrollCandidates().map { it.packageName })
        assertEquals(listOf("d.uninstalled"), wishlist.getAutoEnrollCandidates().map { it.packageName })
        assertEquals(listOf("d.uninstalled"), wishlist.getUnnotifiedOpenWishlist().map { it.packageName })
        // The screen shows an installed app's scanned name and status, anything else's own.
        assertEquals(
            listOf(Triple("a.watched", "A", "OPEN"), Triple("c.hidden", null, "FULL"), Triple("d.uninstalled", "D", "OPEN")),
            wishlist.getAllFlow().first().map { Triple(it.packageName, it.appName, it.currentStatus) },
        )
    }

    @Test
    fun `getUnnotifiedOpenBetas returns only OPEN with null notifiedAt`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.open", status = "OPEN"),
                entity("b.opennotified", status = "OPEN", notifiedAt = 123L),
                entity("c.full", status = "FULL"),
                entity("d.hidden", status = "OPEN", isHidden = true),
            ),
        )

        val unnotified = dao.getUnnotifiedOpenBetas().map { it.packageName }.toSet()

        assertEquals(setOf("a.open"), unnotified)
    }

    @Test
    fun `getAllVisible excludes hidden apps`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.visible", status = "OPEN", isHidden = false),
                entity("b.hidden", status = "OPEN", isHidden = true),
            ),
        )

        val visible = dao.getAllVisible().map { it.packageName }.toSet()

        assertEquals(setOf("a.visible"), visible)
    }

    @Test
    fun `markSlotOpenedNotified stamps only the given packages so they drop out of getSlotOpenedBetas`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.full", status = "OPEN", previousStatus = "FULL"),
                entity("b.none", status = "OPEN", previousStatus = "NONE"),
            ),
        )

        dao.markSlotOpenedNotified(listOf("a.full"), time = 999L)

        assertEquals(setOf("b.none"), dao.getSlotOpenedBetas().map { it.packageName }.toSet())
    }

    @Test
    fun `notification stamps skip rows enrolled closed or hidden since the opening was read`() = runTest {
        val packages = listOf("a.enrolled", "b.full", "c.hidden", "d.open")
        dao.upsertAll(
            listOf(
                entity("a.enrolled", status = "ENROLLED"),
                entity("b.full", status = "FULL"),
                entity("c.hidden", status = "OPEN", isHidden = true),
                entity("d.open", status = "OPEN"),
            ),
        )

        dao.markNotified(packages, time = 999L)
        dao.markSlotOpenedNotified(packages, time = 999L)

        packages.take(3).forEach { pkg ->
            assertNull(dao.getByPackage(pkg)!!.notifiedAt)
            assertNull(dao.getByPackage(pkg)!!.slotOpenedNotifiedAt)
        }
        assertEquals(999L, dao.getByPackage("d.open")!!.notifiedAt)
        assertEquals(999L, dao.getByPackage("d.open")!!.slotOpenedNotifiedAt)
    }

    /**
     * Guards the crowdsource upload contract in SECURITY.md: only records that carry an actual
     * beta program leave the device. A regression here would ship the user's installed-app
     * inventory to the backend alongside a stable device id.
     */
    @Test
    fun `getVisibleWithBetas returns only beta-bearing non-hidden records`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.open", status = "OPEN"),
                entity("b.enrolled", status = "ENROLLED"),
                entity("c.full", status = "FULL"),
                entity("d.none", status = "NONE"),
                entity("e.unknown", status = "UNKNOWN"),
                entity("f.openhidden", status = "OPEN", isHidden = true),
                entity("g.nonehidden", status = "NONE", isHidden = true),
            ),
        )

        val uploadable = dao.getVisibleWithBetas().map { it.packageName }.toSet()

        assertEquals(setOf("a.open", "b.enrolled", "c.full"), uploadable)
    }

    @Test
    fun `getAllVisible is wider than getVisibleWithBetas and must not feed the uploader`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.open", status = "OPEN"),
                entity("b.none", status = "NONE"),
                entity("c.unknown", status = "UNKNOWN"),
            ),
        )

        assertEquals(
            setOf("a.open", "b.none", "c.unknown"),
            dao.getAllVisible().map { it.packageName }.toSet(),
        )
        assertEquals(setOf("a.open"), dao.getVisibleWithBetas().map { it.packageName }.toSet())
    }

    /**
     * `NOT IN (:currentPackages)` bound one SQLite variable per installed app, and API 26–30 cap a
     * statement at 999, so a device with more apps than that crashed every scan. Both sides exceed
     * the cap here: more apps kept than one statement could bind, and more removed than one
     * delete chunk holds.
     */
    @Test
    fun `removeUninstalled handles more packages than SQLite binds in one statement`() = runTest {
        val installed = (1..1_200).map { "com.installed.app$it" }
        val uninstalled = (1..1_100).map { "com.removed.app$it" }
        dao.upsertAll((installed + uninstalled).map { entity(it, status = "NONE") })

        dao.removeUninstalled(installed)

        assertEquals(installed.toSet(), dao.getAllPackageNames().toSet())
    }

    @Test
    fun `removeUninstalled keeps every row when PackageManager returned nothing`() = runTest {
        dao.upsertAll(listOf(entity("a.pkg", status = "OPEN"), entity("b.pkg", status = "NONE")))

        dao.removeUninstalled(emptyList())

        assertEquals(setOf("a.pkg", "b.pkg"), dao.getAllPackageNames().toSet())
    }

    @Test
    fun `setHidden hides then getAllVisible drops it`() = runTest {
        dao.upsertAll(listOf(entity("a.pkg", status = "OPEN")))

        dao.setHidden("a.pkg", true)

        assertEquals(emptySet<String>(), dao.getAllVisible().map { it.packageName }.toSet())
    }
}
