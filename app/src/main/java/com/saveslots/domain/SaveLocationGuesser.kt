package com.saveslots.domain

import android.util.Log
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.EmulatorDefinition.Companion.CORE_VAR
import com.saveslots.data.model.SaveLayout
import java.io.File

/** Where a profile looks for saves: one of its definition's layouts, with the base folder resolved. */
data class SaveLocation(val layoutId: String, val baseDir: String)

/** The location SaveSlots believes the emulator uses, and why. */
data class LocationGuess(val location: SaveLocation, val reason: String)

/**
 * Works out where an emulator keeps its saves: each layout's default folder, and a best guess
 * used as a new profile's default (and marked in setup's "Change" menu). Does file IO.
 *
 * The guess, most reliable first:
 * 1. The emulator's own settings, when ES-DE's command names a RetroArch config file
 *    (`%EXTRA_CONFIGFILE%`) that can be read: its save folder and sort-by-core switch.
 * 2. The location where most of the system's ROMs already have a save.
 * 3. The definition's first layout.
 */
class SaveLocationGuesser(private val saveSets: SaveSetManager) {

    /** Each layout's default location for [p] (its command and target app). */
    fun defaults(def: EmulatorDefinition, p: ProfileEntity, esdeDefaultBase: String? = null): List<SaveLocation> =
        def.layouts.mapIndexed { i, layout ->
            // The ES-DE emulator's own default folder (e.g. Citra vs Azahar) replaces the first one.
            val base = esdeDefaultBase?.takeIf { i == 0 && !layout.isPerRom } ?: layout.base
            SaveLocation(layout.id, resolveCore(def, base, p.command))
        }

    fun guess(def: EmulatorDefinition, p: ProfileEntity, roms: List<File>, esdeDefaultBase: String? = null): LocationGuess {
        val defaults = defaults(def, p, esdeDefaultBase)
        fromRetroArchSettings(def, p)?.let { return it }
        mostExistingSaves(def, p, roms, defaults)?.let { return it }
        return LocationGuess(defaults.first(), "default")
    }

    /**
     * `{core}` becomes the folder RetroArch sorts the core's saves into. RetroArch names it after
     * the name the core reports, which the definition's table may not match exactly, so an
     * existing folder with a matching name wins. No core in the command: the level is dropped.
     */
    fun resolveCore(def: EmulatorDefinition, base: String, command: String): String {
        if (CORE_VAR !in base) return base
        val core = EmulatorDefinition.coreId(command) ?: return base.replace("/$CORE_VAR", "").replace(CORE_VAR, "")
        val name = def.cores[core] ?: core
        fun norm(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
        val existing = File(base.substringBefore(CORE_VAR)).listFiles()
            ?.firstOrNull { it.isDirectory && norm(it.name) in setOf(norm(name), norm(core)) }?.name
        return base.replace(CORE_VAR, existing ?: name)
    }

    /**
     * RetroArch keeps its settings in the retroarch.cfg that ES-DE's command passes. Returns null
     * when it can't be read (Android may hide other apps' Android/data folders) or describes a
     * setup no layout matches (saves next to the ROM, or sorted by content folder).
     */
    private fun fromRetroArchSettings(def: EmulatorDefinition, p: ProfileEntity): LocationGuess? {
        val path = CONFIG_FILE.find(p.command)?.groupValues?.get(1)
            ?.replace("%EXTERNALDATA%", "/storage/emulated/0")
            ?.replace("%ANDROIDPACKAGE%", p.targetComponent.substringBefore('/'))
            ?: return null
        val settings = runCatching { File(path).readLines() }
            .onFailure { Log.e(TAG, "Can't read $path: $it") }.getOrNull()
            ?.mapNotNull { SETTING.matchEntire(it)?.destructured?.let { (k, v) -> k to v } }?.toMap()
            ?: return null
        fun on(key: String, default: Boolean) = settings[key]?.let { it == "true" } ?: default
        val reason = "from RetroArch's settings"

        if (on("savefiles_in_content_dir", false)) {
            val perRom = def.layouts.firstOrNull { it.isPerRom } ?: return null
            return LocationGuess(SaveLocation(perRom.id, perRom.base), reason)
        }
        if (on("sort_savefiles_by_content_enable", false)) return null   // no layout for that
        // "default" or empty: RetroArch's built-in folder, which differs between builds.
        val dir = settings["savefile_directory"]?.takeUnless { it.isBlank() || it == "default" }?.trimEnd('/')
            ?: return null
        val sorted = on("sort_savefiles_enable", true)
        val layout = def.layouts.firstOrNull { !it.isPerRom && (CORE_VAR in it.base) == sorted } ?: return null
        val base = if (sorted) resolveCore(def, "$dir/$CORE_VAR", p.command) else dir
        return LocationGuess(SaveLocation(layout.id, base), reason)
    }

    private fun mostExistingSaves(
        def: EmulatorDefinition, p: ProfileEntity, roms: List<File>, choices: List<SaveLocation>
    ): LocationGuess? {
        var best: Pair<SaveLocation, Int>? = null
        for (loc in choices) {
            val probe = p.copy(layoutId = loc.layoutId, baseDir = loc.baseDir, enabledOptional = "")
            val found = roms.count { rom ->
                runCatching {
                    saveSets.resolve(probe, def, RomIdentity(rom, p.system)).any { it.liveFiles().isNotEmpty() }
                }.getOrDefault(false)
            }
            if (found > (best?.second ?: 0)) best = loc to found
        }
        return best?.let { (loc, n) -> LocationGuess(loc, "existing saves for $n game${if (n == 1) "" else "s"}") }
    }

    companion object {
        private const val TAG = "SaveSlots"
        private val CONFIG_FILE = Regex("""%EXTRA_CONFIGFILE%=(\S+)""")
        private val SETTING = Regex("""\s*(\w+)\s*=\s*"(.*)"\s*""")
    }
}

/** Layout a browsed folder applies to: the current one unless it's per-ROM (no single folder). */
fun EmulatorDefinition.layoutForFolder(currentLayoutId: String): SaveLayout? =
    layout(currentLayoutId)?.takeUnless { it.isPerRom } ?: layouts.firstOrNull { !it.isPerRom }
