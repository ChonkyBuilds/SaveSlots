package com.saveslots.ui

import android.app.Application
import android.util.Log
import com.saveslots.domain.EmulatorLauncher
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.repository.ConfigStore
import com.saveslots.data.repository.SlotStore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class SetupStep { PERMISSIONS, FOLDER, MIGRATE, EMULATORS, LAUNCHERS, LAUNCHER }

data class SetupWizardState(
    val step: SetupStep = SetupStep.PERMISSIONS,
    /** Started again from setup (can be closed) rather than after installing. */
    val rerun: Boolean = false,
    val root: String = "",
    /** The setup saved in [root], if any; restored when the folder step is confirmed. */
    val config: ConfigStore.Summary? = null,
    /** Where the slots are (or will be), and how many games have some there. */
    val slotsDir: String = "",
    val slotGames: Int = 0,
    val launcherId: String? = null,         // the launcher being set up (step LAUNCHER)
    val doneLaunchers: Set<String> = emptySet(),
    val busy: Boolean = false,
    val error: String? = null
)

/**
 * The setup wizard (first start after installing, or again from setup): permissions → SaveSlots
 * folder (restoring the setup saved there) → copying slots in when moving from elsewhere →
 * emulators (where each keeps its saves) → launchers, each with its own wizard step
 * (LauncherSetup.Wizard). Finishing marks setup done.
 */
class SetupWizardViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val prefs = c.prefs

    private val _state = MutableStateFlow(SetupWizardState())
    val state: StateFlow<SetupWizardState> = _state.asStateFlow()

    /** The folder whose setup the database holds now: restoring it again would undo later steps. */
    private var appliedRoot: String? = null

    /** Starts over (the view model outlives one run of the wizard). */
    fun start() = viewModelScope.launch {
        val rerun = prefs.setupRerun.first()
        val root = prefs.rootDir.first()
        // A re-run starts with the database already holding this folder's setup.
        appliedRoot = if (rerun) root else null
        _state.value = SetupWizardState(rerun = rerun, root = root)
        inspect(root)
    }

    fun goTo(step: SetupStep) = _state.update { it.copy(step = step, error = null) }

    /** B: one step back; false on the first step (the caller exits or closes the wizard). */
    fun back(): Boolean {
        val s = _state.value
        val prev = when (s.step) {
            SetupStep.PERMISSIONS -> return false
            SetupStep.FOLDER -> SetupStep.PERMISSIONS
            SetupStep.MIGRATE -> SetupStep.FOLDER
            SetupStep.EMULATORS -> if (s.slotGames == 0) SetupStep.MIGRATE else SetupStep.FOLDER
            SetupStep.LAUNCHERS -> SetupStep.EMULATORS
            SetupStep.LAUNCHER -> SetupStep.LAUNCHERS
        }
        goTo(prev)
        return true
    }

    fun setRoot(path: String) = viewModelScope.launch {
        _state.update { it.copy(root = path, error = null) }
        inspect(path)
    }

    /** What [root] holds: a saved setup, and slots (in its `saves`, or still loose in it). */
    private suspend fun inspect(root: String) {
        val summary = withContext(Dispatchers.IO) { c.config.summary(File(root)) }
        _state.update {
            it.copy(config = summary, slotsDir = File(root, SlotStore.SAVES_DIR).path, slotGames = countGames(root))
        }
    }

    /**
     * Use the chosen folder: create it, move slots lying loose in it into `saves`, and restore
     * the setup saved there (if it isn't the one the database already holds).
     */
    fun confirmFolder() = viewModelScope.launch {
        val root = _state.value.root
        _state.update { it.copy(busy = true, error = null) }
        try {
            withContext(Dispatchers.IO) {
                val dir = File(root)
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create $root.")
                if (!dir.canWrite()) throw IOException("Can't write to $root.")
                c.slotStore.lock.withLock { SlotStore.adoptLooseSlots(dir) }
                if (!c.emulatorLauncher.canDetectRunning(c))
                    runCatching { EmulatorLauncher.writeGrantScript(dir, c.packageName) }
                        .onFailure { Log.e(TAG, "Writing the grant script failed", it) }
                prefs.setRootDir(root)
                if (appliedRoot != root) {
                    val restored = c.config.restore(dir)
                    appliedRoot = root
                    Log.e(TAG, "Setup wizard: SaveSlots folder $root, saved setup restored: $restored")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Setup wizard: using $root failed", e)
            _state.update { it.copy(busy = false, error = e.message ?: "Can't use $root.") }
            return@launch
        }
        val games = countGames(root)
        _state.update {
            it.copy(busy = false, slotGames = games,
                step = if (games == 0) SetupStep.MIGRATE else SetupStep.EMULATORS)
        }
    }

    /** The user may have just copied slots in. */
    fun recheckSlots() = viewModelScope.launch {
        _state.update { it.copy(slotGames = countGames(it.root)) }
    }

    fun openLauncher(id: String) = _state.update { it.copy(step = SetupStep.LAUNCHER, launcherId = id) }

    fun launcherDone(id: String) =
        _state.update { it.copy(step = SetupStep.LAUNCHERS, doneLaunchers = it.doneLaunchers + id) }

    /** Saves the config right away (autosave starts with "done" too) and leaves the wizard. */
    fun finish() = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { c.config.save(File(prefs.rootDir.first())) } }
            .onFailure { Log.e(TAG, "Saving the config failed", it) }
        prefs.setSetupDone(true)
    }

    /** A re-run closed early: back to setup, keeping what was changed so far. */
    fun close() = viewModelScope.launch { prefs.setSetupDone(true) }

    /** Games with slots in the SaveSlots folder [root]. */
    private suspend fun countGames(root: String): Int =
        withContext(Dispatchers.IO) { SlotStore.countGames(File(root)) }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
