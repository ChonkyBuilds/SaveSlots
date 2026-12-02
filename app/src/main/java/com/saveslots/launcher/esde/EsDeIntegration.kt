package com.saveslots.launcher.esde

import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.GameInfo
import com.saveslots.data.preferences.AppPreferences
import com.saveslots.domain.MatchKind
import com.saveslots.launcher.LauncherConfig
import com.saveslots.launcher.LauncherIntegration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * ES-DE, the built-in launcher integration: game names and cover art from its gamelists and
 * downloaded media, and SaveSlots' `saveslots_*` alternative emulators written into its
 * custom_systems. (Setup's emulator discovery reads ES-DE's bundled catalog, [EsDeCatalog].)
 */
class EsDeIntegration(
    private val prefs: AppPreferences,
    /** ES-DE's bundled systems + find rules; throws if ES-DE isn't installed. */
    private val catalog: () -> EsDeCatalog
) : LauncherIntegration {

    override val id = EsDeConfigWriter.LAUNCHER_ID
    override val name = "ES-DE"

    private val metadataReader = EsDeMetadataReader(prefs)
    private val configWriter = EsDeConfigWriter()

    override suspend fun metadata(rom: File, system: String): GameInfo? = metadataReader.find(rom, system)

    override val config = object : LauncherConfig {
        override suspend fun isWritten() = withContext(Dispatchers.IO) { configWriter.isWritten(esdeDir()) }

        override suspend fun write(profiles: List<ProfileEntity>): String {
            // Launch-wizard profiles belong to other launchers, not ES-DE.
            val mine = profiles.filter { it.matchKind != MatchKind.MANUAL.name }
            val result = withContext(Dispatchers.IO) { configWriter.write(esdeDir(), catalog(), mine) }
            return buildString {
                append("Wrote ${result.commands} emulator option(s) for ${result.systems} system(s) to ${result.systemsFile.parent}. ")
                if (result.backups.isNotEmpty()) append("Your previous files were backed up (${result.backups.joinToString { it.name }}). ")
                append("Quit and reopen ES-DE to apply. Then pick a saveslots_* entry as the alternative emulator for a system or game.")
            }
        }
    }

    override val setup = EsDeSetup()

    /** Whether the written config is in the current form (has the launcher id); rewrite if not. */
    suspend fun configIsCurrent() = withContext(Dispatchers.IO) { configWriter.isCurrent(esdeDir()) }

    /** Profile ids in the config SaveSlots wrote into the ES-DE folder (empty if none). */
    suspend fun writtenProfileIds() = withContext(Dispatchers.IO) { configWriter.writtenProfileIds(esdeDir()) }

    private suspend fun esdeDir() = File(prefs.esdeDir.first())
}
