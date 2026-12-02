package com.saveslots.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.repository.ConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class SetupStep { PERMISSIONS, FOLDER, MIGRATE, LAUNCHERS, LAUNCHER }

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
 * launchers, each with its own wizard step (LauncherSetup.Wizard). Finishing marks setup done.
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
            SetupStep.LAUNCHERS -> if (s.slotGames == 0) SetupStep.MIGRATE else SetupStep.FOLDER
            SetupStep.LAUNCHER -> SetupStep.LAUNCHERS
        }
        goTo(prev)
        return true
    }

    fun setRoot(path: String) = viewModelScope.launch {
        _state.update { it.copy(root = path, error = null) }
        inspect(path)
    }

    /** What [root] holds: a saved setup, and slots (where the setup says, else root/saves). */
    private suspend fun inspect(root: String) {
        val (summary, slotsDir) = withContext(Dispatchers.IO) {
            val summary = c.config.summary(File(root))
            summary to (summary?.slotsDir ?: defaultSlotsDir(root))
        }
        _state.update { it.copy(config = summary, slotsDir = slotsDir, slotGames = countGames(slotsDir)) }
    }

    /** Without a saved setup: a fresh install keeps slots in root/saves; a re-run keeps its folder. */
    private suspend fun defaultSlotsDir(root: String) =
        if (_state.value.rerun) prefs.slotsDir.first() else File(root, "saves").path

    /**
     * Use the chosen folder: create it, restore the setup saved there (if it isn't the one the
     * database already holds), and point the slot folder at its saves.
     */
    fun confirmFolder() = viewModelScope.launch {
        val root = _state.value.root
        _state.update { it.copy(busy = true, error = null) }
        try {
            withContext(Dispatchers.IO) {
                val dir = File(root)
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create $root.")
                if (!dir.canWrite()) throw IOException("Can't write to $root.")
                prefs.setRootDir(root)
                if (appliedRoot != root) {
                    val restored = c.config.restore(dir)
                    if (!restored && !_state.value.rerun) prefs.setSlotsDir(File(dir, "saves").path)
                    appliedRoot = root
                    Log.e(TAG, "Setup wizard: SaveSlots folder $root, saved setup restored: $restored")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Setup wizard: using $root failed", e)
            _state.update { it.copy(busy = false, error = e.message ?: "Can't use $root.") }
            return@launch
        }
        val slotsDir = prefs.slotsDir.first()
        val games = countGames(slotsDir)
        _state.update {
            it.copy(busy = false, slotsDir = slotsDir, slotGames = games,
                step = if (games == 0) SetupStep.MIGRATE else SetupStep.LAUNCHERS)
        }
    }

    /** The user may have just copied slots in. */
    fun recheckSlots() = viewModelScope.launch {
        _state.update { it.copy(slotGames = countGames(it.slotsDir)) }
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

    /** Games with slots: {slots}/{system}/{romFile} folders. */
    private suspend fun countGames(slotsDir: String): Int = withContext(Dispatchers.IO) {
        File(slotsDir).listFiles { f -> f.isDirectory }.orEmpty()
            .sumOf { sys -> sys.listFiles { f -> f.isDirectory }?.size ?: 0 }
    }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
