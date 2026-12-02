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
    val slotsDir: String = "",
    val rootDir: String = "",
    val launchDelayMs: Int = 0,
    val message: String? = null,
    val slotsFolderChoice: SlotStore.RootChange? = null,  // asking how to change the slot folder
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
            _state.update { it.copy(slotsDir = prefs.slotsDir.first(), launchDelayMs = prefs.launchDelayMs.first(),
                rootDir = prefs.rootDir.first()) }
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
     * The current folder has no slots: just switch. Otherwise ask ([SetupUiState.slotsFolderChoice]):
     * move them there or start empty there (new folder empty), or use the slots already there.
     */
    fun setSlotsDir(path: String) = viewModelScope.launch {
        val change = runCatching { withContext(Dispatchers.IO) { c.slotStore.checkNewRoot(File(path)) } }
            .getOrElse { e -> return@launch message("Could not change the save slot folder: ${e.message}") }
            ?: return@launch
        if (change.currentHasSlots) _state.update { it.copy(slotsFolderChoice = change) }
        else switchSlotsFolder(change)
    }

    fun cancelSlotsFolderChoice() = _state.update { it.copy(slotsFolderChoice = null) }

    /** Copy the slots to the chosen folder and use it; the old folder is removed. */
    fun moveSlotsFolder() = changeSlotsFolder("Moved your save slots to") { store, change -> store.moveRoot(change.target) }

    /** Use the chosen folder as it is; the old folder is left untouched. */
    fun switchSlotsFolder(change: SlotStore.RootChange? = _state.value.slotsFolderChoice) {
        change ?: return
        val verb = if (change.targetHasSlots) "Now using the save slots in" else "Save slots will now be stored in"
        changeSlotsFolder(verb, change) { store, ch -> store.switchRoot(ch.target) }
    }

    private fun changeSlotsFolder(
        done: String,
        change: SlotStore.RootChange? = _state.value.slotsFolderChoice,
        action: suspend (SlotStore, SlotStore.RootChange) -> Unit
    ) {
        change ?: return
        _state.update { it.copy(slotsFolderChoice = null) }
        viewModelScope.launch {
            val store = c.slotStore
            runCatching { withContext(Dispatchers.IO) { store.lock.withLock { action(store, change) } } }
                .onSuccess { message("$done ${change.target.path}.") }
                .onFailure { e ->
                    Log.e(TAG, "Changing the slot folder failed", e)
                    message("Could not change the save slot folder: ${e.message}")
                }
            _state.update { it.copy(slotsDir = prefs.slotsDir.first()) }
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
