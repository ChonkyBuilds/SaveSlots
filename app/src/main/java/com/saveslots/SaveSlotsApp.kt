package com.saveslots

import android.app.Application
import androidx.room.Room
import com.saveslots.data.db.AppDatabase
import com.saveslots.data.preferences.AppPreferences
import com.saveslots.data.repository.SlotStore
import com.saveslots.domain.EmulatorDefinitionLoader
import com.saveslots.domain.EmulatorDetector
import com.saveslots.domain.EmulatorLauncher
import com.saveslots.domain.EsDeCatalog
import com.saveslots.domain.EsDeConfigWriter
import com.saveslots.domain.EsDeMetadataReader
import com.saveslots.domain.SaveLocationGuesser
import com.saveslots.domain.SaveSetManager
import com.saveslots.domain.saveinfo.SaveInfoService

class SaveSlotsApp : Application() {

    val database by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "saveslots.db")
            .addMigrations(AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
            .fallbackToDestructiveMigration()   // pre-release: schema changes wipe the DB
            .build()
    }

    val prefs by lazy { AppPreferences(this) }
    val slotStore by lazy { SlotStore(database.saveSlotDao(), prefs) }
    val profiles by lazy { database.profileDao() }
    val definitions by lazy { EmulatorDefinitionLoader(this) }
    val detector by lazy { EmulatorDetector(this, definitions) }
    val configWriter by lazy { EsDeConfigWriter() }
    val metadataReader by lazy { EsDeMetadataReader(prefs) }
    val saveSets by lazy { SaveSetManager() }
    val locationGuesser by lazy { SaveLocationGuesser(saveSets) }
    val saveInfo by lazy { SaveInfoService() }
    val emulatorLauncher by lazy { EmulatorLauncher() }

    /** Parsed lazily: reading ES-DE's APK takes a moment and fails if ES-DE isn't installed. */
    val esdeCatalog: EsDeCatalog by lazy { EsDeCatalog.load(this) }
}
