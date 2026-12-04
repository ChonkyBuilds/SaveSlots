package com.saveslots.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.EmulatorSetupEntity
import com.saveslots.data.db.LaunchRuleEntity
import com.saveslots.data.model.LaunchRequest
import com.saveslots.data.model.Platforms
import com.saveslots.domain.SaveLocation
import com.saveslots.launcher.LaunchRules
import com.saveslots.launcher.LaunchTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** An installed app the wizard offers as the emulator. */
data class WizardApp(
    val packageName: String,
    val label: String,
    val component: String,            // the activity the launch is relayed to
    val definitionId: String?,        // a save definition recognises it (RetroArch, DraStic, …)
    val definitionName: String?
)

enum class WizardStep { App, System, Saves, Scope }

data class WizardUiState(
    val loading: Boolean = true,
    val step: WizardStep = WizardStep.App,
    val romName: String = "",
    val romFolder: String = "",
    val apps: List<WizardApp> = emptyList(),
    val app: WizardApp? = null,
    val systems: List<String> = emptyList(),               // the picked app's platforms first
    val systemNames: Map<String, String> = emptyMap(),
    val appSystems: Set<String> = emptySet(),              // platforms SaveSlots knows the picked app for
    val system: String? = null,
    val locations: List<LocationChoiceUi> = emptyList(),   // recognised emulator: its save locations
    val location: SaveLocation? = null,                     // the chosen one (or the picked folder)
    val custom: Boolean = false,                            // not recognised: a folder, or each game's own picks
    val perGame: Boolean = false,                           // not recognised: each game's files picked in its game menu
    val savesKnown: Boolean = false,                        // the app's setup for the system is confirmed: no Saves step
    val savesSummary: String = "",
    val wholeFolder: Boolean = true,
    val message: String? = null,
    val done: LaunchTarget? = null
)

/**
 * The launch wizard: a game was launched with no profile and no launch rule (a launcher SaveSlots
 * has no integration for). It asks which installed app is the emulator and the platform (any:
 * an app SaveSlots doesn't know there gets game-specific saves), then
 * makes a launch rule for the ROM's folder (or this game). Where that app keeps the platform's
 * saves is its emulator setup (shared with every launcher): asked here only while it's new or
 * just SaveSlots' guess. The launch itself is relayed as received (LaunchContract).
 */
class LaunchWizardViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val _state = MutableStateFlow(WizardUiState())
    val state: StateFlow<WizardUiState> = _state.asStateFlow()

    private lateinit var request: LaunchRequest
    private val rom get() = File(request.romPath)
    /** The setup the Saves step edits (stored when the wizard finishes). */
    private var setup: EmulatorSetupEntity? = null

    fun start(request: LaunchRequest, wholeFolder: Boolean) {
        if (this::request.isInitialized) return
        this.request = request
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) { installedEmulatorCandidates() }
            // Any platform: an emulator SaveSlots doesn't know still works, with game-specific saves.
            val known = (c.definitions.all().flatMap { it.systems } + Platforms.all).filter { it != "*" }.toSet()
            val names = withContext(Dispatchers.IO) {
                runCatching { c.esdeCatalog.systems.associate { it.name to it.fullName } }.getOrDefault(emptyMap())
            }
            // ES-DE's own system names count too (a user's custom systems).
            val guess = guessSystem(rom, known + names.keys)
            _state.update {
                it.copy(
                    loading = false, romName = rom.nameWithoutExtension, romFolder = rom.parent.orEmpty(),
                    apps = apps, systems = (known + listOfNotNull(guess)).sorted(), system = guess, wholeFolder = wholeFolder,
                    systemNames = (known + listOfNotNull(guess)).associateWith { p -> names[p] ?: Platforms.displayName(p) }
                )
            }
        }
    }

    // ---- steps --------------------------------------------------------------------------------

    fun pickApp(app: WizardApp) = _state.update { s ->
        val appSystems = c.definitions.all().filter { it.app(app.packageName) != null }.flatMap { it.systems }
            .filter { it != "*" }.toSet()
        s.copy(app = app, appSystems = appSystems, step = WizardStep.System, message = null)
    }

    fun pickSystem(system: String) = viewModelScope.launch {
        val app = _state.value.app ?: return@launch
        val roms = rom.parentFile?.listFiles { f -> f.isFile && f.extension.equals(rom.extension, true) }?.take(50).orEmpty()
        val existing = c.emulatorSetups.get(system, app.packageName)
        val s = existing ?: c.emulatorSetups.guessed(system, app.packageName, app.packageName, roms)
        setup = s
        if (existing?.confirmed == true) {
            // Set up already (Setup → Emulators, or an earlier run): nothing to ask.
            _state.update {
                it.copy(system = system, savesKnown = true, savesSummary = summary(s), step = WizardStep.Scope)
            }
            return@launch
        }
        val def = c.emulatorSetups.definitionOf(s)
        if (def == null) {
            // Not recognised (or not for this platform): a folder with files named after the game,
            // or the game's own picks.
            _state.update {
                it.copy(system = system, savesKnown = false, custom = true, perGame = false, locations = emptyList(),
                    location = null, step = WizardStep.Saves)
            }
            return@launch
        }
        val choices = withContext(Dispatchers.IO) {
            val defaults = c.locationGuesser.defaults(def, s.savesLike)
            val chosen = SaveLocation(s.layoutId, s.baseDir)
            val g = c.locationGuesser.guess(def, app.packageName, s.savesLike, system, roms)
            (defaults + listOfNotNull(chosen.takeIf { it !in defaults })).map { loc ->
                val layout = def.layout(loc.layoutId)
                LocationChoiceUi(
                    layoutId = loc.layoutId, baseDir = loc.baseDir, label = layout?.label ?: loc.layoutId,
                    preview = if (layout?.isPerRom == true) "Next to each game: ${rom.parent}" else loc.baseDir,
                    selected = loc == chosen,
                    detected = g.reason.takeIf { loc == g.location && it != "default" }
                )
            }
        }
        _state.update {
            it.copy(system = system, savesKnown = false, custom = false, perGame = false, locations = choices,
                location = SaveLocation(s.layoutId, s.baseDir), step = WizardStep.Saves)
        }
    }

    fun chooseLocation(choice: LocationChoiceUi) = _state.update { s ->
        s.copy(location = SaveLocation(choice.layoutId, choice.baseDir), perGame = false,
            locations = s.locations.map { it.copy(selected = it == choice) })
    }

    /** Not recognised: no folder, each game's save files are picked in its game menu. */
    fun choosePerGame() = _state.update { it.copy(perGame = true, location = null, message = null) }

    /** A browsed save folder: the custom layout, or the recognised emulator's single-folder one. */
    fun pickFolder(path: String) = _state.update { s ->
        val def = setup?.let(c.emulatorSetups::definitionOf)
        val layout = if (s.custom) "folder" else def?.layouts?.firstOrNull { !it.isPerRom }?.id ?: "folder"
        s.copy(location = SaveLocation(layout, path), perGame = false,
            locations = s.locations.map { it.copy(selected = false) }, message = null)
    }

    fun toScope() {
        val s = _state.value
        if (s.location == null && !s.perGame) return _state.update { it.copy(message = "Choose where the saves are first.") }
        val chosen = chosenSetup() ?: return
        _state.update { it.copy(step = WizardStep.Scope, message = null, savesSummary = summary(chosen)) }
    }

    fun setWholeFolder(whole: Boolean) = _state.update { it.copy(wholeFolder = whole) }

    /** Back one step; false at the first (the caller cancels). */
    fun back(): Boolean {
        val s = _state.value
        val prev = when (s.step) {
            WizardStep.App -> return false
            WizardStep.System -> WizardStep.App
            WizardStep.Saves -> WizardStep.System
            WizardStep.Scope -> if (s.savesKnown) WizardStep.System else WizardStep.Saves
        }
        _state.update { it.copy(step = prev, message = null) }
        return true
    }

    fun finish() = viewModelScope.launch {
        val s = _state.value
        val app = s.app ?: return@launch
        val system = s.system ?: return@launch
        val chosen = chosenSetup() ?: return@launch
        val rule = LaunchRuleEntity(LaunchRules.keyFor(rom, s.wholeFolder), system, app.component, app.label)
        runCatching {
            if (!s.savesKnown) c.emulatorSetups.upsert(chosen.copy(confirmed = true))
            c.launchRules.set(rule)
        }.onFailure { e ->
            Log.e("SaveSlots", "Saving the launch setup failed", e)
            return@launch _state.update { it.copy(message = "Couldn't save the setup: ${e.message}") }
        }
        _state.update {
            it.copy(done = LaunchTarget(system, app.component, app.label, app.packageName, fromRule = true))
        }
    }

    // ---- helpers ------------------------------------------------------------------------------

    /** The emulator setup as the wizard's choices make it. */
    private fun chosenSetup(): EmulatorSetupEntity? {
        val s = _state.value
        val base = setup ?: return null
        if (s.savesKnown) return base
        if (s.perGame) return base.copy(definitionId = "", layoutId = "", baseDir = "", enabledOptional = "")
        val loc = s.location ?: return null
        return if (s.custom) base.copy(definitionId = CUSTOM_DEFINITION, layoutId = loc.layoutId, baseDir = loc.baseDir)
        else base.copy(layoutId = loc.layoutId, baseDir = loc.baseDir,
            enabledOptional = if (loc.layoutId == base.layoutId) base.enabledOptional else "")
    }

    private fun summary(s: EmulatorSetupEntity): String = when {
        !s.hasDefinition -> "each game's save files are picked the first time the game is launched"
        else -> "saves in ${s.baseDir.ifEmpty { "the game's folder" }}"
    }

    /** Installed apps, recognised emulators first, each with the activity a launch goes to. */
    private fun installedEmulatorCandidates(): List<WizardApp> {
        val pm = getApplication<Application>().packageManager
        val defs = c.definitions.all()
        return c.detector.installedApps().mapNotNull { app ->
            val def = defs.firstOrNull { it.app(app.packageName) != null }
            val component: String = def?.app(app.packageName)?.component ?: run {
                // The activity that opens files (what a launcher's VIEW intent reaches), else the app's main one.
                val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://probe/rom.bin"), "*/*")
                    .setPackage(app.packageName)
                pm.queryIntentActivities(probe, 0).firstOrNull()?.activityInfo?.let { ComponentName(it.packageName, it.name) }
                    ?.flattenToString()
                    ?: pm.getLaunchIntentForPackage(app.packageName)?.component?.flattenToString()
            } ?: return@mapNotNull null
            WizardApp(app.packageName, app.label, component, def?.id, def?.name)
        }.sortedWith(compareBy<WizardApp> { it.definitionId == null }.thenBy { it.label.lowercase() })
    }

    /** The platform the ROM's folder or extension names, or null (no suggestion): any folder name isn't a platform. */
    private fun guessSystem(rom: File, known: Set<String>): String? {
        val folder = rom.parentFile?.name?.lowercase().orEmpty()
        if (folder in known) return folder
        return EXTENSION_SYSTEMS[rom.extension.lowercase()]
    }

    private companion object {
        const val CUSTOM_DEFINITION = "custom"
        val EXTENSION_SYSTEMS = mapOf(
            "gb" to "gb", "gbc" to "gbc", "gba" to "gba", "nds" to "nds", "3ds" to "n3ds", "cci" to "n3ds",
            "cxi" to "n3ds", "nes" to "nes", "fds" to "fds", "sfc" to "snes", "smc" to "snes", "n64" to "n64",
            "z64" to "n64", "v64" to "n64", "md" to "genesis", "gen" to "genesis", "sms" to "mastersystem",
            "gg" to "gamegear", "pce" to "pcengine", "vb" to "virtualboy", "ngp" to "ngp", "ngc" to "ngpc",
            "ws" to "wonderswan", "wsc" to "wonderswancolor", "lnx" to "atarilynx", "a26" to "atari2600"
        )
    }
}
