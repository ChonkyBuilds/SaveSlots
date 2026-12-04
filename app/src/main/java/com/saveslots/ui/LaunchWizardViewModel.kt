package com.saveslots.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.LaunchRequest
import com.saveslots.domain.MatchKind
import com.saveslots.domain.SaveLocation
import com.saveslots.launcher.LaunchContract
import com.saveslots.launcher.LaunchRules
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
    val systems: List<String> = emptyList(),
    val system: String? = null,
    val locations: List<LocationChoiceUi> = emptyList(),   // recognised emulator: its save locations
    val location: SaveLocation? = null,                     // the chosen one (or the picked folder)
    val custom: Boolean = false,                            // not recognised: saves = {romName}.* in a folder
    val wholeFolder: Boolean = true,
    val message: String? = null,
    val doneProfileId: String? = null
)

/**
 * The launch wizard: a game was launched with no profile and no launch rule (a launcher SaveSlots
 * has no integration for). It asks which installed app is the emulator, the system, and where the
 * saves are, then makes a MANUAL profile and a launch rule for the ROM's folder (or this game).
 * The launch itself is relayed as received (LaunchContract), so no launch knowledge is needed.
 */
class LaunchWizardViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val _state = MutableStateFlow(WizardUiState())
    val state: StateFlow<WizardUiState> = _state.asStateFlow()

    private lateinit var request: LaunchRequest
    private val rom get() = File(request.romPath)

    fun start(request: LaunchRequest, wholeFolder: Boolean) {
        if (this::request.isInitialized) return
        this.request = request
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) { installedEmulatorCandidates() }
            val systems = c.definitions.all().flatMap { it.systems }.filter { it != "*" }.toSortedSet()
            val guess = guessSystem(rom, systems)
            _state.update {
                it.copy(
                    loading = false, romName = rom.nameWithoutExtension, romFolder = rom.parent.orEmpty(),
                    apps = apps, systems = (systems + guess).sorted(), system = guess, wholeFolder = wholeFolder
                )
            }
        }
    }

    // ---- steps --------------------------------------------------------------------------------

    fun pickApp(app: WizardApp) = _state.update { it.copy(app = app, step = WizardStep.System, message = null) }

    fun pickSystem(system: String) = viewModelScope.launch {
        val app = _state.value.app ?: return@launch
        val def = app.definitionId?.let(c.definitions::get)?.takeIf { it.supportsSystem(system) }
        if (def == null) {
            // Not recognised (or not for this system): the user picks the save folder.
            _state.update { it.copy(system = system, custom = true, locations = emptyList(), location = null, step = WizardStep.Saves) }
            return@launch
        }
        val p = draftProfile(def, system, def.layouts.first().id, "")
        val (choices, guess) = withContext(Dispatchers.IO) {
            val roms = rom.parentFile?.listFiles { f -> f.isFile && f.extension.equals(rom.extension, true) }?.toList().orEmpty()
            val defaults = c.locationGuesser.defaults(def, p)
            val g = c.locationGuesser.guess(def, p, roms)
            val all = defaults + listOfNotNull(g.location.takeIf { it !in defaults })
            all.map { loc ->
                val layout = def.layout(loc.layoutId)
                LocationChoiceUi(
                    layoutId = loc.layoutId, baseDir = loc.baseDir, label = layout?.label ?: loc.layoutId,
                    preview = if (layout?.isPerRom == true) "Next to each game: ${rom.parent}" else loc.baseDir,
                    selected = loc == g.location,
                    detected = g.reason.takeIf { loc == g.location && it != "default" }
                )
            } to g.location
        }
        _state.update {
            it.copy(system = system, custom = false, locations = choices, location = guess, step = WizardStep.Saves)
        }
    }

    fun chooseLocation(choice: LocationChoiceUi) = _state.update { s ->
        s.copy(location = SaveLocation(choice.layoutId, choice.baseDir),
            locations = s.locations.map { it.copy(selected = it == choice) })
    }

    /** A browsed save folder: the custom layout, or the recognised emulator's single-folder one. */
    fun pickFolder(path: String) = _state.update { s ->
        val def = definitionFor(s)
        val layout = if (s.custom) "folder" else def?.layouts?.firstOrNull { !it.isPerRom }?.id ?: "folder"
        s.copy(location = SaveLocation(layout, path), locations = s.locations.map { it.copy(selected = false) }, message = null)
    }

    fun toScope() {
        if (_state.value.location == null) return _state.update { it.copy(message = "Choose where the saves are first.") }
        _state.update { it.copy(step = WizardStep.Scope, message = null) }
    }

    fun setWholeFolder(whole: Boolean) = _state.update { it.copy(wholeFolder = whole) }

    /** Back one step; false at the first (the caller cancels). */
    fun back(): Boolean {
        val prev = when (_state.value.step) {
            WizardStep.App -> return false
            WizardStep.System -> WizardStep.App
            WizardStep.Saves -> WizardStep.System
            WizardStep.Scope -> WizardStep.Saves
        }
        _state.update { it.copy(step = prev, message = null) }
        return true
    }

    fun finish() = viewModelScope.launch {
        val s = _state.value
        val app = s.app ?: return@launch
        val system = s.system ?: return@launch
        val loc = s.location ?: return@launch
        val def = definitionFor(s) ?: return@launch
        val key = LaunchRules.keyFor(rom, s.wholeFolder)
        val profile = draftProfile(def, system, loc.layoutId, loc.baseDir).let {
            it.copy(id = "$system/manual_${slug(app.label)}_${(key.hashCode() and 0xFFFF).toString(16)}")
        }
        runCatching {
            c.profiles.upsert(profile)
            c.launchRules.set(key, profile.id)
        }.onFailure { e ->
            Log.e("SaveSlots", "Saving the launch setup failed", e)
            return@launch _state.update { it.copy(message = "Couldn't save the setup: ${e.message}") }
        }
        _state.update { it.copy(doneProfileId = profile.id) }
    }

    // ---- helpers ------------------------------------------------------------------------------

    private fun definitionFor(s: WizardUiState): EmulatorDefinition? =
        if (s.custom) c.definitions.get(CUSTOM_DEFINITION)
        else s.app?.definitionId?.let(c.definitions::get)

    /**
     * The profile the wizard would save. The command isn't used to launch (the launcher's intent
     * is relayed): it records the intent's extras in ES-DE's `%EXTRA_name%=value` form, so save
     * location detection can read e.g. RetroArch's core and config file from it.
     */
    private fun draftProfile(def: EmulatorDefinition, system: String, layoutId: String, baseDir: String): ProfileEntity {
        val app = _state.value.app!!
        val extras = request.forwardIntent.extras
        @Suppress("DEPRECATION")
        val command = extras?.keySet().orEmpty()
            .filter { it !in setOf(LaunchContract.EXTRA_PROFILE, LaunchContract.EXTRA_ROM_PATH, LaunchContract.EXTRA_LAUNCHER) }
            .joinToString(" ") { "%EXTRA_$it%=${extras?.get(it)}" }
        return ProfileEntity(
            id = "$system/manual", system = system, esdeLabel = "", sourceLabel = app.label,
            command = command, targetComponent = app.component, matchKind = MatchKind.MANUAL.name,
            definitionId = def.id, layoutId = layoutId, baseDir = baseDir
        )
    }

    /** Installed apps, recognised emulators first, each with the activity a launch goes to. */
    private fun installedEmulatorCandidates(): List<WizardApp> {
        val pm = getApplication<Application>().packageManager
        val defs = c.definitions.all()
        return c.detector.installedApps().mapNotNull { app ->
            val def = defs.firstOrNull { it.app(app.packageName) != null }
            val known = def?.app(app.packageName)?.component?.let { def to it }
            val component: String = known?.second ?: run {
                // The activity that opens files (what a launcher's VIEW intent reaches), else the app's main one.
                val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://probe/rom.bin"), "*/*")
                    .setPackage(app.packageName)
                pm.queryIntentActivities(probe, 0).firstOrNull()?.activityInfo?.let { ComponentName(it.packageName, it.name) }
                    ?: pm.getLaunchIntentForPackage(app.packageName)?.component
            }?.flattenToString() ?: return@mapNotNull null
            WizardApp(app.packageName, app.label, component, def?.id, def?.name)
        }.sortedWith(compareBy<WizardApp> { it.definitionId == null }.thenBy { it.label.lowercase() })
    }

    private fun guessSystem(rom: File, known: Set<String>): String {
        val folder = rom.parentFile?.name?.lowercase().orEmpty()
        if (folder in known) return folder
        return EXTENSION_SYSTEMS[rom.extension.lowercase()] ?: folder.ifEmpty { "other" }
    }

    private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "app" }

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
