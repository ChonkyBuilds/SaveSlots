package com.saveslots.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.repository.SlotStore
import com.saveslots.ui.input.ButtonMapping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * SaveSlots' own settings. Launcher-specific setup lives with each launcher integration
 * (LauncherIntegration.setup, e.g. launcher/esde/EsDeSetup); launchers without one are covered
 * by the launch-wizard rules listed here.
 */
data class SetupUiState(
    val rootDir: String = "",
    val launchDelayMs: Int = 0,
    val message: String? = null,
    val folderChoice: SlotStore.HomeChange? = null,       // asking how to change the SaveSlots folder
    val rules: List<LaunchRuleUi> = emptyList()           // other launchers: launch-wizard setups
)

/** A launch-wizard setup (a launch rule), as setup lists it under "Other launchers". */
data class LaunchRuleUi(val key: String, val label: String, val detail: String)

class SetupViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val prefs = c.prefs

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.update { it.copy(launchDelayMs = prefs.launchDelayMs.first(), rootDir = prefs.rootDir.first()) }
        }
        combine(c.launchRules.all(), c.profiles.all()) { rules, profiles ->
            val byId = profiles.associateBy { it.id }
            rules.map { r ->
                val p = byId[r.profileId]
                val file = File(r.key)
                LaunchRuleUi(
                    key = r.key,
                    label = if (file.isDirectory) "All games in ${r.key}" else "Only ${file.name}",
                    detail = p?.let { "${it.sourceLabel} · ${it.system} · saves: ${it.baseDir.ifEmpty { "next to the game" }}" }
                        ?: "Setup missing: the wizard runs again on the next launch"
                )
            }
        }.onEach { rules -> _state.update { it.copy(rules = rules) } }.launchIn(viewModelScope)
    }

    /**
     * A new SaveSlots folder (slots go in its `saves`). The current one is empty: just switch.
     * Otherwise ask ([SetupUiState.folderChoice]): use the SaveSlots folder that's there already,
     * or (new folder without slots) move everything there or start empty there.
     */
    fun setRootDir(path: String) = viewModelScope.launch {
        val change = runCatching {
            withContext(Dispatchers.IO) { c.slotStore.checkNewHome(File(path)) { c.config.file(it).isFile } }
        }.getOrElse { e -> return@launch message("Could not change the SaveSlots folder: ${e.message}") }
            ?: return@launch
        if (change.currentHasContent || change.targetHasSlots || change.targetHasConfig)
            _state.update { it.copy(folderChoice = change) }
        else switchFolder(change)
    }

    fun cancelFolderChoice() = _state.update { it.copy(folderChoice = null) }

    /** Copy everything to the chosen folder and use it; the old folder is removed. */
    fun moveFolder() = changeFolder("Moved the SaveSlots folder to") { store, change -> store.moveHome(change.target) }

    /**
     * Use the chosen folder as it is (the old one is left untouched). A SaveSlots folder with a
     * saved setup brings that setup along: it replaces the current one.
     */
    fun switchFolder(change: SlotStore.HomeChange? = _state.value.folderChoice) {
        change ?: return
        val verb = if (change.targetHasSlots || change.targetHasConfig) "Now using the SaveSlots folder"
            else "SaveSlots now keeps its files and save slots in"
        changeFolder(verb, change) { store, ch ->
            store.switchHome(ch.target)
            if (ch.targetHasConfig) c.config.restore(ch.target)
        }
    }

    private fun changeFolder(
        done: String,
        change: SlotStore.HomeChange? = _state.value.folderChoice,
        action: suspend (SlotStore, SlotStore.HomeChange) -> Unit
    ) {
        change ?: return
        _state.update { it.copy(folderChoice = null) }
        viewModelScope.launch {
            val store = c.slotStore
            c.configPaused.value = true   // the setup may be replaced: save it once it's done
            runCatching { withContext(Dispatchers.IO) { store.lock.withLock { action(store, change) } } }
                .onSuccess { message("$done ${change.target.path}. Save slots are in its \"saves\" folder.") }
                .onFailure { e ->
                    Log.e(TAG, "Changing the SaveSlots folder failed", e)
                    message("Could not change the SaveSlots folder: ${e.message}")
                }
            c.configPaused.value = false
            _state.update { it.copy(rootDir = prefs.rootDir.first(), launchDelayMs = prefs.launchDelayMs.first()) }
        }
    }

    fun setLaunchDelay(ms: Int) = viewModelScope.launch {
        prefs.setLaunchDelayMs(ms); _state.update { it.copy(launchDelayMs = ms) }
    }

    /** null = back to the standard Android gamepad codes. */
    fun setButtonMapping(m: ButtonMapping?) = viewModelScope.launch { prefs.setButtonMapping(m) }

    /** Shows the setup wizard (MainActivity shows it while setup isn't done); it can be cancelled. */
    fun rerunWizard() = viewModelScope.launch { prefs.setSetupDone(false, rerun = true) }

    /** Forget a launch-wizard setup; the next launch from there runs the wizard again. */
    fun removeRule(key: String) = viewModelScope.launch { c.launchRules.remove(key) }

    /** Shows [text] in setup's message dialog (also for launcher pages, via SetupHost). */
    fun message(text: String) = _state.update { it.copy(message = text) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
