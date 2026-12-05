package com.saveslots

import android.app.Application
import android.util.Log
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.saveslots.data.db.AppDatabase
import com.saveslots.data.preferences.AppPreferences
import com.saveslots.data.repository.ConfigStore
import com.saveslots.data.repository.EmulatorSetups
import com.saveslots.data.repository.SlotStore
import com.saveslots.data.model.Platforms
import com.saveslots.domain.EmulatorDefinitionLoader
import com.saveslots.domain.InstalledApps
import com.saveslots.domain.EmulatorLauncher
import com.saveslots.domain.SaveLocationGuesser
import com.saveslots.launcher.LaunchRules
import com.saveslots.launcher.LaunchTargets
import com.saveslots.launcher.LauncherIntegration
import com.saveslots.launcher.Launchers
import com.saveslots.launcher.daijishou.DaijishouIntegration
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
import java.io.File

class SaveSlotsApp : Application() {

    /** Work that outlives any screen (the config autosave). Lives as long as the process. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "saveslots.db")
            .fallbackToDestructiveMigration()   // pre-release: schema changes rebuild the DB (see AppDatabase)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onDestructiveMigration(db: SupportSQLiteDatabase) { dbRebuilt = true }
            })
            .build()
    }

    /** The database was just rebuilt for a new schema: empty, while setup_done may still be set. */
    @Volatile private var dbRebuilt = false

    val prefs by lazy { AppPreferences(this) }
    val slotStore by lazy { SlotStore(database.saveSlotDao(), prefs) }
    val launcherProfiles by lazy { database.launcherProfileDao() }
    val config by lazy { ConfigStore(database, prefs) }
    val definitions by lazy { EmulatorDefinitionLoader(this) { File(rootDir, "emulators") } }
    val installedApps by lazy { InstalledApps(this) }
    /** Platform names, extensions and emulator apps (a bundled snapshot of ES-DE's systems). */
    val platforms by lazy { Platforms.load(this) }
    val saveSets by lazy { SaveSetManager() }
    val locationGuesser by lazy { SaveLocationGuesser(saveSets) }
    /** How each emulator app keeps each platform's saves (Setup → Emulators), for every launcher. */
    val emulatorSetups by lazy { EmulatorSetups(database.emulatorSetupDao(), database.coreOverrideDao(), definitions, locationGuesser) }
    val saveInfo by lazy { SaveInfoService() }
    val emulatorLauncher by lazy { EmulatorLauncher() }

    /** The built-in launcher integration (setup writes its config). */
    val esde by lazy { EsDeIntegration(this, prefs.launcher("esde"), definitions, installedApps) }

    /** Every launcher integration, asked in order (docs/LAUNCHERS.md). Add new ones here. */
    val launchers by lazy {
        Launchers(listOf<LauncherIntegration>(esde, DaijishouIntegration(this, prefs.launcher("daijishou")) { rootDir }))
    }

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

    /** Whether setup is done (false: the setup wizard shows); null until known. */
    val setupDone: StateFlow<Boolean?> by lazy {
        prefs.setupDone.stateIn(appScope, SharingStarted.Eagerly, null)
    }

    override fun onCreate() {
        super.onCreate()
        prefs.rootDir.onEach { rootDir = File(it); definitions.invalidate() }.launchIn(appScope)
        appScope.launch {
            // The script that turns on the running-emulator check, ready in the SaveSlots folder.
            if (setupDone.filterNotNull().first() && !emulatorLauncher.canDetectRunning(this@SaveSlotsApp))
                runCatching { EmulatorLauncher.writeGrantScript(File(prefs.rootDir.first()), packageName) }
                    .onFailure { Log.e(TAG, "Writing the grant script failed", it) }
        }
        appScope.launch {
            restoreAfterRebuild()
            autosaveConfig()
        }
    }

    /**
     * A schema change (version bump) rebuilds the database empty, but the DataStore keeps
     * setup_done, so the wizard wouldn't run and the autosave would write the empty setup over
     * the config file. Open the database first; if it was rebuilt, bring the setup back from
     * the config file, or, if that fails, run the wizard again (which restores it).
     */
    private suspend fun restoreAfterRebuild() {
        database.openHelper.writableDatabase   // opening it is what rebuilds it
        if (!dbRebuilt || setupDone.filterNotNull().first() != true) return
        val root = File(prefs.rootDir.first())
        val restored = runCatching { config.restore(root) }
            .onFailure { Log.e(TAG, "Restoring the config after a database rebuild failed", it) }
            .getOrDefault(false)
        Log.e(TAG, if (restored) "Database rebuilt; setup restored from ${config.file(root)}"
            else "Database rebuilt and no config to restore; running the setup wizard")
        if (!restored) prefs.setSetupDone(false)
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
                emulatorSetups.all(), emulatorSetups.overrides(), launcherProfiles.all(), database.launchRuleDao().all(),
                database.saveSlotDao().allTracking(), prefs.portable
            ) { _ -> }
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
