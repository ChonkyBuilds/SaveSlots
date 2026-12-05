package com.saveslots.launcher.daijishou

import android.content.Context
import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.launcher.LauncherConfig
import com.saveslots.launcher.LauncherIntegration
import com.saveslots.launcher.LauncherSettings
import com.saveslots.launcher.daijishou.DaijishouPlatformWriter.Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Daijishō: SaveSlots writes a platform file per platform, built from Daijishō's own
 * ([DaijishouCatalog]), which the user imports into Daijishō ([DaijishouPlatformWriter]): a
 * separate "… (SaveSlots)" platform (default) or Daijishō's platform with SaveSlots players added
 * ([mode]). Daijishō's game names and box art are in its private storage, so the slot picker
 * shows the ROM's file name.
 */
class DaijishouIntegration(
    private val context: Context,
    private val settings: LauncherSettings,
    /** Where the platform files go: `daijishou/` in the SaveSlots folder. */
    private val outputDir: () -> File
) : LauncherIntegration {

    override val id = DaijishouPlatformWriter.LAUNCHER_ID
    override val name = "Daijishō"

    val catalog by lazy { DaijishouCatalog.load(context) }
    private val writer by lazy { DaijishouPlatformWriter(catalog) }

    fun dir(): File = File(outputDir(), "daijishou")

    suspend fun mode(): Mode = runCatching { Mode.valueOf(settings.get(KEY_MODE, Mode.SEPARATE.name)) }
        .getOrDefault(Mode.SEPARATE)

    suspend fun setMode(mode: Mode) = settings.set(KEY_MODE, mode.name)

    override val config = object : LauncherConfig {
        override suspend fun isWritten() = withContext(Dispatchers.IO) { writer.hasFiles(dir()) }

        override suspend fun write(profiles: List<LauncherProfileEntity>): String {
            val mode = mode()
            val result = withContext(Dispatchers.IO) { writer.write(dir(), mine(profiles), mode) }
            return buildString {
                if (result.files.isEmpty()) append("No emulators enabled: there are no SaveSlots platforms to import.")
                else {
                    append("Wrote ${result.files.size} platform file(s) to ${dir()}:\n")
                    result.files.forEach { append("• ${it.name}\n") }
                    append("\n**In Daijishō, for each file:**\n")   // ** **: stands out (DialogText)
                    when (mode) {
                        Mode.SEPARATE -> {
                            append("1. Settings → Library → Import platform, pick the file (if Daijishō asks, Replace).\n")
                            append("2. On the new \"(SaveSlots)\" platform: Paths → Add more → your folder with its games → Sync.\n\n")
                            append("Then play from the \"(SaveSlots)\" platform. Already imported? Import again with Replace: ")
                            append("its folders and games stay.")
                        }
                        Mode.REPLACE -> {
                            append("1. Settings → Library → Import platform, pick the file, and Replace: ")
                            append("the platform's folders, games and play stats stay.\n")
                            append("2. For the games you want slots for (Edit item → Custom player) or the whole ")
                            append("platform, pick a \"SaveSlots: …\" player.\n\n")
                            append("A Daijishō platform update removes the SaveSlots players: import the file again.")
                        }
                    }
                }
                if (result.restore.isNotEmpty()) {
                    append("\n\nTo remove SaveSlots' players from Daijishō's platforms, import ")
                    append("${result.restore.joinToString { it.name }} the same way (Daijishō's own platform).")
                }
                if (result.obsolete.isNotEmpty()) {
                    append("\n\nNo longer needed in Daijishō: ${result.obsolete.joinToString()}. ")
                    append("Delete them there (the platform's ✎ → Delete).")
                }
            }
        }
    }

    /** Whether [dir] holds the files for [profiles] (this integration's launch options). */
    suspend fun isWritten(profiles: List<LauncherProfileEntity>): Boolean {
        val mode = mode()
        return withContext(Dispatchers.IO) { writer.isWritten(dir(), mine(profiles), mode) }
    }

    private fun mine(profiles: List<LauncherProfileEntity>) = profiles.filter { it.launcherId == id }

    override val setup = DaijishouSetup()

    private companion object {
        /** [Mode] name: how the platform files add SaveSlots to Daijishō. */
        const val KEY_MODE = "mode"
    }
}
