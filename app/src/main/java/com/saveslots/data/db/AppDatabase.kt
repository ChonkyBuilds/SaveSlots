package com.saveslots.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Before release, a schema change simply rebuilds the database (fallbackToDestructiveMigration):
 * slots survive, the slot folder is their source of truth. From the first release on, write a
 * real Migration for every schema change.
 */
@Database(
    entities = [ActiveSlotEntity::class, SaveSlotEntity::class, GameTrackingEntity::class, LaunchRuleEntity::class,
        EmulatorSetupEntity::class, CoreOverrideEntity::class, LauncherProfileEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun saveSlotDao(): SaveSlotDao
    abstract fun launchRuleDao(): LaunchRuleDao
    abstract fun emulatorSetupDao(): EmulatorSetupDao
    abstract fun coreOverrideDao(): CoreOverrideDao
    abstract fun launcherProfileDao(): LauncherProfileDao
}
