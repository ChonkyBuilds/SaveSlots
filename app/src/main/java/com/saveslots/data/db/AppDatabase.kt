package com.saveslots.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Version 7 restructured the setup (emulator setups + launcher profiles instead of profiles) and
 * dropped the migrations from earlier versions: before release, an older database is simply
 * rebuilt (fallbackToDestructiveMigration). Slots survive that: the slot folder is the source
 * of truth. From the first release on, write a real Migration for every schema change.
 */
@Database(
    entities = [GameEntity::class, SaveSlotEntity::class, GameTrackingEntity::class, LaunchRuleEntity::class,
        EmulatorSetupEntity::class, LauncherProfileEntity::class],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun saveSlotDao(): SaveSlotDao
    abstract fun launchRuleDao(): LaunchRuleDao
    abstract fun emulatorSetupDao(): EmulatorSetupDao
    abstract fun launcherProfileDao(): LauncherProfileDao
}
