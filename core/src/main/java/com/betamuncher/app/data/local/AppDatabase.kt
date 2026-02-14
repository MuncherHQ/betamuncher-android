package com.betamuncher.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import com.betamuncher.app.data.local.entity.WishlistEntity

@Database(
    entities = [BetaStatusEntity::class, WishlistEntity::class, BetaVersionEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun betaDao(): BetaDao
    abstract fun wishlistDao(): WishlistDao
    abstract fun betaVersionDao(): BetaVersionDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // P1-6: Slot-opening notification tracking
        db.execSQL("ALTER TABLE beta_status ADD COLUMN previousStatus TEXT")
        db.execSQL("ALTER TABLE beta_status ADD COLUMN slotOpenedNotifiedAt INTEGER")

        // P1-9: App hide list
        db.execSQL("ALTER TABLE beta_status ADD COLUMN isHidden INTEGER NOT NULL DEFAULT 0")

        // P1-8: Wishlist table
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS wishlist (
                packageName TEXT NOT NULL PRIMARY KEY,
                appName TEXT,
                addedAt INTEGER NOT NULL,
                lastCheckedAt INTEGER,
                currentStatus TEXT,
                notifiedAt INTEGER
            )
            """,
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // P2-11: Version tracking on beta_status
        db.execSQL("ALTER TABLE beta_status ADD COLUMN currentVersion TEXT")
        db.execSQL("ALTER TABLE beta_status ADD COLUMN versionCode INTEGER")

        // P2-11: Version history table
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS beta_versions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                packageName TEXT NOT NULL,
                version TEXT NOT NULL,
                versionCode INTEGER NOT NULL,
                detectedAt INTEGER NOT NULL,
                changelog TEXT,
                FOREIGN KEY (packageName) REFERENCES beta_status(packageName) ON DELETE CASCADE
            )
            """,
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_beta_versions_packageName ON beta_versions(packageName)")
    }
}
