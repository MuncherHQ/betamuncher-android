package com.betamuncher.app.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Exercises [MIGRATION_1_2] and [MIGRATION_2_3] directly against a hand-built v1 database.
 * This does not rely on exported schema JSONs (schemas 1 and 2 were never committed); it
 * verifies the migration SQL runs cleanly, adds the expected columns/tables, and preserves data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseMigrationTest {

    private var db: SupportSQLiteDatabase? = null

    @After
    fun tearDown() {
        db?.close()
    }

    @Test
    fun `migrate 1 to 3 preserves rows and adds all columns and tables`() {
        val database = openV1Database().also { db = it }

        // Seed a v1 row.
        database.execSQL(
            "INSERT INTO beta_status (packageName, appName, status, checkedAt, notifiedAt) " +
                "VALUES ('com.x', 'X', 'OPEN', 100, NULL)",
        )

        MIGRATION_1_2.migrate(database)
        MIGRATION_2_3.migrate(database)

        // Row survived and the columns added across both migrations are queryable with defaults.
        database.query(
            "SELECT packageName, isHidden, previousStatus, slotOpenedNotifiedAt, " +
                "currentVersion, versionCode FROM beta_status",
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("com.x", c.getString(0))
            assertEquals(0, c.getInt(1)) // isHidden NOT NULL DEFAULT 0
        }

        assertTrue("wishlist table should exist", tableExists(database, "wishlist"))
        assertTrue("beta_versions table should exist", tableExists(database, "beta_versions"))
    }

    private fun openV1Database(): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE beta_status (
                        packageName TEXT NOT NULL PRIMARY KEY,
                        appName TEXT NOT NULL,
                        status TEXT NOT NULL,
                        checkedAt INTEGER NOT NULL,
                        notifiedAt INTEGER
                    )
                    """.trimIndent(),
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null) // in-memory
            .callback(callback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    private fun tableExists(db: SupportSQLiteDatabase, name: String): Boolean =
        db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$name'").use { it.moveToFirst() }
}
