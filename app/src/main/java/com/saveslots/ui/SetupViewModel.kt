package com.saveslots.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.domain.LocationGuess
import com.saveslots.domain.SaveLocation
import com.saveslots.domain.layoutForFolder
import com.saveslots.data.repository.SlotStore
import com.saveslots.domain.EmulatorCandidate
import com.saveslots.launcher.esde.EsDeCatalog
import com.saveslots.domain.InstalledApp
import com.saveslots.domain.MatchKind
import com.saveslots.domain.RomIdentity
import com.saveslots.domain.SaveResolveException
import com.saveslots.ui.input.ButtonMapping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class SetupUiState(
    val loading: Boolean = true,
    val esdeDir: String = "",
    val romDir: String = "",
    val slotsDir: String = "",
    val launchDelayMs: Int = 0,
    val problem: String? = null,          // blocking setup issue (ES-DE missing, folder wrong)
    val systems: List<SystemUi> = emptyList(),
    val apps: List<InstalledApp> = emptyList(),
    val message: String? = null,
    val needsWrite: Boolean = false,      // profiles changed since ES-DE config was written
    val configMissing: Boolean = false,   // esdeDir has no SaveSlots config (folder changed, ES-DE reset)
    val slotsFolderChoice: SlotStore.RootChange? = null,  // asking how to change the slot folder
    val rules: List<LaunchRuleUi> = emptyList(),         // other launchers: launch-wizard setups
    /** Registered launcher integrations (id, name): one row each in setup. */
    val integrations: List<Pair<String, String>> = emptyList()
)

/** A launch-wizard setup (a launch rule), as setup lists it under "Other launchers". */
data class LaunchRuleUi(val key: String, val label: String, val detail: String)

data class SystemUi(val name: String, val fullName: String, val romCount: Int, val options: List<OptionUi>)

data class OptionUi(
    val profileId: String,
    val esdeLabel: String,
    val title: String,                    // e.g. "DraStic (Standalone)"
    val appLabel: String,
    val note: String?,
    val enabled: Boolean,
    val definitionName: String?,          // null = no save definition, can't be enabled
    val definitionChoices: List<Pair<String, String>>,  // (id, name) when the user picks one (generic apps)
    val folder: String?,                  // where saves are looked for, for display
    val locations: List<LocationChoiceUi>,  // the "Change" menu (without Browse)
    val canBrowse: Boolean,               // a folder can be picked (some layout isn't per-ROM)
    val optionals: List<OptionalUi>,
    val detected: String?
)

/** One choice in a profile's save-folder menu: a layout at its default (or detected) folder. */
data class LocationChoiceUi(
    val layoutId: String,
    val baseDir: String,
    val label: String,
    val preview: String,                  // the folder it means, for display
    val selected: Boolean,
    val detected: String?                 // why SaveSlots thinks the emulator uses it, if it does
)

data class OptionalUi(val index: Int, val label: String, val enabled: Boolean)

class SetupViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val prefs = c.prefs

    private val _state = MutableStateFlow(SetupUiState(integrations = c.launchers.all.map { it.id to it.name }))
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    private var catalog: EsDeCatalog? = null
    private var candidates: Map<String, List<EmulatorCandidate>> = emptyMap()
    private var roms: Map<String, List<File>> = emptyMap()
    private val detected = mutableMapOf<String, String>()
    /** Per profile: each layout's default location, and the guess. Computed off the main thread. */
    private val locationInfo = mutableMapOf<String, Pair<List<SaveLocation>, LocationGuess>>()

    init {
        viewModelScope.launch { reload() }
        c.profiles.all().onEach { rebuild() }.launchIn(viewModelScope)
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

    // ---- loading ------------------------------------------------------------------------------

    private suspend fun reload() {
        _state.update { it.copy(loading = true) }
        val esdeDir = prefs.esdeDir.first()
        val romDir = prefs.romDir.first()
        val problem = withContext(Dispatchers.IO) {
            val cat = runCatching { c.esdeCatalog }.getOrElse {
                Log.e(TAG, "Reading ES-DE failed", it)
                return@withContext "ES-DE (org.es_de.frontend) is not installed or could not be read."
            }
            catalog = cat
            val apps = c.detector.installedApps()
            roms = cat.systems.associate { it.name to romsOf(File(it.path.replace("%ROMPATH%", romDir)), it.extensions) }
                .filterValues { it.isNotEmpty() }
            candidates = cat.systems.filter { it.name in roms }
                .associate { it.name to c.detector.detect(cat, it, apps) }
            candidates.forEach { (sys, list) ->
                Log.e(TAG, "Detected $sys (${roms[sys]?.size} ROMs): " + list.joinToString {
                    "${it.esdeLabel}=${it.match}:${it.component.flattenToShortString()}:${it.definition?.id}"
                })
            }
            _state.update { it.copy(apps = apps) }
            when {
                !File(esdeDir, "gamelists").isDirectory && !File(esdeDir, "settings").isDirectory ->
                    "$esdeDir doesn't look like the ES-DE folder (no gamelists or settings inside)."
                roms.isEmpty() -> "No ROMs found under $romDir."
                else -> null
            }
        }
        _state.update {
            it.copy(loading = false, esdeDir = esdeDir, romDir = romDir, slotsDir = prefs.slotsDir.first(), problem = problem,
                launchDelayMs = prefs.launchDelayMs.first())
        }
        c.profiles.allNow().forEach(::refreshDetection)
        // The config is written into the ES-DE folder; if it isn't there (folder changed, or ES-DE
        // reinstalled), ES-DE won't offer our emulators until it's written again.
        val missing = c.profiles.allNow().any { it.matchKind != MatchKind.MANUAL.name } && !c.esde.config.isWritten()
        _state.update { it.copy(configMissing = missing) }
        rebuild()
    }

    private fun romsOf(dir: File, extensions: Set<String>): List<File> =
        if (!dir.isDirectory) emptyList()
        else dir.walkTopDown().maxDepth(3)
            .filter { it.isFile && ".${it.extension.lowercase()}" in extensions }
            .sortedBy { it.name.lowercase() }.toList()

    /** Merge detected candidates with saved profiles into the per-system UI model. */
    private suspend fun rebuild() {
        val cat = catalog ?: return
        val profiles = c.profiles.allNow().associateBy { it.id }
        val systems = cat.systems.filter { it.name in roms }.mapNotNull { sys ->
            val cands = candidates[sys.name].orEmpty()
            // Launch-wizard profiles (other launchers) aren't ES-DE's: listed under Other launchers.
            val extra = profiles.values.filter { p ->
                p.system == sys.name && p.matchKind != MatchKind.MANUAL.name && cands.none { it.profileId == p.id }
            }
            val options = cands.map { cand -> option(cand, profiles[cand.profileId]) } +
                extra.map { option(null, it) }
            if (options.isEmpty()) null
            else SystemUi(sys.name, sys.fullName, roms[sys.name]!!.size, options)
        }
        _state.update { it.copy(systems = systems) }
    }

    private fun option(cand: EmulatorCandidate?, p: ProfileEntity?): OptionUi {
        val system = cand?.system ?: p!!.system
        val def = (p?.definitionId?.let(c.definitions::get)) ?: cand?.definition
        val match = cand?.match ?: p?.matchKind?.let(MatchKind::valueOf)
        val layout = p?.let { def?.layout(it.layoutId) }
        return OptionUi(
            profileId = cand?.profileId ?: p!!.id,
            esdeLabel = p?.esdeLabel ?: cand!!.esdeLabel,
            title = p?.sourceLabel ?: cand!!.sourceLabel,
            appLabel = cand?.appLabel ?: p!!.targetComponent.substringBefore('/'),
            note = when (match) {
                MatchKind.FORK -> "Detected as a build of this emulator"
                MatchKind.GENERIC -> "Generic: ES-DE sends the ROM file to the app"
                else -> null
            },
            enabled = p != null,
            definitionName = def?.name,
            definitionChoices = if (match == MatchKind.GENERIC)
                c.definitions.all().filter { it.supportsSystem(system) }.map { it.id to it.name } else emptyList(),
            folder = if (p != null && def != null) describe(def, SaveLocation(p.layoutId, p.baseDir), system) else null,
            locations = if (p != null && def != null) locationChoices(def, p) else emptyList(),
            canBrowse = def?.layouts?.any { !it.isPerRom } == true,
            optionals = layout?.entries?.withIndex()?.filter { it.value.optionalLabel != null }
                ?.map { (i, e) -> OptionalUi(i, e.optionalLabel!!, i in p?.enabledOptionalSet.orEmpty()) }.orEmpty(),
            detected = p?.let { detected[it.id] }
        )
    }

    /** The "Change" menu: each layout at its default folder, plus the guess if it's none of those. */
    private fun locationChoices(def: EmulatorDefinition, p: ProfileEntity): List<LocationChoiceUi> {
        val (defaults, guess) = locationInfo[p.id] ?: return emptyList()
        fun choice(loc: SaveLocation, label: String) = LocationChoiceUi(
            layoutId = loc.layoutId, baseDir = loc.baseDir, label = label,
            preview = describe(def, loc, p.system),
            selected = loc.layoutId == p.layoutId && loc.baseDir == p.baseDir,
            detected = guess.reason.takeIf { guess.location == loc && guess.reason != "default" }
        )
        val label = { loc: SaveLocation -> def.layout(loc.layoutId)?.label ?: loc.layoutId }
        return defaults.map { choice(it, label(it)) } +
            listOfNotNull(guess.location.takeIf { it !in defaults }?.let { choice(it, label(it)) })
    }

    /** A location for display; a per-ROM one shows an example ROM's folder. */
    private fun describe(def: EmulatorDefinition, loc: SaveLocation, system: String): String {
        if (def.layout(loc.layoutId)?.isPerRom != true) return loc.baseDir
        val example = roms[system]?.firstOrNull()?.let { RomIdentity(it, system).expand(loc.baseDir) }
        return "Next to each ROM" + (example?.let { ", e.g. $it" } ?: "")
    }

    // ---- profile edits ------------------------------------------------------------------------

    fun setEnabled(profileId: String, enabled: Boolean) = viewModelScope.launch {
        if (!enabled) {
            c.profiles.delete(profileId)
        } else {
            val cand = candidates.values.flatten().firstOrNull { it.profileId == profileId } ?: return@launch
            val def = cand.definition ?: return@launch message("SaveSlots doesn't know where ${cand.sourceLabel} keeps saves yet.")
            save(guessed(def, ProfileEntity(
                id = cand.profileId, system = cand.system, esdeLabel = cand.esdeLabel,
                sourceLabel = cand.sourceLabel, command = cand.command,
                targetComponent = cand.component.flattenToString(), matchKind = cand.match.name,
                definitionId = def.id, layoutId = def.layouts.first().id, baseDir = ""
            ), cand.defaultBase))
        }
        _state.update { it.copy(needsWrite = true) }
    }

    /** [p] with its save location set to SaveSlots' best guess (see [SaveLocationGuesser]). */
    private suspend fun guessed(def: EmulatorDefinition, p: ProfileEntity, esdeDefaultBase: String? = null): ProfileEntity {
        val g = withContext(Dispatchers.IO) { c.locationGuesser.guess(def, p, roms[p.system].orEmpty(), esdeDefaultBase) }
        Log.e(TAG, "Save location for ${p.id}: ${g.location} (${g.reason})")
        return p.copy(layoutId = g.location.layoutId, baseDir = g.location.baseDir, enabledOptional = "")
    }

    fun setDefinition(profileId: String, definitionId: String) = viewModelScope.launch {
        val p = c.profiles.get(profileId) ?: return@launch
        val def = c.definitions.get(definitionId) ?: return@launch
        save(guessed(def, p.copy(definitionId = definitionId)))
    }

    /** A choice from the save-folder menu. */
    fun setLocation(profileId: String, layoutId: String, baseDir: String) = edit(profileId) { p ->
        if (p.layoutId == layoutId) p.copy(baseDir = baseDir)
        else p.copy(layoutId = layoutId, baseDir = baseDir, enabledOptional = "")
    }

    /** A browsed folder; a per-ROM layout has no single folder, so it switches to one that has. */
    fun setBaseDir(profileId: String, dir: String) = edit(profileId) { p ->
        val layout = c.definitions.get(p.definitionId)?.layoutForFolder(p.layoutId) ?: return@edit p
        if (layout.id == p.layoutId) p.copy(baseDir = dir)
        else p.copy(layoutId = layout.id, baseDir = dir, enabledOptional = "")
    }

    fun setOptional(profileId: String, index: Int, on: Boolean) = edit(profileId) { p ->
        val set = if (on) p.enabledOptionalSet + index else p.enabledOptionalSet - index
        p.copy(enabledOptional = set.sorted().joinToString(","))
    }

    /** Add an app the detector didn't list (e.g. a renamed custom build) to [system]. */
    fun addApp(system: String, pkg: String) = viewModelScope.launch {
        val cat = catalog ?: return@launch
        val sys = cat.system(system) ?: return@launch
        val taken = (candidates[system].orEmpty().map { it.slug } +
            c.profiles.allNow().filter { it.system == system }.map { it.id.substringAfter('/') }).toSet()
        val cand = withContext(Dispatchers.IO) { c.detector.resolveApp(cat, sys, pkg, taken) }
            ?: return@launch message("That app doesn't declare that it can open ROM files, so ES-DE can't launch it.")
        val def = cand.definition ?: c.definitions.all().firstOrNull { it.supportsSystem(system) }
            ?: return@launch message("No save definition supports ${sys.fullName}. Add one as XML in SaveSlots/emulators.")
        save(guessed(def, ProfileEntity(
            id = cand.profileId, system = system, esdeLabel = cand.esdeLabel, sourceLabel = cand.sourceLabel,
            command = cand.command, targetComponent = cand.component.flattenToString(), matchKind = cand.match.name,
            definitionId = def.id, layoutId = def.layouts.first().id, baseDir = ""
        )))
        _state.update { it.copy(needsWrite = true) }
        message("Added ${cand.appLabel} to ${sys.fullName} as ${cand.esdeLabel} (${cand.match.name.lowercase()} match).")
    }

    private fun edit(profileId: String, change: (ProfileEntity) -> ProfileEntity) = viewModelScope.launch {
        val p = c.profiles.get(profileId) ?: return@launch
        save(change(p))
    }

    private suspend fun save(p: ProfileEntity) {
        c.profiles.upsert(p)
        refreshDetection(p)
        rebuild()
    }

    /**
     * Count how many of the system's ROMs already have a save where this profile looks, and work
     * out the save-folder menu (each layout's default, and the guess).
     */
    private fun refreshDetection(p: ProfileEntity) {
        val def = c.definitions.get(p.definitionId) ?: return
        val list = roms[p.system] ?: return
        val esdeDefaultBase = candidates[p.system]?.firstOrNull { it.profileId == p.id }?.defaultBase
        viewModelScope.launch {
            locationInfo[p.id] = withContext(Dispatchers.IO) {
                c.locationGuesser.defaults(def, p, esdeDefaultBase) to c.locationGuesser.guess(def, p, list, esdeDefaultBase)
            }
            val text = withContext(Dispatchers.IO) {
                var found = 0
                var unreadable = 0
                for (rom in list) {
                    try {
                        val entries = c.saveSets.resolve(p, def, RomIdentity(rom, p.system))
                        if (entries.any { it.liveFiles().isNotEmpty() }) found++
                    } catch (e: SaveResolveException) {
                        unreadable++
                    }
                }
                buildString {
                    append("Existing saves found for $found of ${list.size} games")
                    if (unreadable > 0) append(" · $unreadable unsupported ROM format(s)")
                }
            }
            detected[p.id] = text
            rebuild()
        }
    }

    // ---- folders, settings, writing -----------------------------------------------------------

    fun setEsdeDir(path: String) = viewModelScope.launch {
        prefs.setEsdeDir(path)
        reload()
        if (_state.value.problem == null && _state.value.configMissing)
            message("ES-DE in this folder doesn't know SaveSlots yet. Press \"Write ES-DE configuration\", then restart ES-DE.")
    }

    fun setRomDir(path: String) = viewModelScope.launch { prefs.setRomDir(path); reload() }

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

    /** Writes the profiles into ES-DE's config (the built-in launcher integration). */
    fun writeConfig() = viewModelScope.launch {
        if (catalog == null) return@launch   // ES-DE couldn't be read; setup shows why
        val result = runCatching { c.esde.config.write(c.profiles.allNow()) }.getOrElse { e ->
            Log.e(TAG, "Writing ES-DE config failed", e)
            return@launch message("Could not write ES-DE configuration: ${e.message}")
        }
        _state.update { it.copy(needsWrite = false, configMissing = false) }
        message(result)
    }

    /** Forget a launch-wizard setup; the next launch from there runs the wizard again. */
    fun removeRule(key: String) = viewModelScope.launch { c.launchRules.remove(key) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
