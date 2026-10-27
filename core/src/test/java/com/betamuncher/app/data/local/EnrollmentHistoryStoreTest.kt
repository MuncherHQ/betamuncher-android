package com.betamuncher.app.data.local

import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.content.Context

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EnrollmentHistoryStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun store() = EnrollmentHistoryStore(context)

    @Test
    fun `records survive a new store instance`() = runTest {
        store().record("com.a", "App A", EnrollmentStatus.ENROLLED)

        // A fresh instance re-reads from disk, which is what the history screen gets after the
        // process is killed.
        val reloaded = store().history.first()

        assertEquals(1, reloaded.size)
        assertEquals("com.a", reloaded.single().packageName)
        assertEquals("App A", reloaded.single().appName)
        assertEquals(EnrollmentStatus.ENROLLED, reloaded.single().status)
    }

    @Test
    fun `manual and automatic records keep their source across a reload`() = runTest {
        store().record("com.auto", "Auto", EnrollmentStatus.ENROLLED, EnrollmentSource.AUTOMATIC)
        store().record("com.manual", "Manual", EnrollmentStatus.LEFT, EnrollmentSource.MANUAL)

        val reloaded = store().history.first().associateBy { it.packageName }

        assertEquals(EnrollmentSource.AUTOMATIC, reloaded.getValue("com.auto").source)
        assertEquals(EnrollmentSource.MANUAL, reloaded.getValue("com.manual").source)
        assertEquals(EnrollmentStatus.LEFT, reloaded.getValue("com.manual").status)
    }

    @Test
    fun `records saved before sources were tracked load as automatic`() = runTest {
        // Auto-enroll was the only writer then, so the default is accurate rather than a guess.
        writeBlob("""[{"packageName": "com.a", "appName": "App A", "enrolledAt": 1, "status": "ENROLLED"}]""")

        assertEquals(EnrollmentSource.AUTOMATIC, store().history.first().single().source)
    }

    @Test
    fun `newest record comes first`() = runTest {
        val store = store()
        store.record("com.a", "App A", EnrollmentStatus.ENROLLED)
        store.record("com.b", "App B", EnrollmentStatus.ENROLLED)

        assertEquals(listOf("com.b", "com.a"), store.history.first().map { it.packageName })
    }

    @Test
    fun `history is capped so it cannot grow without bound`() = runTest {
        val store = store()
        repeat(60) { index -> store.record("com.pkg$index", "App $index", EnrollmentStatus.ENROLLED) }

        val history = store.history.first()

        assertEquals(50, history.size)
        // The cap drops the oldest, not the newest.
        assertEquals("com.pkg59", history.first().packageName)
    }

    @Test
    fun `a corrupt blob yields an empty history rather than throwing`() = runTest {
        context.getSharedPreferences("enrollment_history", Context.MODE_PRIVATE)
            .edit()
            .putString("records", "{not json")
            .commit()

        assertEquals(emptyList<Any>(), store().history.first())
    }

    @Test
    fun `an unreadable record is skipped without dropping the rest of the log`() = runTest {
        writeBlob(
            """
            [
              {"packageName": "com.old", "appName": "Old", "enrolledAt": 1, "status": "EXPIRED"},
              {"packageName": "com.partial", "appName": "Partial", "status": "ENROLLED"},
              "not a record",
              {"packageName": "com.a", "appName": "App A", "enrolledAt": 2, "status": "ENROLLED"}
            ]
            """.trimIndent(),
        )

        val history = store().history.first()

        assertEquals(listOf("com.a"), history.map { it.packageName })
    }

    private fun writeBlob(json: String) {
        context.getSharedPreferences("enrollment_history", Context.MODE_PRIVATE)
            .edit()
            .putString("records", json)
            .commit()
    }
}
