package com.saveslots.launcher.esde

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.EmulatorSetupEntity
import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.domain.EmulatorCandidate
import com.saveslots.domain.InstalledApp
import com.saveslots.domain.MatchKind
import com.saveslots.domain.RomIdentity
import com.saveslots.domain.SaveResolveException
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

/** One emulator ES-DE can launch for a system, offered through SaveSlots or not. */
data class OptionUi(
    val profileId: String,
    val label: String,                    // e.g. "SaveSlots: DraStic (Standalone)"
    val title: String,                    // e.g. "DraStic (Standalone)"
    val appLabel: String,
    val note: String?,
    val enabled: Boolean,
    /** Where its saves are (from the emulator setup), or what SaveSlots knows about it. */
    val saves: String,
    /** The save location is SaveSlots' guess, or unknown: worth a look on the Emulators page. */
    val savesAttention: Boolean,
    val detected: String?
)

/**
 * ES-DE's setup page and status ([EsDeSetup]): reads ES-DE's catalog and the ROMs folder, offers
 * each installed emulator ES-DE can launch as a "SaveSlots: …" launch option, and writes ES-DE's
 * config. Where an emulator keeps saves isn't set here: ticking one uses (or makes, from
 * SaveSlots' guess) its emulator setup, which Setup → Emulators shows and changes.
 */
class EsDeSetupViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp

    private val _state = MutableStateFlow(EsDeSetupState())
    val state: StateFlow<EsDeSetupState> = _state.asStateFlow()

    private var catalog: EsDeCatalog? = null
    private var candidates: Map<String, List<EmulatorCandidate>> = emptyMap()
    private var roms: Map<String, List<File>> = emptyMap()
    /** Per platform + package: "Existing saves found for …", computed off the main thread. */
    private val detected = mutableMapOf<Pair<String, String>, String>()

    init {
        viewModelScope.launch { reload() }
        combine(c.launcherProfiles.all(), c.emulatorSetups.all()) { _, setups -> setups }
            .onEach { setups -> setups.forEach(::refreshDetection); rebuild() }
            .launchIn(viewModelScope)
    }

    // ---- loading ------------------------------------------------------------------------------

    /** Re-reads ES-DE and the ROMs folder (e.g. when the setup wizard shows this after restoring settings). */
    fun refresh() = viewModelScope.launch { c.esde.rescan(); reload() }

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
            roms = c.esde.romsBySystem()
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
        c.emulatorSetups.allNow().forEach(::refreshDetection)
        // The config is written into the ES-DE folder; if it isn't there (folder changed, or ES-DE
        // reinstalled), ES-DE won't offer our emulators until it's written again. Config written by
        // an older SaveSlots lacks the launcher extra: rewriting it is due too.
        val hasProfiles = mine().isNotEmpty()
        val written = c.esde.config.isWritten()
        val outdated = written && !c.esde.configIsCurrent()
        _state.update { it.copy(configMissing = hasProfiles && !written, needsWrite = it.needsWrite || outdated) }
        rebuild()
    }

    private suspend fun mine() = c.launcherProfiles.allNow().filter { it.launcherId == MINE }

    /** Merge detected candidates with saved profiles into the per-system UI model. */
    private suspend fun rebuild() {
        val cat = catalog ?: return
        val profiles = mine().associateBy { it.id }
        val setups = c.emulatorSetups.allNow().associateBy { it.platform to it.packageName }
        val systems = cat.systems.filter { it.name in roms }.mapNotNull { sys ->
            val cands = candidates[sys.name].orEmpty()
            val extra = profiles.values.filter { p -> p.platform == sys.name && cands.none { it.profileId == p.id } }
            val options = cands.map { cand -> option(cand, profiles[cand.profileId], setups) } +
                extra.map { option(null, it, setups) }
            if (options.isEmpty()) null
            else SystemUi(sys.name, sys.fullName, roms[sys.name]!!.size, options)
        }
        _state.update { it.copy(systems = systems) }
    }

    private fun option(
        cand: EmulatorCandidate?, p: LauncherProfileEntity?, setups: Map<Pair<String, String>, EmulatorSetupEntity>
    ): OptionUi {
        val system = cand?.system ?: p!!.platform
        val pkg = cand?.component?.packageName ?: p!!.packageName
        val match = cand?.match ?: p?.matchKind?.let { runCatching { MatchKind.valueOf(it) }.getOrNull() }
        val setup = setups[system to pkg]
        val def = setup?.let(c.emulatorSetups::definitionOf) ?: cand?.definition
        val (saves, attention) = when {
            setup == null && def != null -> "SaveSlots knows where ${def.name} keeps saves" to false
            setup == null -> "SaveSlots doesn't know where this app keeps saves: you pick each game's " +
                "save files the first time the game is launched" to false
            def == null -> "Game-specific saves: you pick each game's save files the first time the game is launched" to true
            else -> "Saves: ${describe(def, setup, system)}" +
                (if (setup.confirmed) "" else "\nSaveSlots' guess: check it in Setup → Emulators") to !setup.confirmed
        }
        return OptionUi(
            profileId = cand?.profileId ?: p!!.id,
            label = cand?.esdeLabel ?: EsDeConfigWriter.label(p!!.sourceLabel),
            title = p?.sourceLabel ?: cand!!.sourceLabel,
            appLabel = cand?.appLabel ?: pkg,
            note = when (match) {
                MatchKind.FORK -> "Detected as a build of this emulator"
                MatchKind.GENERIC -> "Generic: ES-DE sends the ROM file to the app"
                else -> null
            },
            enabled = p != null,
            saves = saves,
            savesAttention = p != null && attention,
            detected = if (p != null) detected[system to pkg] else null
        )
    }

    /** A setup's save folder for display; a per-ROM one shows an example ROM's folder. */
    private fun describe(def: EmulatorDefinition, setup: EmulatorSetupEntity, system: String): String {
        if (def.layout(setup.layoutId)?.isPerRom != true) return setup.baseDir.replace(EmulatorDefinition.CORE_VAR, "<core>")
        val example = roms[system]?.firstOrNull()?.let { runCatching { RomIdentity(it, system).expand(setup.baseDir) }.getOrNull() }
        return "next to each ROM" + (example?.let { ", e.g. $it" } ?: "")
    }

    // ---- launch options -----------------------------------------------------------------------

    fun setEnabled(profileId: String, enabled: Boolean) = viewModelScope.launch {
        if (!enabled) {
            c.launcherProfiles.delete(profileId)   // the emulator setup stays: other launchers may use it
        } else {
            val cand = candidates.values.flatten().firstOrNull { it.profileId == profileId } ?: return@launch
            enable(cand)
        }
        _state.update { it.copy(needsWrite = true) }
    }

    /** Saves [cand] as a launch option, and makes sure its app has an emulator setup for the system. */
    private fun profileOf(cand: EmulatorCandidate) = LauncherProfileEntity(
        id = cand.profileId, launcherId = MINE, platform = cand.system, label = cand.esdeLabel,
        sourceLabel = cand.sourceLabel, command = cand.command,
        targetComponent = cand.component.flattenToString(), matchKind = cand.match.name, savesLike = cand.savesLike
    )

    private suspend fun enable(cand: EmulatorCandidate) {
        c.launcherProfiles.upsert(profileOf(cand))
        c.emulatorSetups.ensure(cand.system, cand.component.packageName, cand.savesLike, roms[cand.system].orEmpty())
    }

    /** Add an app the detector didn't list (e.g. a renamed custom build) to [system]. */
    fun addApp(system: String, pkg: String) = viewModelScope.launch {
        val cat = catalog ?: return@launch
        val sys = cat.system(system) ?: return@launch
        val taken = (candidates[system].orEmpty().map { it.slug } +
            mine().filter { it.platform == system }.map { it.id.substringAfter('/') }).toSet()
        val cand = withContext(Dispatchers.IO) { c.detector.resolveApp(cat, sys, pkg, taken) }
            ?: return@launch message("That app doesn't declare that it can open ROM files, so ES-DE can't launch it.")
        enable(cand)
        _state.update { it.copy(needsWrite = true) }
        message("Added ${cand.appLabel} to ${sys.fullName} as ${cand.esdeLabel} (${cand.match.name.lowercase()} match).")
    }

    /**
     * Setup wizard: every emulator SaveSlots' config in the ES-DE folder already names (e.g. from
     * before reinstalling) is enabled again, unless it's there already (restored from SaveSlots'
     * config file). Their emulator setups, if new, are SaveSlots' guess, marked to be checked.
     * Waits for ES-DE to be read.
     */
    fun adoptWritten() = viewModelScope.launch {
        state.first { !it.loading }
        if (catalog == null) return@launch
        val existing = mine().map { it.id }.toSet()
        val written = c.esde.writtenCommands()
        val missing = written.keys - existing
        if (missing.isEmpty()) return@launch
        val all = candidates.values.flatten()
        val unknown = mutableListOf<String>()
        for (id in missing) {
            // Same id and the same command: the same emulator (see EsDeConfigWriter.sameLaunch).
            val cand = all.firstOrNull { it.profileId == id && c.esde.configWriter.sameLaunch(written.getValue(id), profileOf(it)) }
            if (cand == null) { unknown += id; continue }
            enable(cand)
        }
        rebuild()
        if (unknown.isNotEmpty()) message(
            "ES-DE's configuration also names ${unknown.joinToString()}, but SaveSlots can't find that emulator " +
                "here (not installed, no games, or ES-DE now launches it differently). Tick it again below, " +
                "or add it with \"Add another app\", if you still use it."
        )
    }

    /** Count how many of the system's ROMs already have a save where [setup] looks. */
    private fun refreshDetection(setup: EmulatorSetupEntity) {
        val list = roms[setup.platform] ?: return
        if (!setup.hasDefinition) return
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                // The core differs per launch option; any of the system's options will do for a count.
                val core = mine().firstOrNull { it.platform == setup.platform && it.packageName == setup.packageName }
                    ?.command?.let(EmulatorDefinition::coreId)
                val strategy = runCatching { c.emulatorSetups.strategy(setup, core) }.getOrNull() ?: return@withContext null
                var found = 0
                var unreadable = 0
                for (rom in list) {
                    try {
                        val entries = c.saveSets.resolve(strategy, RomIdentity(rom, setup.platform))
                        if (entries.any { it.liveFiles().isNotEmpty() }) found++
                    } catch (e: SaveResolveException) {
                        unreadable++
                    }
                }
                buildString {
                    append("Existing saves found for $found of ${list.size} games")
                    if (unreadable > 0) append(" · $unreadable unsupported ROM format(s)")
                }
            } ?: return@launch
            detected[setup.platform to setup.packageName] = text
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
        val result = runCatching {
            // Labels follow the current naming; the writer renames ES-DE's references along.
            val profiles = c.launcherProfiles.allNow()
            val labels = EsDeConfigWriter.labels(profiles.filter { it.launcherId == MINE })
            val current = profiles.map { p -> labels[p.id]?.takeIf { it != p.label }?.let { p.copy(label = it).also { c.launcherProfiles.upsert(it) } } ?: p }
            c.esde.config.write(current)
        }.getOrElse { e ->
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
