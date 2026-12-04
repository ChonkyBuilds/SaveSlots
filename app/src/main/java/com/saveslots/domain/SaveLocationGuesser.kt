package com.saveslots.domain

import android.util.Log
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.EmulatorDefinition.Companion.CORE_VAR
import com.saveslots.data.model.SaveLayout
import java.io.File

/** Where an emulator setup looks for saves: one of its definition's layouts, with the base folder. */
data class SaveLocation(val layoutId: String, val baseDir: String)

/** The location SaveSlots believes the emulator uses, and why. */
data class LocationGuess(val location: SaveLocation, val reason: String)

/**
 * Works out where an emulator app keeps a platform's saves: each layout's default folder, and a
 * best guess used for a new emulator setup (and marked in the "Change" menu). Knows nothing about
 * launchers: it goes by the app's package. Does file IO.
 *
 * The guess, most reliable first:
 * 1. The emulator's own settings (RetroArch: the retroarch.cfg in its app folder, if readable):
 *    its save folder and sort-by-core switch.
 * 2. The location where most of the platform's ROMs already have a save.
 * 3. The definition's first layout.
 *
 * Base folders keep `{core}`: which core a game uses is only known when it's launched
 * ([resolveCore]).
 */
class SaveLocationGuesser(private val saveSets: SaveSetManager) {

    /** Each layout's default location for the app [savesLike] (see EmulatorSetupEntity.savesLike). */
    fun defaults(def: EmulatorDefinition, savesLike: String): List<SaveLocation> =
        def.layouts.map { layout -> SaveLocation(layout.id, def.defaultBase(layout, savesLike)) }

    fun guess(def: EmulatorDefinition, packageName: String, savesLike: String, system: String, roms: List<File>): LocationGuess {
        val defaults = defaults(def, savesLike)
        fromRetroArchSettings(def, packageName)?.let { return it }
        mostExistingSaves(def, system, roms, defaults)?.let { return it }
        return LocationGuess(defaults.first(), "default")
    }

    /**
     * `{core}` becomes the folder RetroArch sorts [core]'s saves into. RetroArch names it after
     * the name the core reports, which the definition's table may not match exactly, so an
     * existing folder with a matching name wins. No core known: the level is dropped.
     */
    fun resolveCore(def: EmulatorDefinition, base: String, core: String?): String {
        if (CORE_VAR !in base) return base
        if (core == null) return base.replace("/$CORE_VAR", "").replace(CORE_VAR, "")
        val name = def.cores[core] ?: core
        fun norm(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
        val existing = File(base.substringBefore(CORE_VAR)).listFiles()
            ?.firstOrNull { it.isDirectory && norm(it.name) in setOf(norm(name), norm(core)) }?.name
        return base.replace(CORE_VAR, existing ?: name)
    }

    /**
     * RetroArch keeps its settings in retroarch.cfg in its app folder (where ES-DE's commands
     * point it too). Returns null when that can't be read (Android may hide other apps'
     * Android/data folders) or describes a setup no layout matches (saves next to the ROM is
     * fine; sorted by content folder isn't).
     */
    private fun fromRetroArchSettings(def: EmulatorDefinition, packageName: String): LocationGuess? {
        if (def.cores.isEmpty()) return null   // not RetroArch
        val path = "/storage/emulated/0/Android/data/$packageName/files/retroarch.cfg"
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
        return LocationGuess(SaveLocation(layout.id, if (sorted) "$dir/$CORE_VAR" else dir), reason)
    }

    private fun mostExistingSaves(
        def: EmulatorDefinition, system: String, roms: List<File>, choices: List<SaveLocation>
    ): LocationGuess? {
        var best: Pair<SaveLocation, Int>? = null
        for (loc in choices) {
            val found = countExisting(def, loc, system, roms)
            if (found > (best?.second ?: 0)) best = loc to found
        }
        return best?.let { (loc, n) -> LocationGuess(loc, "existing saves for $n game${if (n == 1) "" else "s"}") }
    }

    /**
     * How many of [roms] have a save at [loc]. A per-core folder (`{core}`) counts a save in any
     * core's folder; a ROM whose variables can't be read counts as none.
     */
    fun countExisting(def: EmulatorDefinition, loc: SaveLocation, system: String, roms: List<File>): Int {
        val bases = if (CORE_VAR in loc.baseDir) existingCoreFolders(loc.baseDir) else listOf(loc.baseDir)
        return roms.count { rom -> bases.any { hasSave(def, loc.layoutId, it, rom, system) } }
    }

    /**
     * The folders a per-core location ([loc] with `{core}`) stands for, for display: each of
     * [cores] (libretro core ids, from the platform's launch options) resolved as a launch would
     * ([resolveCore]); with none, the core folders that already hold one of [roms]' saves. Empty
     * if neither is known (a location without `{core}`: just its own folder).
     */
    fun coreFolders(def: EmulatorDefinition, loc: SaveLocation, cores: Collection<String>, system: String, roms: List<File>): List<String> {
        if (CORE_VAR !in loc.baseDir) return listOf(loc.baseDir)
        if (cores.isNotEmpty()) return cores.map { resolveCore(def, loc.baseDir, it) }.distinct().sorted()
        return existingCoreFolders(loc.baseDir).filter { base -> roms.any { hasSave(def, loc.layoutId, base, it, system) } }.sorted()
    }

    /** `{core}` replaced by each folder that exists in its place. */
    private fun existingCoreFolders(base: String): List<String> =
        File(base.substringBefore(CORE_VAR)).listFiles { f -> f.isDirectory }.orEmpty().map { base.replace(CORE_VAR, it.name) }

    /** Whether [rom] has a save in [base] (a concrete folder) with layout [layoutId]; false if it can't be told. */
    private fun hasSave(def: EmulatorDefinition, layoutId: String, base: String, rom: File, system: String): Boolean {
        val layout = def.layout(layoutId) ?: return false
        return runCatching {
            saveSets.resolve(SaveStrategy(def, layout, base, emptySet()), RomIdentity(rom, system)).any { it.liveFiles().isNotEmpty() }
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "SaveSlots"
        private val SETTING = Regex("""\s*(\w+)\s*=\s*"(.*)"\s*""")
    }
}

/** Layout a browsed folder applies to: the current one unless it's per-ROM (no single folder). */
fun EmulatorDefinition.layoutForFolder(currentLayoutId: String): SaveLayout? =
    layout(currentLayoutId)?.takeUnless { it.isPerRom } ?: layouts.firstOrNull { !it.isPerRom }
