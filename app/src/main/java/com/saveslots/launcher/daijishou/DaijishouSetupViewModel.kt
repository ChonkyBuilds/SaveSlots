package com.saveslots.launcher.daijishou

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.EmulatorSetupEntity
import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DaijishouSetupState(
    val loading: Boolean = true,
    val platforms: List<DjPlatformUi> = emptyList(),
    /** Where the platform files go. */
    val dir: String = "",
    /** The files there differ from the launch options (or are missing). */
    val needsWrite: Boolean = false,
    val mode: DaijishouPlatformWriter.Mode = DaijishouPlatformWriter.Mode.SEPARATE,
    val message: String? = null            // for setup's message dialog (SetupHost.showMessage)
)

/** A Daijishō platform with the installed emulators it has players for. */
data class DjPlatformUi(val id: String, val name: String, val options: List<DjOptionUi>) {
    val enabledCount get() = options.count { it.enabled }
}

/** One of Daijishō's players, offered through SaveSlots or not. */
data class DjOptionUi(
    val profileId: String,
    val title: String,                     // e.g. "Drastic", "RetroArch 64 - melonds"
    val appLabel: String,
    val enabled: Boolean,
    /** Where its saves are (from the emulator setup), or what SaveSlots knows about it. */
    val saves: String,
    /** The save location is SaveSlots' guess, or unknown: worth a look on the Emulators page. */
    val savesAttention: Boolean
)

/**
 * Daijishō's setup page ([DaijishouSetup]): offers each installed emulator Daijishō has a player
 * for, per platform, as a SaveSlots launch option, and writes the platform files to import. Where
 * an emulator keeps saves isn't set here: ticking one uses (or makes, from SaveSlots' guess) its
 * emulator setup, which Setup → Emulators shows and changes.
 */
class DaijishouSetupViewModel(app: Application) : AndroidViewModel(app) {

    private val c = app as SaveSlotsApp
    private val dj = c.launchers.byId(DaijishouPlatformWriter.LAUNCHER_ID) as DaijishouIntegration

    private val _state = MutableStateFlow(DaijishouSetupState())
    val state: StateFlow<DaijishouSetupState> = _state.asStateFlow()

    /** Per Daijishō platform: its players whose app is installed. */
    private var candidates: List<Pair<DaijishouPlatform, List<DaijishouPlayer>>> = emptyList()
    private var appLabels: Map<String, String> = emptyMap()
    /** Platforms with a launch option when the page loaded: listed first (not re-sorted on each tick). */
    private var inUse: Set<String> = emptySet()

    init {
        viewModelScope.launch { reload() }
        combine(c.launcherProfiles.all(), c.emulatorSetups.all()) { _, _ -> }
            .onEach { rebuild() }
            .launchIn(viewModelScope)
    }

    /** Re-reads the installed apps (e.g. when the setup wizard shows this after restoring settings). */
    fun refresh() = viewModelScope.launch { reload() }

    private suspend fun reload() {
        _state.update { it.copy(loading = true) }
        withContext(Dispatchers.IO) {
            val apps = c.installedApps.all()
            appLabels = apps.associate { it.packageName to it.label }
            candidates = runCatching { dj.catalog.platforms }.getOrElse {
                Log.e(TAG, "Reading the Daijishō platforms failed", it); emptyList()
            }.map { p -> p to p.players.filter { it.component?.packageName in appLabels } }
            val ids = mine().map { it.id }
            inUse = candidates.map { it.first }
                .filter { p -> ids.any { it.startsWith(DaijishouPlatformWriter.profilePrefix(p)) } }.map { it.uniqueId }.toSet()
        }
        _state.update { it.copy(loading = false, dir = dj.dir().path) }
        rebuild()
    }

    private suspend fun mine() = c.launcherProfiles.allNow().filter { it.launcherId == DaijishouPlatformWriter.LAUNCHER_ID }

    /** Merges the installed players with the saved launch options into the per-platform UI model. */
    private suspend fun rebuild() {
        if (_state.value.loading) return
        val profiles = mine().associateBy { it.id }
        val setups = c.emulatorSetups.allNow().associateBy { it.platform to it.packageName }
        val platforms = candidates.mapNotNull { (platform, players) ->
            val offered = players.map { DaijishouPlatformWriter.profileId(platform, it) }.toSet()
            // Launch options whose app was uninstalled since: still listed, so they can be turned off.
            val gone = profiles.values.filter { it.id.startsWith(DaijishouPlatformWriter.profilePrefix(platform)) && it.id !in offered }
            val options = players.map { pl ->
                val id = DaijishouPlatformWriter.profileId(platform, pl)
                option(id, pl.title, platform.platform, pl.component!!.packageName, profiles[id], setups,
                    EmulatorDefinition.coreId(DaijishouPlatformWriter.emulatorArguments(pl).joinToString(" ")))
            } + gone.map { p ->
                option(p.id, p.sourceLabel, p.platform, p.packageName, p, setups, EmulatorDefinition.coreId(p.command))
            }
            if (options.isEmpty()) null else DjPlatformUi(platform.uniqueId, platform.name, options)
        }.sortedWith(compareBy({ it.id !in inUse }, { it.name.lowercase() }))
        _state.update {
            it.copy(platforms = platforms, mode = dj.mode(), needsWrite = !dj.isWritten(profiles.values.toList()))
        }
    }

    private fun option(
        id: String, title: String, platform: String, pkg: String, p: LauncherProfileEntity?,
        setups: Map<Pair<String, String>, EmulatorSetupEntity>, core: String?
    ): DjOptionUi {
        val setup = setups[platform to pkg]
        val def = setup?.let(c.emulatorSetups::definitionOf) ?: c.definitions.forPackage(pkg, platform)
        val (saves, attention) = when {
            setup == null && def != null -> "SaveSlots knows where ${def.name} keeps saves" to false
            setup == null -> "SaveSlots doesn't know where this app keeps saves: you pick each game's " +
                "save files the first time the game is launched" to false
            def == null -> "Game-specific saves: you pick each game's save files the first time the game is launched" to true
            else -> "Saves: ${describe(def, setup, core)}" +
                (if (setup.confirmed) "" else "\nSaveSlots' guess: check it in Setup → Emulators") to !setup.confirmed
        }
        return DjOptionUi(id, title, appLabels[pkg] ?: pkg, enabled = p != null, saves = saves,
            savesAttention = p != null && attention)
    }

    private fun describe(def: EmulatorDefinition, setup: EmulatorSetupEntity, core: String?): String =
        if (def.layout(setup.layoutId)?.isPerRom == true) "next to each ROM"
        else c.locationGuesser.resolveCore(def, setup.baseDir, core)

    fun setEnabled(profileId: String, enabled: Boolean) = viewModelScope.launch {
        if (!enabled) {
            c.launcherProfiles.delete(profileId)   // the emulator setup stays: other launchers may use it
            return@launch
        }
        val (platform, player) = candidates.firstNotNullOfOrNull { (pf, players) ->
            players.firstOrNull { DaijishouPlatformWriter.profileId(pf, it) == profileId }?.let { pf to it }
        } ?: return@launch
        val component = player.component ?: return@launch
        c.launcherProfiles.upsert(LauncherProfileEntity(
            id = profileId, launcherId = DaijishouPlatformWriter.LAUNCHER_ID, platform = platform.platform,
            sourceLabel = player.title,
            command = DaijishouPlatformWriter.emulatorArguments(player).joinToString("\n"),
            targetComponent = component.flattenToString(), matchKind = MATCH_KIND, savesLike = component.packageName
        ))
        c.emulatorSetups.ensure(platform.platform, component.packageName)
    }

    /** How the platform files add SaveSlots to Daijishō (the page asks first for [DaijishouPlatformWriter.Mode.REPLACE]). */
    fun setMode(mode: DaijishouPlatformWriter.Mode) = viewModelScope.launch {
        dj.setMode(mode)
        rebuild()
    }

    /**
     * Writes the platform files. [onWritten] gets the result message after it succeeded; with
     * [takeMessage] it isn't also shown as the page's message.
     */
    fun write(takeMessage: Boolean = false, onWritten: ((String) -> Unit)? = null) = viewModelScope.launch {
        val result = runCatching { dj.config.write(c.launcherProfiles.allNow()) }.getOrElse { e ->
            Log.e(TAG, "Writing the Daijishō platforms failed", e)
            return@launch message("Could not write the Daijishō platform files: ${e.message}")
        }
        rebuild()
        if (!takeMessage) message(result)
        onWritten?.invoke(result)
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    private companion object {
        const val TAG = "SaveSlots"
        /** How the launcher found the emulator: Daijishō's own player names its activity. */
        const val MATCH_KIND = "PLAYER"
    }
}
