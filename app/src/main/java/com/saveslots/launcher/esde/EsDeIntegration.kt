package com.saveslots.launcher.esde

import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.data.model.GameInfo
import com.saveslots.launcher.LauncherConfig
import com.saveslots.launcher.LauncherIntegration
import com.saveslots.launcher.LauncherSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * ES-DE, the built-in launcher integration: game names and cover art from its gamelists and
 * downloaded media, and SaveSlots' "SaveSlots: …" alternative emulators written into its
 * custom_systems. (Setup's emulator discovery reads ES-DE's bundled catalog, [EsDeCatalog].)
 */
class EsDeIntegration(
    /** ES-DE's folder and ROMs folder (AppPreferences.launcher("esde")). */
    private val settings: LauncherSettings,
    /** ES-DE's bundled systems + find rules; throws if ES-DE isn't installed. */
    private val catalog: () -> EsDeCatalog
) : LauncherIntegration {

    override val id = EsDeConfigWriter.LAUNCHER_ID
    override val name = "ES-DE"

    private val metadataReader = EsDeMetadataReader { esdeDir().path }
    val configWriter = EsDeConfigWriter()

    override suspend fun metadata(rom: File, system: String): GameInfo? = metadataReader.find(rom, system)

    override val config = object : LauncherConfig {
        override suspend fun isWritten() = withContext(Dispatchers.IO) { configWriter.isWritten(esdeDir()) }

        override suspend fun write(profiles: List<LauncherProfileEntity>): String {
            val mine = profiles.filter { it.launcherId == id }
            val result = withContext(Dispatchers.IO) { configWriter.write(esdeDir(), catalog(), mine) }
            return buildString {
                append("Wrote ${result.commands} emulator option(s) for ${result.systems} system(s) to ${result.systemsFile.parent}. ")
                if (result.relabeled > 0) append("Games and systems already set to a renamed option were updated " +
                    "(${result.relabeled}). If ES-DE was open, write again after reopening it: it saves its " +
                    "game lists when it quits. ")
                if (result.backups.isNotEmpty()) append("Your previous files were backed up (${result.backups.joinToString { it.name }}). ")
                append("\n\n**Quit and reopen ES-DE to apply.**\n\n")   // ** **: stands out (DialogText)
                append("Then pick a \"SaveSlots: …\" entry as the alternative emulator for a system or game.")
            }
        }
    }

    override val setup = EsDeSetup()

    /** ROMs per ES-DE system, scanned from the ROMs folder; kept until the folder changes ([rescan]). */
    @Volatile private var scanned: Pair<String, Map<String, List<File>>>? = null

    /** ES-DE's systems with games in the ROMs folder, and their ROMs. Empty if ES-DE can't be read. */
    suspend fun romsBySystem(): Map<String, List<File>> {
        val romDir = romDir().path
        scanned?.takeIf { it.first == romDir }?.let { return it.second }
        val result = withContext(Dispatchers.IO) {
            val cat = runCatching { catalog() }.getOrNull() ?: return@withContext emptyMap()
            cat.systems.associate { it.name to romsOf(File(it.path.replace("%ROMPATH%", romDir)), it.extensions) }
                .filterValues { it.isNotEmpty() }
        }
        scanned = romDir to result
        return result
    }

    /** Forget the last scan (the ROMs may have changed). */
    fun rescan() { scanned = null }

    override suspend fun platforms(): Set<String> = romsBySystem().keys

    override suspend fun roms(platform: String): List<File> = romsBySystem()[platform].orEmpty()

    private fun romsOf(dir: File, extensions: Set<String>): List<File> =
        if (!dir.isDirectory) emptyList()
        else dir.walkTopDown().maxDepth(3)
            .filter { it.isFile && ".${it.extension.lowercase()}" in extensions }
            .sortedBy { it.name.lowercase() }.toList()

    /** Whether the written config is in the current form (has the launcher id); rewrite if not. */
    suspend fun configIsCurrent() = withContext(Dispatchers.IO) { configWriter.isCurrent(esdeDir()) }

    /** Profile ids in the config SaveSlots wrote into the ES-DE folder (empty if none). */
    suspend fun writtenCommands() = withContext(Dispatchers.IO) { configWriter.writtenCommands(esdeDir()) }

    suspend fun esdeDir() = File(settings.get(KEY_DIR, DEFAULT_DIR))
    suspend fun romDir() = File(settings.get(KEY_ROM_DIR, DEFAULT_ROM_DIR))
    suspend fun setEsdeDir(path: String) = settings.set(KEY_DIR, path)
    suspend fun setRomDir(path: String) { settings.set(KEY_ROM_DIR, path); rescan() }

    companion object {
        private const val KEY_DIR = "dir"
        private const val KEY_ROM_DIR = "romDir"
        const val DEFAULT_DIR = "/storage/emulated/0/ES-DE"
        const val DEFAULT_ROM_DIR = "/storage/emulated/0/ROMs"
    }
}
