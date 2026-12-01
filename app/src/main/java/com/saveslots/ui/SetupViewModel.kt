package com.saveslots.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.repository.SlotStore
import com.saveslots.domain.EmulatorCandidate
import com.saveslots.domain.EsDeCatalog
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
    val slotsFolderChoice: SlotStore.RootChange? = null   // asking how to change the slot folder
)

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
    val layouts: List<Pair<String, String>>,            // (id, label)
    val layoutId: String?,
    val baseDir: String?,                 // null when the layout is per-ROM ("next to the ROM")
    val optionals: List<OptionalUi>,
    val detected: String?
)

data class OptionalUi(val index: Int, val label: String, val enabled: Boolean)

class SetupViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val prefs = c.prefs

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    private var catalog: EsDeCatalog? = null
    private var candidates: Map<String, List<EmulatorCandidate>> = emptyMap()
    private var roms: Map<String, List<File>> = emptyMap()
    private val detected = mutableMapOf<String, String>()

    init {
        viewModelScope.launch { reload() }
        c.profiles.all().onEach { rebuild() }.launchIn(viewModelScope)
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
        val missing = c.profiles.allNow().isNotEmpty() && withContext(Dispatchers.IO) { !c.configWriter.isWritten(File(esdeDir)) }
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
            val extra = profiles.values.filter { p -> p.system == sys.name && cands.none { it.profileId == p.id } }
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
            layouts = def?.layouts?.map { it.id to it.label }.orEmpty(),
            layoutId = layout?.id,
            baseDir = if (layout?.isPerRom == false) p?.baseDir else null,
            optionals = layout?.entries?.withIndex()?.filter { it.value.optionalLabel != null }
                ?.map { (i, e) -> OptionalUi(i, e.optionalLabel!!, i in p?.enabledOptionalSet.orEmpty()) }.orEmpty(),
            detected = p?.let { detected[it.id] }
        )
    }

    // ---- profile edits ------------------------------------------------------------------------

    fun setEnabled(profileId: String, enabled: Boolean) = viewModelScope.launch {
        if (!enabled) {
            c.profiles.delete(profileId)
        } else {
            val cand = candidates.values.flatten().firstOrNull { it.profileId == profileId } ?: return@launch
            val def = cand.definition ?: return@launch message("SaveSlots doesn't know where ${cand.sourceLabel} keeps saves yet.")
            val layout = def.layouts.first()
            save(ProfileEntity(
                id = cand.profileId, system = cand.system, esdeLabel = cand.esdeLabel,
                sourceLabel = cand.sourceLabel, command = cand.command,
                targetComponent = cand.component.flattenToString(), matchKind = cand.match.name,
                definitionId = def.id, layoutId = layout.id,
                baseDir = cand.defaultBase?.takeUnless { layout.isPerRom } ?: layout.base
            ))
        }
        _state.update { it.copy(needsWrite = true) }
    }

    fun setDefinition(profileId: String, definitionId: String) = edit(profileId) { p ->
        val layout = c.definitions.get(definitionId)?.layouts?.firstOrNull() ?: return@edit p
        p.copy(definitionId = definitionId, layoutId = layout.id, baseDir = layout.base, enabledOptional = "")
    }

    fun setLayout(profileId: String, layoutId: String) = edit(profileId) { p ->
        val layout = c.definitions.get(p.definitionId)?.layout(layoutId) ?: return@edit p
        p.copy(layoutId = layoutId, baseDir = layout.base, enabledOptional = "")
    }

    fun setBaseDir(profileId: String, dir: String) = edit(profileId) { it.copy(baseDir = dir) }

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
        val layout = def.layouts.first()
        save(ProfileEntity(
            id = cand.profileId, system = system, esdeLabel = cand.esdeLabel, sourceLabel = cand.sourceLabel,
            command = cand.command, targetComponent = cand.component.flattenToString(), matchKind = cand.match.name,
            definitionId = def.id, layoutId = layout.id, baseDir = layout.base
        ))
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

    /** Count how many of the system's ROMs already have a save where this profile looks. */
    private fun refreshDetection(p: ProfileEntity) {
        val def = c.definitions.get(p.definitionId) ?: return
        val list = roms[p.system] ?: return
        viewModelScope.launch {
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

    fun writeConfig() = viewModelScope.launch {
        val cat = catalog ?: return@launch
        val profiles = c.profiles.allNow()
        val result = runCatching {
            withContext(Dispatchers.IO) { c.configWriter.write(File(_state.value.esdeDir), cat, profiles) }
        }.getOrElse { e ->
            Log.e(TAG, "Writing ES-DE config failed", e)
            return@launch message("Could not write ES-DE configuration: ${e.message}")
        }
        _state.update { it.copy(needsWrite = false, configMissing = false) }
        message(buildString {
            append("Wrote ${result.commands} emulator option(s) for ${result.systems} system(s) to ${result.systemsFile.parent}. ")
            if (result.backups.isNotEmpty()) append("Your previous files were backed up (${result.backups.joinToString { it.name }}). ")
            append("Quit and reopen ES-DE to apply. Then pick a saveslots_* entry as the alternative emulator for a system or game.")
        })
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
