package com.saveslots.launcher.esde

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.domain.EmulatorCandidate
import com.saveslots.domain.InstalledApp
import com.saveslots.domain.LocationGuess
import com.saveslots.domain.MatchKind
import com.saveslots.domain.RomIdentity
import com.saveslots.domain.SaveLocation
import com.saveslots.domain.SaveResolveException
import com.saveslots.domain.layoutForFolder
import com.saveslots.ui.LocationChoiceUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class EsDeSetupState(
    val loading: Boolean = true,
    val esdeDir: String = "",
    val romDir: String = "",
    val problem: String? = null,          // blocking issue (ES-DE missing, folder wrong)
    val systems: List<SystemUi> = emptyList(),
    val apps: List<InstalledApp> = emptyList(),
    val needsWrite: Boolean = false,      // profiles changed, or the config predates this version
    val configMissing: Boolean = false,   // esdeDir has no SaveSlots config (folder changed, ES-DE reset)
    val message: String? = null           // for setup's message dialog (SetupHost.showMessage)
)

data class SystemUi(val name: String, val fullName: String, val romCount: Int, val options: List<OptionUi>)

/** One emulator ES-DE can launch for a system, enabled as a profile or not. */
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
    val detected: String?,
    /** Re-enabled from ES-DE's config with a guessed save folder: worth checking. */
    val adopted: Boolean = false
)

data class OptionalUi(val index: Int, val label: String, val enabled: Boolean)

/**
 * ES-DE's setup page and status ([EsDeSetup]): reads ES-DE's catalog and the ROMs folder, offers
 * each installed emulator ES-DE can launch as a profile, and writes ES-DE's config.
 */
class EsDeSetupViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp

    private val _state = MutableStateFlow(EsDeSetupState())
    val state: StateFlow<EsDeSetupState> = _state.asStateFlow()

    private var catalog: EsDeCatalog? = null
    private var candidates: Map<String, List<EmulatorCandidate>> = emptyMap()
    private var roms: Map<String, List<File>> = emptyMap()
    private val detected = mutableMapOf<String, String>()
    /** Per profile: each layout's default location, and the guess. Computed off the main thread. */
    private val locationInfo = mutableMapOf<String, Pair<List<SaveLocation>, LocationGuess>>()
    /** Profiles [adoptWritten] re-enabled with a guessed save folder (until the user changes it). */
    private val adopted = mutableSetOf<String>()

    init {
        viewModelScope.launch { reload() }
        c.profiles.all().onEach { rebuild() }.launchIn(viewModelScope)
    }

    // ---- loading ------------------------------------------------------------------------------

    /** Re-reads ES-DE and the ROMs folder (e.g. when the setup wizard shows this after restoring settings). */
    fun refresh() = viewModelScope.launch { reload() }

    private suspend fun reload() {
        _state.update { it.copy(loading = true) }
        val esdeDir = c.esde.esdeDir().path
        val romDir = c.esde.romDir().path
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
        _state.update { it.copy(loading = false, esdeDir = esdeDir, romDir = romDir, problem = problem) }
        c.profiles.allNow().filter { it.launcherId == MINE }.forEach(::refreshDetection)
        // The config is written into the ES-DE folder; if it isn't there (folder changed, or ES-DE
        // reinstalled), ES-DE won't offer our emulators until it's written again. Config written by
        // an older SaveSlots lacks the launcher extra: rewriting it is due too.
        val hasProfiles = c.profiles.allNow().any { it.launcherId == MINE }
        val written = c.esde.config.isWritten()
        val outdated = written && !c.esde.configIsCurrent()
        _state.update { it.copy(configMissing = hasProfiles && !written, needsWrite = it.needsWrite || outdated) }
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
        val profiles = c.profiles.allNow().filter { it.launcherId == MINE }.associateBy { it.id }
        val systems = cat.systems.filter { it.name in roms }.mapNotNull { sys ->
            val cands = candidates[sys.name].orEmpty()
            // Profiles of other launchers (incl. the launch wizard's) aren't ES-DE's.
            val extra = profiles.values.filter { p ->
                p.system == sys.name && p.launcherId == MINE && cands.none { it.profileId == p.id }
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
            detected = p?.let { detected[it.id] },
            adopted = p != null && p.id in adopted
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
                definitionId = def.id, layoutId = def.layouts.first().id, baseDir = "", launcherId = MINE
            ), cand.defaultBase))
        }
        _state.update { it.copy(needsWrite = true) }
    }

    /** [p] with its save location set to SaveSlots' best guess (see SaveLocationGuesser). */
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
            definitionId = def.id, layoutId = def.layouts.first().id, baseDir = "", launcherId = MINE
        )))
        _state.update { it.copy(needsWrite = true) }
        message("Added ${cand.appLabel} to ${sys.fullName} as ${cand.esdeLabel} (${cand.match.name.lowercase()} match).")
    }

    private fun edit(profileId: String, change: (ProfileEntity) -> ProfileEntity) = viewModelScope.launch {
        val p = c.profiles.get(profileId) ?: return@launch
        adopted -= profileId   // the user has looked at it
        save(change(p))
    }

    /**
     * Setup wizard: every emulator SaveSlots' config in the ES-DE folder already names (e.g. from
     * before reinstalling) is enabled again, unless it's set up already (restored from SaveSlots'
     * config file, which also knows its save folder). Those get the guessed save folder, marked to
     * be checked. Waits for ES-DE to be read.
     */
    fun adoptWritten() = viewModelScope.launch {
        state.first { !it.loading }
        if (catalog == null) return@launch
        val existing = c.profiles.allNow().map { it.id }.toSet()
        val missing = c.esde.writtenProfileIds() - existing
        if (missing.isEmpty()) return@launch
        val all = candidates.values.flatten()
        val unknown = mutableListOf<String>()
        for (id in missing) {
            val cand = all.firstOrNull { it.profileId == id }
            val def = cand?.definition
            if (cand == null || def == null) { unknown += id; continue }
            save(guessed(def, ProfileEntity(
                id = cand.profileId, system = cand.system, esdeLabel = cand.esdeLabel,
                sourceLabel = cand.sourceLabel, command = cand.command,
                targetComponent = cand.component.flattenToString(), matchKind = cand.match.name,
                definitionId = def.id, layoutId = def.layouts.first().id, baseDir = "", launcherId = MINE
            ), cand.defaultBase))
            adopted += id
        }
        rebuild()
        if (unknown.isNotEmpty()) message(
            "ES-DE's configuration also names ${unknown.joinToString()}, but that emulator isn't installed " +
                "or has no games here. Add it again with \"Add another app\" if you still use it."
        )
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

    // ---- folders and writing ------------------------------------------------------------------

    fun setEsdeDir(path: String) = viewModelScope.launch {
        c.esde.setEsdeDir(path)
        reload()
        if (_state.value.problem == null && _state.value.configMissing)
            message("ES-DE in this folder doesn't know SaveSlots yet. Press \"Write ES-DE configuration\", then restart ES-DE.")
    }

    fun setRomDir(path: String) = viewModelScope.launch { c.esde.setRomDir(path); reload() }

    /**
     * Writes the profiles into ES-DE's config. [onWritten] gets the result message after it
     * succeeded; with [takeMessage] it isn't also shown as the page's message.
     */
    fun writeConfig(takeMessage: Boolean = false, onWritten: ((String) -> Unit)? = null) = viewModelScope.launch {
        if (catalog == null) return@launch   // ES-DE couldn't be read; the page shows why
        val result = runCatching { c.esde.config.write(c.profiles.allNow()) }.getOrElse { e ->
            Log.e(TAG, "Writing ES-DE config failed", e)
            return@launch message("Could not write ES-DE configuration: ${e.message}")
        }
        _state.update { it.copy(needsWrite = false, configMissing = false) }
        if (!takeMessage) message(result)
        onWritten?.invoke(result)
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    private companion object {
        const val TAG = "SaveSlots"
        /** The launcher id ES-DE's profiles carry. */
        const val MINE = EsDeConfigWriter.LAUNCHER_ID
    }
}
