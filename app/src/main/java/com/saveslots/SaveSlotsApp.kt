package com.saveslots

import android.app.Application
import androidx.room.Room
import com.saveslots.data.db.AppDatabase
import com.saveslots.data.preferences.AppPreferences
import com.saveslots.data.repository.SlotStore
import com.saveslots.domain.EmulatorDefinitionLoader
import com.saveslots.domain.EmulatorDetector
import com.saveslots.domain.EmulatorLauncher
import com.saveslots.domain.SaveLocationGuesser
import com.saveslots.launcher.LaunchRules
import com.saveslots.launcher.LauncherIntegration
import com.saveslots.launcher.Launchers
import com.saveslots.launcher.esde.EsDeCatalog
import com.saveslots.launcher.esde.EsDeIntegration
import com.saveslots.domain.SaveSetManager
import com.saveslots.domain.saveinfo.SaveInfoService

class SaveSlotsApp : Application() {

    val database by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "saveslots.db")
            .addMigrations(AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5)
            .fallbackToDestructiveMigration()   // pre-release: schema changes wipe the DB
            .build()
    }

    val prefs by lazy { AppPreferences(this) }
    val slotStore by lazy { SlotStore(database.saveSlotDao(), prefs) }
    val profiles by lazy { database.profileDao() }
    val definitions by lazy { EmulatorDefinitionLoader(this) }
    val detector by lazy { EmulatorDetector(this, definitions) }
    val saveSets by lazy { SaveSetManager() }
    val locationGuesser by lazy { SaveLocationGuesser(saveSets) }
    val saveInfo by lazy { SaveInfoService() }
    val emulatorLauncher by lazy { EmulatorLauncher() }

    /** Parsed lazily: reading ES-DE's APK takes a moment and fails if ES-DE isn't installed. */
    val esdeCatalog: EsDeCatalog by lazy { EsDeCatalog.load(this) }

    /** The built-in launcher integration (setup writes its config). */
    val esde by lazy { EsDeIntegration(prefs) { esdeCatalog } }

    /** Every launcher integration, asked in order (docs/LAUNCHERS.md). Add new ones here. */
    val launchers by lazy { Launchers(listOf<LauncherIntegration>(esde)) }

    /** Which profile plays launches that name none (other launchers; set by the launch wizard). */
    val launchRules by lazy { LaunchRules(database.launchRuleDao(), profiles) }
}
