package com.saveslots.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.CoreOverrideEntity
import com.saveslots.data.db.EmulatorSetupEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.domain.InstalledApp
import com.saveslots.domain.LocationGuess
import com.saveslots.domain.RetroArchHistory
import com.saveslots.domain.RomIdentity
import com.saveslots.domain.SaveLocation
import com.saveslots.domain.layoutForFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class EmulatorsState(
    val loading: Boolean = true,
    val platforms: List<PlatformUi> = emptyList(),
    /** Platforms left out of [platforms] while [showAll] is off (no games for them in a launcher). */
    val hiddenPlatforms: Int = 0,
    val showAll: Boolean = false,
    /** Save definitions left out, and why (SaveSlots/emulators files with mistakes). */
    val problems: List<String> = emptyList(),
    val apps: List<InstalledApp> = emptyList(),
    /** Every platform an app can be added for: (name, display name). */
    val addPlatforms: List<Pair<String, String>> = emptyList(),
    val message: String? = null
)

data class PlatformUi(val name: String, val fullName: String, val romCount: Int, val rows: List<EmulatorRowUi>)

/** One app on one platform: what SaveSlots knows, and the setup if there is one. */
data class EmulatorRowUi(
    val platform: String,
    val packageName: String,
    val appLabel: String,
    val installed: Boolean,
    val definitionName: String?,          // null: SaveSlots doesn't know where it keeps saves
    val setUp: Boolean,
    val confirmed: Boolean,
    val folder: String?,                  // where saves are looked for (set up), or would be (the guess)
    val guessReason: String?,             // why SaveSlots thinks so
    val locations: List<LocationChoiceUi>,  // the "Change" menu (without Browse)
    val canBrowse: Boolean,
    val optionals: List<OptionalUi>,
    val detected: String?,
    /** An app with libretro cores (RetroArch): its setup in short ("one folder per core"), null otherwise. */
    val strategyLine: String? = null,
    /** …and its cores for the platform, each with where its saves are (empty while being worked out). */
    val cores: List<CoreRowUi> = emptyList()
)

/**
 * One libretro core of a RetroArch-style row: listed because ES-DE offers it for the platform
 * (the bundled snapshot; whether it's installed can't be seen), or because it's in use ([used]).
 */
data class CoreRowUi(
    val core: String,                     // core file id ("gambatte"), as launches name it
    val name: String,                     // RetroArch's name for it ("Gambatte")
    val folder: String,                   // where its saves are, short
    val saves: Int,                       // the platform's games with a save there
    /** The launcher whose launch option runs the platform with this core through SaveSlots ("ES-DE"), if any. */
    val launchedBy: String?,
    /** Known to be used: a launch option, RetroArch's history, or saves in its folder. Unused ones are folded away. */
    val used: Boolean,
    val overridden: Boolean,              // its own save setting, not the app's
    val locations: List<LocationChoiceUi> // its Change menu: first "same as the app's setting" (layoutId "")
)

data class OptionalUi(val index: Int, val label: String, val enabled: Boolean)

/**
 * Setup → Emulators: how each emulator app keeps each platform's saves (emulator setups), for
 * every launcher. Lists the installed apps SaveSlots' save definitions know, grouped by platform
 * (the platforms launchers have games for first), plus any app set up by hand. A setup made from
 * SaveSlots' guess (when a game was first launched, or an emulator ticked in a launcher's page)
 * is marked until the user confirms or changes it.
 */
class EmulatorsViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp

    private val _state = MutableStateFlow(EmulatorsState())
    val state: StateFlow<EmulatorsState> = _state.asStateFlow()

    private var apps: List<InstalledApp> = emptyList()
    private var inUse: Set<String> = emptySet()
    private var roms: Map<String, List<File>> = emptyMap()
    /** Per platform + package: each layout's default location and the guess. Computed off the main thread. */
    private val locationInfo = mutableMapOf<Pair<String, String>, Pair<List<SaveLocation>, LocationGuess>>()
    private val detected = mutableMapOf<Pair<String, String>, String>()
    /** Per platform + package: a per-core location's base folder → the folders it stands for (see [describe]). */
    private val coreFolders = mutableMapOf<Pair<String, String>, Map<String, List<String>>>()
    private val pending = mutableSetOf<Pair<String, String>>()
    /** Per platform + package, for apps with libretro cores: the core rows (see [coreRows]). */
    private val coreInfo = mutableMapOf<Pair<String, String>, List<CoreRowUi>>()

    init {
        viewModelScope.launch { reload() }
        c.emulatorSetups.all().onEach { rebuild() }.launchIn(viewModelScope)
        c.emulatorSetups.overrides().onEach { rebuild() }.launchIn(viewModelScope)
    }

    /** Re-reads installed apps, definitions and the launchers' games. */
    fun refresh() = viewModelScope.launch { reload() }

    private suspend fun reload() {
        _state.update { it.copy(loading = true) }
        withContext(Dispatchers.IO) {
            c.definitions.invalidate()
            apps = c.installedApps.all()
            inUse = c.launchers.all.flatMap { runCatching { it.platforms() }.getOrDefault(emptySet()) }.toSet()
            roms = inUse.associateWith { p -> c.launchers.all.flatMap { runCatching { it.roms(p) }.getOrDefault(emptyList()) } }
        }
        _state.update { it.copy(loading = false, apps = apps, problems = c.definitions.problems()) }
        rebuild()
    }

    fun setShowAll(on: Boolean) = viewModelScope.launch { _state.update { it.copy(showAll = on) }; rebuild() }

    private suspend fun rebuild() {
        if (_state.value.loading) return
        val setups = c.emulatorSetups.allNow()
        val defs = c.definitions.all()
        val labels = apps.associate { it.packageName to it.label }
        // Every platform an installed known app covers, or a setup exists for.
        val rowsByPlatform = linkedMapOf<String, MutableMap<String, EmulatorSetupEntity?>>()
        for (app in apps) for (def in defs.filter { it.app(app.packageName) != null })
            for (p in def.systems.filter { it != "*" }) rowsByPlatform.getOrPut(p) { linkedMapOf() }[app.packageName] = null
        for (s in setups) rowsByPlatform.getOrPut(s.platform) { linkedMapOf() }[s.packageName] = s

        val showAll = _state.value.showAll || inUse.isEmpty()
        val shown = rowsByPlatform.keys.filter { showAll || it in inUse || setups.any { s -> s.platform == it } }
        val platforms = shown.sortedWith(compareBy({ it !in inUse }, { name(it).lowercase() })).map { p ->
            val rows = rowsByPlatform[p]!!.map { (pkg, setup) ->
                row(p, pkg, labels[pkg], setup)
            }.sortedWith(compareBy({ !it.setUp }, { it.appLabel.lowercase() }))
            PlatformUi(p, name(p), roms[p]?.size ?: 0, rows)
        }
        val addable = (inUse + rowsByPlatform.keys + c.platforms.all).sortedWith(compareBy({ it !in inUse }, { name(it).lowercase() }))
        _state.update {
            it.copy(platforms = platforms, hiddenPlatforms = rowsByPlatform.size - shown.size,
                addPlatforms = addable.map { p -> p to name(p) })
        }
        // Work out guesses and save counts not known yet; each arrives with another rebuild.
        for (pl in platforms) for (r in pl.rows) {
            val key = r.platform to r.packageName
            if (key !in locationInfo && key !in pending && r.definitionName != null) computeLocations(r.platform, r.packageName)
        }
    }

    private fun name(platform: String) = c.platforms.displayName(platform)

    private fun row(platform: String, pkg: String, label: String?, setup: EmulatorSetupEntity?): EmulatorRowUi {
        val savesLike = setup?.savesLike ?: pkg
        val def = setup?.let(c.emulatorSetups::definitionOf)
            ?: if (setup == null) c.definitions.forPackage(pkg, platform) ?: c.definitions.forPackage(savesLike, platform) else null
        val info = locationInfo[platform to pkg]
        val layout = setup?.let { s -> def?.layout(s.layoutId) }
        val current = setup?.takeIf { it.hasDefinition }?.let { SaveLocation(it.layoutId, it.baseDir) }
        return EmulatorRowUi(
            platform = platform, packageName = pkg, appLabel = label ?: pkg,
            installed = label != null,
            definitionName = def?.name,
            setUp = setup != null,
            confirmed = setup?.confirmed == true,
            folder = when {
                current != null && def != null -> describe(def, current, platform, pkg)
                setup == null && def != null -> info?.second?.location?.let { describe(def, it, platform, pkg) }
                else -> null
            },
            guessReason = info?.second?.reason?.takeIf { it != "default" },
            locations = if (def != null && current != null && info != null) choices(def, current, info, platform, pkg) else emptyList(),
            canBrowse = def?.layouts?.any { !it.isPerRom } == true,
            optionals = layout?.entries?.withIndex()?.filter { it.value.optionalLabel != null }
                ?.map { (i, e) -> OptionalUi(i, e.optionalLabel!!, i in setup?.enabledOptionalSet.orEmpty()) }.orEmpty(),
            // Per-core rows show their own save counts.
            detected = detected[platform to pkg].takeIf { def?.cores.isNullOrEmpty() },
            strategyLine = def?.takeIf { it.cores.isNotEmpty() }
                ?.let { d -> (current ?: info?.second?.location)?.let { short(d, it) } },
            cores = if (def?.cores.isNullOrEmpty()) emptyList() else coreInfo[platform to pkg].orEmpty()
        )
    }

    /** A setup in short, for the line above a RetroArch-style row's cores. */
    private fun short(def: EmulatorDefinition, loc: SaveLocation): String = when {
        EmulatorDefinition.CORE_VAR in loc.baseDir -> "one folder per core"
        def.layout(loc.layoutId)?.isPerRom == true -> "next to each ROM"
        else -> "one folder: ${shortPath(loc.baseDir)}"
    }

    /** A concrete save folder for a core row: shared storage's prefix left out, per-ROM layouts in words. */
    private fun coreFolder(def: EmulatorDefinition, layoutId: String, base: String): String =
        if (def.layout(layoutId)?.isPerRom == true) "Next to each ROM" else shortPath(base)

    private fun shortPath(path: String) = path.removePrefix("/storage/emulated/0/")

    /**
     * A RetroArch-style row's cores: every core ES-DE offers for the platform on this app (the
     * bundled snapshot), plus any other one in use; those in use first (a launch option, then
     * RetroArch's history, then saves found in a core folder), the rest in ES-DE's order. Each
     * with where its saves are (its override, else [app]: the setup or, before there is one, the
     * guess) and how many of [roms] have a save there. Does file IO.
     */
    private suspend fun coreRows(
        def: EmulatorDefinition, platform: String, pkg: String, savesLike: String,
        app: SaveLocation, defaults: List<SaveLocation>, roms: List<File>
    ): List<CoreRowUi> {
        val g = c.locationGuesser
        val catalog = (c.platforms.cores(platform, pkg) + c.platforms.cores(platform, savesLike)).distinctBy { it.first }
        val launcherNames = c.launchers.all.associate { it.id to it.name }
        // The core a launch option loads is in its command (…/cores/gambatte_libretro_android.so).
        val launchedBy = c.launcherProfiles.allNow().filter { it.platform == platform && it.packageName == pkg }
            .mapNotNull { p -> EmulatorDefinition.coreId(p.command)?.let { it to (launcherNames[p.launcherId] ?: p.launcherId) } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, names) -> names.distinct().joinToString(", ") }
        val fromHistory = RetroArchHistory.coresFor(pkg, roms)
        val coreLayout = (listOf(app) + defaults).firstOrNull { EmulatorDefinition.CORE_VAR in it.baseDir }
        val fromSaves = coreLayout?.let { g.coreFolders(def, it, emptyList(), platform, roms) }.orEmpty()
            .map { coreIdOf(def, catalog, File(it).name) }
        val used = (launchedBy.keys + fromHistory + fromSaves).distinct()   // strongest evidence first
        val order = used + catalog.map { it.first }.filter { it !in used }
        val overrides = c.emulatorSetups.overridesNow()
            .filter { it.platform == platform && it.packageName == pkg }.associateBy { it.core }
        val appName = apps.firstOrNull { it.packageName == pkg }?.label ?: def.name

        return order.map { core ->
            val own = overrides[core]?.let { SaveLocation(it.layoutId, it.baseDir) }
            val loc = own ?: app
            val base = g.resolveCore(def, loc.baseDir, core)
            fun preview(l: SaveLocation) = coreFolder(def, l.layoutId, g.resolveCore(def, l.baseDir, core))
            CoreRowUi(
                core = core,
                name = def.cores[core] ?: catalog.firstOrNull { it.first == core }?.second ?: core,
                folder = coreFolder(def, loc.layoutId, base),
                saves = g.countExisting(def, SaveLocation(loc.layoutId, base), platform, roms),
                launchedBy = launchedBy[core],
                used = core in used,
                overridden = own != null,
                locations = listOf(LocationChoiceUi("", "", "Same as $appName's setting", preview(app), own == null, null)) +
                    (defaults + listOfNotNull(own)).distinct().map { d ->
                        LocationChoiceUi(d.layoutId, d.baseDir, def.layout(d.layoutId)?.label ?: d.layoutId,
                            preview(d), d == own, null)
                    }
            )
        }
    }

    /** The core a RetroArch save folder is named after: by RetroArch's names, else ES-DE's labels, else the folder name. */
    private fun coreIdOf(def: EmulatorDefinition, catalog: List<Pair<String, String>>, folder: String): String {
        fun norm(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
        return def.cores.entries.firstOrNull { norm(it.value) == norm(folder) }?.key
            ?: catalog.firstOrNull { norm(it.second) == norm(folder) }?.first
            ?: folder
    }

    /** The "Change" menu: each layout at its default folder, plus the guess and the current one if they're neither. */
    private fun choices(
        def: EmulatorDefinition, current: SaveLocation, info: Pair<List<SaveLocation>, LocationGuess>, platform: String,
        pkg: String
    ): List<LocationChoiceUi> {
        val (defaults, guess) = info
        val all = defaults + listOf(guess.location, current).filter { it !in defaults }.distinct()
        return all.map { loc ->
            LocationChoiceUi(
                layoutId = loc.layoutId, baseDir = loc.baseDir, label = def.layout(loc.layoutId)?.label ?: loc.layoutId,
                preview = describe(def, loc, platform, pkg),
                selected = loc == current,
                detected = guess.reason.takeIf { guess.location == loc && guess.reason != "default" }
            )
        }
    }

    /**
     * A location for display. A per-core one (RetroArch sorting saves by core) shows the actual
     * folders: those of the cores the platform's launch options use, else those already holding
     * saves, else the parent folder. A per-ROM one shows an example ROM's folder.
     */
    private fun describe(def: EmulatorDefinition, loc: SaveLocation, platform: String, pkg: String): String {
        if (EmulatorDefinition.CORE_VAR in loc.baseDir) {
            coreFolders[platform to pkg]?.get(loc.baseDir)?.takeIf { it.isNotEmpty() }?.let { return it.joinToString("\n") }
            return loc.baseDir.substringBefore("/" + EmulatorDefinition.CORE_VAR) + ", in a folder named after the core"
        }
        if (def.layout(loc.layoutId)?.isPerRom != true) return loc.baseDir
        val example = roms[platform]?.firstOrNull()
            ?.let { runCatching { RomIdentity(it, platform).expand(loc.baseDir.replace("/" + EmulatorDefinition.CORE_VAR, "")) }.getOrNull() }
        return "Next to each ROM" + (example?.let { ", e.g. $it" } ?: "")
    }

    /** The defaults and guess for one app on one platform, and how many games have saves where its setup looks. */
    private fun computeLocations(platform: String, pkg: String) {
        pending += platform to pkg
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val setup = c.emulatorSetups.get(platform, pkg)
                val savesLike = setup?.savesLike ?: pkg
                val def = setup?.let(c.emulatorSetups::definitionOf)
                    ?: c.definitions.forPackage(pkg, platform) ?: c.definitions.forPackage(savesLike, platform)
                    ?: return@withContext null
                val list = roms[platform].orEmpty()
                val info = c.locationGuesser.defaults(def, savesLike) to
                    c.locationGuesser.guess(def, pkg, savesLike, platform, list)
                val current = setup?.takeIf { it.hasDefinition }?.let { SaveLocation(it.layoutId, it.baseDir) }
                val count = current?.takeIf { list.isNotEmpty() }?.let { c.locationGuesser.countExisting(def, it, platform, list) }
                // The cores this app is launched with on the platform (their launch options' commands).
                val cores = c.launcherProfiles.allNow().filter { it.platform == platform && it.packageName == pkg }
                    .mapNotNull { EmulatorDefinition.coreId(it.command) }.toSet()
                val folders = (info.first + info.second.location + listOfNotNull(current))
                    .filter { EmulatorDefinition.CORE_VAR in it.baseDir }.distinct()
                    .associate { it.baseDir to c.locationGuesser.coreFolders(def, it, cores, platform, list) }
                val coreRows = if (def.cores.isEmpty()) emptyList()
                    else coreRows(def, platform, pkg, savesLike, current ?: info.second.location, info.first, list)
                Located(info, count, list.size, folders, coreRows)
            }
            pending -= platform to pkg
            if (result == null) return@launch
            val (info, count, total, folders, coreRows) = result
            locationInfo[platform to pkg] = info
            coreFolders[platform to pkg] = folders
            coreInfo[platform to pkg] = coreRows
            if (count != null) detected[platform to pkg] = "Existing saves found for $count of $total games"
            else detected.remove(platform to pkg)
            rebuild()
        }
    }

    // ---- changes ------------------------------------------------------------------------------

    /** Set an app up for a platform with SaveSlots' guess (confirmed: the user chose it). */
    fun setUp(platform: String, pkg: String) = viewModelScope.launch {
        val guessed = c.emulatorSetups.guessed(platform, pkg, pkg, roms[platform].orEmpty())
        save(guessed.copy(confirmed = true))
    }

    /** The guess is right. */
    fun confirm(platform: String, pkg: String) = edit(platform, pkg) { it }

    /** Forget the setup: the next launch guesses again. */
    fun remove(platform: String, pkg: String) = viewModelScope.launch {
        c.emulatorSetups.delete(platform, pkg)
        locationInfo.remove(platform to pkg); detected.remove(platform to pkg)
    }

    /** A choice from the save-folder menu. */
    fun setLocation(platform: String, pkg: String, layoutId: String, baseDir: String) = edit(platform, pkg) { s ->
        if (s.layoutId == layoutId) s.copy(baseDir = baseDir)
        else s.copy(layoutId = layoutId, baseDir = baseDir, enabledOptional = "")
    }

    /** A browsed folder; a per-ROM layout has no single folder, so it switches to one that has. */
    fun setBaseDir(platform: String, pkg: String, dir: String) = edit(platform, pkg) { s ->
        val layout = c.emulatorSetups.definitionOf(s)?.layoutForFolder(s.layoutId) ?: return@edit s
        if (layout.id == s.layoutId) s.copy(baseDir = dir)
        else s.copy(layoutId = layout.id, baseDir = dir, enabledOptional = "")
    }

    /**
     * A choice from a core's save-folder menu: its own layout + folder, or (empty [layoutId])
     * back to the app's setting. Makes the app's setup confirmed too: the user looked at it.
     */
    fun setCoreLocation(platform: String, pkg: String, core: String, layoutId: String, baseDir: String) =
        viewModelScope.launch {
            val setup = c.emulatorSetups.get(platform, pkg) ?: return@launch
            runCatching {
                if (layoutId.isEmpty() || (layoutId == setup.layoutId && baseDir == setup.baseDir))
                    c.emulatorSetups.removeOverride(platform, pkg, core)
                else c.emulatorSetups.setOverride(CoreOverrideEntity(platform, pkg, core, layoutId, baseDir))
            }.onFailure { Log.e(TAG, "Saving the core's save setting failed", it) }
            if (!setup.confirmed) c.emulatorSetups.upsert(setup.copy(confirmed = true))
            locationInfo.remove(platform to pkg)   // recount where it looks now
            rebuild()
        }

    /** A browsed folder for one core; a per-ROM layout has no single folder, so it switches to one that has. */
    fun setCoreBaseDir(platform: String, pkg: String, core: String, dir: String) = viewModelScope.launch {
        val setup = c.emulatorSetups.get(platform, pkg) ?: return@launch
        val layout = c.emulatorSetups.definitionOf(setup)?.layoutForFolder(setup.layoutId) ?: return@launch
        setCoreLocation(platform, pkg, core, layout.id, dir)
    }

    fun setOptional(platform: String, pkg: String, index: Int, on: Boolean) = edit(platform, pkg) { s ->
        val set = if (on) s.enabledOptionalSet + index else s.enabledOptionalSet - index
        s.copy(enabledOptional = set.sorted().joinToString(","))
    }

    /** Save definitions an app SaveSlots doesn't know could be set up as (any platform's "*" ones too). */
    fun formatsFor(platform: String): List<Pair<String, String>> =
        c.definitions.all().filter { it.supportsSystem(platform) }.map { it.id to it.name }

    /**
     * Add an app SaveSlots doesn't list for [platform] (a fork, a renamed build, another emulator):
     * its saves like [definitionId]'s, or ("") picked per game in each game's menu.
     */
    fun addApp(platform: String, pkg: String, definitionId: String) = viewModelScope.launch {
        val def = definitionId.takeIf { it.isNotEmpty() }?.let(c.definitions::get)
        val s = if (def == null) EmulatorSetupEntity(platform, pkg, pkg, "", "", "", confirmed = true)
            else c.emulatorSetups.guessed(platform, pkg, pkg, roms[platform].orEmpty(), def).copy(confirmed = true)
        save(s)
        message("Added ${apps.firstOrNull { it.packageName == pkg }?.label ?: pkg} for ${name(platform)}." +
            if (def == null) " SaveSlots asks for each game's save files the first time the game is launched." else " Check its save folder.")
    }

    private fun edit(platform: String, pkg: String, change: (EmulatorSetupEntity) -> EmulatorSetupEntity) =
        viewModelScope.launch {
            val s = c.emulatorSetups.get(platform, pkg) ?: return@launch
            save(change(s).copy(confirmed = true))
        }

    private suspend fun save(s: EmulatorSetupEntity) {
        runCatching { c.emulatorSetups.upsert(s) }.onFailure { Log.e(TAG, "Saving the emulator setup failed", it) }
        locationInfo.remove(s.platform to s.packageName)   // recount saves where it looks now
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    private data class Located(
        val info: Pair<List<SaveLocation>, LocationGuess>, val count: Int?, val total: Int,
        val coreFolders: Map<String, List<String>>, val coreRows: List<CoreRowUi>
    )

    private companion object {
        const val TAG = "SaveSlots"
    }
}
