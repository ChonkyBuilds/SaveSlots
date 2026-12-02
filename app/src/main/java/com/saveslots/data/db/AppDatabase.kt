package com.saveslots.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [GameEntity::class, SaveSlotEntity::class, ProfileEntity::class, GameTrackingEntity::class,
        LaunchRuleEntity::class],
    version = 6,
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

        /** 5 → 6: profiles.launcherId (which integration owns a profile; all but wizard ones were ES-DE's). */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE profiles ADD COLUMN launcherId TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE profiles SET launcherId = 'esde' WHERE matchKind != 'MANUAL'")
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
