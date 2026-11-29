package ua.jenchen.saveshelf.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 → v2 (stage 3): save_versions gets the real version-graph columns. Stage 2 never wrote to it,
 * so the table is recreated instead of copied. SQL is taken from schemas/…/2.json.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `save_versions`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `save_versions` (`versionId` TEXT NOT NULL, `saveId` TEXT NOT NULL, " +
                "`parentVersionIds` TEXT NOT NULL, `contentHash` TEXT NOT NULL, `blobSha256` TEXT NOT NULL, " +
                "`sizeBytes` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`versionId`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_save_versions_saveId` ON `save_versions` (`saveId`)")
    }
}

/** v2 → v3 (stage 6): saves removed from this device only. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `hidden_saves` (`saveId` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL, PRIMARY KEY(`saveId`))")
    }
}

/** v3 → v4 (stage 7): what a memory card image holds, so its games can be shown one by one. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `save_units` ADD COLUMN `cardJson` TEXT")
    }
}
