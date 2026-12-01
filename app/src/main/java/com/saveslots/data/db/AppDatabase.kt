package com.saveslots.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [GameEntity::class, SaveSlotEntity::class, ProfileEntity::class, GameTrackingEntity::class,
        LaunchRuleEntity::class],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun saveSlotDao(): SaveSlotDao
    abstract fun profileDao(): ProfileDao
    abstract fun launchRuleDao(): LaunchRuleDao

    companion object {
        /** 2 → 3: games.activeHash. A real migration, so profiles and settings survive. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE games ADD COLUMN activeHash TEXT")
            }
        }

        /** 3 → 4: per-game tracking (game_tracking). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `game_tracking` (`gameKey` TEXT NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`gameKey`))")
            }
        }

        /** 4 → 5: launch rules for launchers without an integration (launch_rules). */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `launch_rules` (`key` TEXT NOT NULL, `profileId` TEXT NOT NULL, PRIMARY KEY(`key`))")
            }
        }
    }
}
