package com.betamuncher.app.data.local.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
            ),
        )

        val slots = dao.getSlotOpenedBetas().map { it.packageName }.toSet()

        assertEquals(setOf("a.full", "b.none"), slots)
    }

    @Test
    fun `getUnnotifiedOpenBetas returns only OPEN with null notifiedAt`() = runTest {
        dao.upsertAll(
            listOf(
                entity("a.open", status = "OPEN"),
                entity("b.opennotified", status = "OPEN", notifiedAt = 123L),
                entity("c.full", status = "FULL"),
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
    fun `setHidden hides then getAllVisible drops it`() = runTest {
        dao.upsertAll(listOf(entity("a.pkg", status = "OPEN")))

        dao.setHidden("a.pkg", true)

        assertEquals(emptySet<String>(), dao.getAllVisible().map { it.packageName }.toSet())
    }
}
