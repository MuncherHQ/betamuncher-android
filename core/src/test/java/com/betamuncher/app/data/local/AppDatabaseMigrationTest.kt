package com.betamuncher.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Migrations here are unrecoverable if they are wrong: `AppDatabase` is built without
 * `fallbackToDestructiveMigration`, so a schema that does not match what Room expects is a hard
 * crash on every launch for every upgrading user, with no self-heal path.
 *
 * Three things therefore have to be pinned, and each needs a different kind of test:
 *
 * 1. **Data survives.** Every column that existed at the old version still holds its old value
 *    afterwards — not just the one or two that are convenient to assert.
 * 2. **Each hop works on its own.** A user on v2 runs only `MIGRATION_2_3`; a 1→3 test would
 *    happily hide a 2→3 bug behind whatever 1→2 already did.
 * 3. **Room accepts the result.** Executing the migration SQL by hand only proves the SQL parses.
 *    The crash-on-launch failure mode comes from Room's own `TableInfo`/identity-hash validation,
 *    and that only runs when the migrated file is opened *through Room*. The tests below therefore
 *    finish by opening the real [AppDatabase] over the migrated file and querying it.
 *
 * The starting databases are not hand-written DDL: they are created from the checked-in schema
 * exports (`core/schemas/.../1.json`, `2.json`), so the fixtures cannot silently drift from the
 * schema history the project claims to have.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseMigrationTest {

    private lateinit var context: Context
    private val openHelpers = mutableListOf<SupportSQLiteOpenHelper>()
    private var roomDb: AppDatabase? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        roomDb?.close()
        openHelpers.forEach { it.close() }
        context.deleteDatabase(DB_NAME)
    }

    // ---------------------------------------------------------------- 1 -> 2

    @Test
    fun `migrate 1 to 2 preserves every v1 column value`() {
        val db = createDatabaseAtVersion(1)
        db.execSQL(
            "INSERT INTO beta_status (packageName, appName, status, checkedAt, notifiedAt) " +
                "VALUES ('com.x', 'App X', 'OPEN', 1234, 5678)",
        )

        MIGRATION_1_2.migrate(db)

        db.query(
            "SELECT packageName, appName, status, checkedAt, notifiedAt, " +
                "previousStatus, slotOpenedNotifiedAt, isHidden FROM beta_status",
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("com.x", c.getString(0))
            assertEquals("App X", c.getString(1))
            assertEquals("OPEN", c.getString(2))
            assertEquals(1234L, c.getLong(3))
            assertEquals(5678L, c.getLong(4))
            // New nullable columns start empty; isHidden is NOT NULL DEFAULT 0.
            assertTrue(c.isNull(5))
            assertTrue(c.isNull(6))
            assertEquals(0, c.getInt(7))
            assertEquals(1, c.count)
        }
        assertTrue("wishlist table should exist after 1->2", tableExists(db, "wishlist"))
    }

    @Test
    fun `migrate 1 to 2 preserves a row whose nullable columns are null`() {
        val db = createDatabaseAtVersion(1)
        db.execSQL(
            "INSERT INTO beta_status (packageName, appName, status, checkedAt, notifiedAt) " +
                "VALUES ('com.y', 'App Y', 'NONE', 9, NULL)",
        )

        MIGRATION_1_2.migrate(db)

        db.query("SELECT notifiedAt FROM beta_status WHERE packageName = 'com.y'").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue("notifiedAt should stay NULL", c.isNull(0))
        }
    }

    // ---------------------------------------------------------------- 2 -> 3

    @Test
    fun `migrate 2 to 3 in isolation preserves beta_status and wishlist rows`() {
        // A user upgrading from v2 runs only this migration — it has to stand on its own.
        val db = createDatabaseAtVersion(2)
        db.execSQL(
            "INSERT INTO beta_status " +
                "(packageName, appName, status, checkedAt, notifiedAt, previousStatus, " +
                "slotOpenedNotifiedAt, isHidden) " +
                "VALUES ('com.x', 'App X', 'OPEN', 1234, 5678, 'FULL', 91011, 1)",
        )
        db.execSQL(
            "INSERT INTO wishlist " +
                "(packageName, appName, addedAt, lastCheckedAt, currentStatus, notifiedAt) " +
                "VALUES ('com.w', 'App W', 42, 43, 'FULL', 44)",
        )

        MIGRATION_2_3.migrate(db)

        db.query(
            "SELECT packageName, appName, status, checkedAt, notifiedAt, previousStatus, " +
                "slotOpenedNotifiedAt, isHidden, currentVersion, versionCode FROM beta_status",
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("com.x", c.getString(0))
            assertEquals("App X", c.getString(1))
            assertEquals("OPEN", c.getString(2))
            assertEquals(1234L, c.getLong(3))
            assertEquals(5678L, c.getLong(4))
            assertEquals("FULL", c.getString(5))
            assertEquals(91011L, c.getLong(6))
            assertEquals(1, c.getInt(7))
            assertTrue(c.isNull(8))
            assertTrue(c.isNull(9))
        }
        db.query("SELECT appName, addedAt, currentStatus FROM wishlist").use { c ->
            assertTrue("wishlist row must survive 2->3", c.moveToFirst())
            assertEquals("App W", c.getString(0))
            assertEquals(42L, c.getLong(1))
            assertEquals("FULL", c.getString(2))
        }

        assertTrue("beta_versions table should exist after 2->3", tableExists(db, "beta_versions"))
        assertTrue(
            "index_beta_versions_packageName should exist after 2->3",
            indexExists(db, "index_beta_versions_packageName"),
        )
    }

    // --------------------------------------------------- Room-validated opens

    @Test
    fun `Room opens a v1 database after running both migrations`() = runTest {
        val seeded = createDatabaseAtVersion(1)
        seeded.execSQL(
            "INSERT INTO beta_status (packageName, appName, status, checkedAt, notifiedAt) " +
                "VALUES ('com.x', 'App X', 'OPEN', 1234, NULL)",
        )
        seeded.close()

        // Room runs the migrations itself and then validates the resulting schema against the
        // v3 entity definitions. A divergence throws here instead of on a user's device.
        val db = openThroughRoom()
        val rows = db.betaDao().getAll()

        assertEquals(1, rows.size)
        assertEquals("com.x", rows[0].packageName)
        assertEquals("App X", rows[0].appName)
        assertEquals("OPEN", rows[0].status)
        assertEquals(1234L, rows[0].checkedAt)
        assertNull(rows[0].notifiedAt)
        assertFalse(rows[0].isHidden)
        assertNull(rows[0].currentVersion)
    }

    @Test
    fun `Room opens a v2 database after running only the 2 to 3 migration`() = runTest {
        val seeded = createDatabaseAtVersion(2)
        seeded.execSQL(
            "INSERT INTO beta_status " +
                "(packageName, appName, status, checkedAt, notifiedAt, previousStatus, " +
                "slotOpenedNotifiedAt, isHidden) " +
                "VALUES ('com.x', 'App X', 'ENROLLED', 7, NULL, 'OPEN', NULL, 0)",
        )
        seeded.close()

        val db = openThroughRoom()
        val rows = db.betaDao().getAll()

        assertEquals(1, rows.size)
        assertEquals("ENROLLED", rows[0].status)
        assertEquals("OPEN", rows[0].previousStatus)
        // The v3 tables must be writable, not merely present.
        db.betaVersionDao().insert(betaVersion("com.x", 1))
        assertEquals(1, db.versionsFor("com.x").size)
    }

    @Test
    fun `beta_versions rows cascade away when their beta_status parent is deleted`() = runTest {
        createDatabaseAtVersion(1).close()
        val db = openThroughRoom()

        db.betaDao().upsertAll(listOf(betaStatus("com.x"), betaStatus("com.other")))
        db.betaVersionDao().insert(betaVersion("com.x", 1))
        db.betaVersionDao().insert(betaVersion("com.x", 2))
        db.betaVersionDao().insert(betaVersion("com.other", 1))
        assertEquals(2, db.versionsFor("com.x").size)

        // removeUninstalled() is how an uninstalled app leaves the DB; its version history has to
        // go with it, otherwise beta_versions grows forever and keeps data for apps the user no
        // longer has. Cascade is declared on the entity — this proves the migrated file has it too.
        db.betaDao().removeUninstalled(listOf("com.other"))

        assertTrue(db.versionsFor("com.x").isEmpty())
        assertEquals(1, db.versionsFor("com.other").size)
    }

    // ------------------------------------------------------------- schema exports

    @Test
    fun `checked-in schema exports cover every migrated version`() {
        // runMigrationsAndValidate() needs 1.json and 2.json to exist; keep them from being lost.
        listOf(1, 2, 3).forEach { version ->
            val json = JSONObject(schemaFile(version).readText()).getJSONObject("database")
            assertEquals(version, json.getInt("version"))
            assertTrue(json.getString("identityHash").isNotBlank())
        }
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Creates a real database file at [version] using the *checked-in schema export* for that
     * version, exactly as `MigrationTestHelper.createDatabase` would. The returned handle is left
     * open for seeding; callers that hand the file to Room must close it first.
     */
    private fun createDatabaseAtVersion(version: Int): SupportSQLiteDatabase {
        val database = JSONObject(schemaFile(version).readText()).getJSONObject("database")
        val statements = mutableListOf<String>()
        val entities = database.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            statements += entity.getString("createSql").replace("\${TABLE_NAME}", table)
            val indices = entity.optJSONArray("indices")
            for (j in 0 until (indices?.length() ?: 0)) {
                statements += indices!!.getJSONObject(j).getString("createSql")
                    .replace("\${TABLE_NAME}", table)
            }
        }
        val setup = database.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) statements += setup.getString(i)

        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)
            override fun onUpgrade(db: SupportSQLiteDatabase, old: Int, new: Int) = Unit
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(DB_NAME)
            .callback(callback)
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        openHelpers += helper
        return helper.writableDatabase
    }

    private fun openThroughRoom(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
            .also { roomDb = it }

    private fun schemaFile(version: Int): File {
        val relative = "schemas/com.betamuncher.app.data.local.AppDatabase/$version.json"
        val candidates = listOf(File(relative), File("core/$relative"), File("../core/$relative"))
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Room schema export for version $version not found. Looked for " +
                    candidates.joinToString { it.absolutePath },
            )
    }

    private suspend fun AppDatabase.versionsFor(pkg: String) =
        betaVersionDao().getVersionHistory(pkg).first()

    private fun tableExists(db: SupportSQLiteDatabase, name: String): Boolean =
        db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$name'")
            .use { it.moveToFirst() }

    private fun indexExists(db: SupportSQLiteDatabase, name: String): Boolean =
        db.query("SELECT name FROM sqlite_master WHERE type='index' AND name='$name'")
            .use { it.moveToFirst() }

    private fun betaStatus(pkg: String) = BetaStatusEntity(
        packageName = pkg,
        appName = pkg,
        status = "OPEN",
        checkedAt = 1L,
    )

    private fun betaVersion(pkg: String, code: Long) = BetaVersionEntity(
        packageName = pkg,
        version = "1.0.$code",
        versionCode = code,
        detectedAt = code,
        changelog = null,
    )

    private companion object {
        const val DB_NAME = "migration-test.db"
    }
}
