package com.saveslots

import android.app.Application
import android.util.Log
import androidx.room.Room
import com.saveslots.data.db.AppDatabase
import com.saveslots.data.preferences.AppPreferences
import com.saveslots.data.repository.ConfigStore
import com.saveslots.data.repository.EmulatorSetups
import com.saveslots.data.repository.SlotStore
import com.saveslots.domain.EmulatorDefinitionLoader
import com.saveslots.domain.EmulatorDetector
import com.saveslots.domain.EmulatorLauncher
import com.saveslots.domain.SaveLocationGuesser
import com.saveslots.launcher.LaunchRules
import com.saveslots.launcher.LaunchTargets
import com.saveslots.launcher.LauncherIntegration
import com.saveslots.launcher.Launchers
import com.saveslots.launcher.esde.EsDeCatalog
import com.saveslots.launcher.esde.EsDeIntegration
import com.saveslots.domain.SaveSetManager
import com.saveslots.domain.saveinfo.SaveInfoService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.io.File

class SaveSlotsApp : Application() {

    /** Work that outlives any screen (the config autosave). Lives as long as the process. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "saveslots.db")
            .fallbackToDestructiveMigration()   // pre-release: schema changes rebuild the DB
            .build()
    }

    val prefs by lazy { AppPreferences(this) }
    val slotStore by lazy { SlotStore(database.saveSlotDao(), prefs) }
    val launcherProfiles by lazy { database.launcherProfileDao() }
    val config by lazy { ConfigStore(database, prefs) }
    val definitions by lazy { EmulatorDefinitionLoader(this) { File(rootDir, "emulators") } }
    val detector by lazy { EmulatorDetector(this, definitions) }
    val saveSets by lazy { SaveSetManager() }
    val locationGuesser by lazy { SaveLocationGuesser(saveSets) }
    /** How each emulator app keeps each platform's saves (Setup → Emulators), for every launcher. */
    val emulatorSetups by lazy { EmulatorSetups(database.emulatorSetupDao(), definitions, locationGuesser) }
    val saveInfo by lazy { SaveInfoService() }
    val emulatorLauncher by lazy { EmulatorLauncher() }

    /** Parsed lazily: reading ES-DE's APK takes a moment and fails if ES-DE isn't installed. */
    val esdeCatalog: EsDeCatalog by lazy { EsDeCatalog.load(this) }

    /** The built-in launcher integration (setup writes its config). */
    val esde by lazy { EsDeIntegration(prefs.launcher("esde")) { esdeCatalog } }

    /** Every launcher integration, asked in order (docs/LAUNCHERS.md). Add new ones here. */
    val launchers by lazy { Launchers(listOf<LauncherIntegration>(esde)) }

    /** What launches that name no profile play (other launchers; set by the launch wizard). */
    val launchRules by lazy { LaunchRules(database.launchRuleDao()) }

    /** A launch → the app and platform it plays. */
    val launchTargets by lazy { LaunchTargets(launcherProfiles, launchRules) }

    /**
     * True while the setup is being replaced (switching to another SaveSlots folder and restoring
     * its config): the autosave waits, then writes the result to the new folder.
     */
    val configPaused = MutableStateFlow(false)

    /** SaveSlots' folder (config/, emulators/), kept current from the preference. */
    @Volatile var rootDir = File(AppPreferences.DEFAULT_ROOT_DIR)
        private set

    /**
     * Whether setup is done (false: the setup wizard shows); null until known. A setup made by a
     * SaveSlots whose setup worked differently ([AppPreferences.SETUP_VERSION]) counts as not done.
     */
    val setupDone: StateFlow<Boolean?> by lazy {
        flow {
            prefs.checkSetupVersion()
            emitAll(prefs.setupDone)
        }.stateIn(appScope, SharingStarted.Eagerly, null)
    }

    override fun onCreate() {
        super.onCreate()
        prefs.rootDir.onEach { rootDir = File(it); definitions.invalidate() }.launchIn(appScope)
        // Slots still lying directly in the SaveSlots folder (it used to be the slot folder) move
        // into its saves folder; SlotStore also does this before any slot work.
        appScope.launch {
            runCatching { slotStore.lock.withLock { SlotStore.adoptLooseSlots(File(prefs.rootDir.first())) } }
                .onFailure { Log.e(TAG, "Moving loose slots failed", it) }
            // The script that turns on the running-emulator check, ready in the SaveSlots folder.
            if (setupDone.filterNotNull().first() && !emulatorLauncher.canDetectRunning(this@SaveSlotsApp))
                runCatching { EmulatorLauncher.writeGrantScript(File(prefs.rootDir.first()), packageName) }
                    .onFailure { Log.e(TAG, "Writing the grant script failed", it) }
        }
        autosaveConfig()
    }

    /**
     * Once setup is done, every change to the setup (emulator setups, launcher profiles, launch
     * rules, per-game tracking, settings) is written to the config file, a second after the last one. Not before: a fresh
     * install's empty database must not overwrite the config the wizard is about to restore.
     */
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    private fun autosaveConfig() {
        setupDone.flatMapLatest { done ->
            if (done != true) emptyFlow()
            else combine(
                emulatorSetups.all(), launcherProfiles.all(), database.launchRuleDao().all(),
                database.saveSlotDao().allTracking(), prefs.portable
            ) { _, _, _, _, _ -> }
                .combine(prefs.rootDir) { _, root -> root }
                // Paused → null, which replaces a save still pending (debounce keeps only the last).
                .combine(configPaused) { root, paused -> root.takeUnless { paused } }
                // Inside flatMapLatest, so a save still pending is dropped when the wizard starts.
                .debounce(1000)
                .filterNotNull()
        }
            .onEach { root ->
                runCatching { config.save(File(root)) }
                    .onFailure { Log.e(TAG, "Saving the config to $root failed", it) }
            }
            .launchIn(appScope)
    }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
