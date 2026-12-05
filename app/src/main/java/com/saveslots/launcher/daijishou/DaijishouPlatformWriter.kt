package com.saveslots.launcher.daijishou

import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.launcher.LaunchContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Writes one Daijishō platform file per platform SaveSlots is offered on, for the user to import
 * (Daijishō: Settings → Library → Import platform), built from Daijishō's own platform (scrapers,
 * box art, screen shape) in one of two [Mode]s:
 * - [Mode.SEPARATE]: a platform of its own, id `saveslots.<id>`, named "… (SaveSlots)", whose
 *   players are SaveSlots' launch options. It never replaces the user's platform and Daijishō's
 *   platform updates leave it alone; the user adds the games folder to it.
 * - [Mode.REPLACE]: Daijishō's platform, same id, with SaveSlots' players after its own. Importing
 *   it replaces the user's platform (keeping its folders, games and play stats, but not the
 *   user's own changes to it), and a Daijishō platform update takes our players away again.
 * Importing a file again replaces what the last import made (Daijishō asks).
 */
class DaijishouPlatformWriter(private val catalog: DaijishouCatalog) {

    enum class Mode { SEPARATE, REPLACE }

    companion object {
        /** Our launcher id, in launches and in the launch options' ids (`daijishou:<platform>/<player>`). */
        const val LAUNCHER_ID = "daijishou"
        private const val FILE_PREFIX = "SaveSlots-"
        /** Daijishō's own platform file, to import over a platform SaveSlots' players were added to. */
        private const val RESTORE_PREFIX = "Daijishou-"
        private const val ID_PREFIX = "saveslots."
        private const val SAVESLOTS = "com.saveslots/.MainActivity"
        private const val ROM_PATH = "{file.path}"

        fun profileId(platform: DaijishouPlatform, player: DaijishouPlayer) = profilePrefix(platform) + player.uniqueId

        /** What the ids of [platform]'s launch options start with. */
        fun profilePrefix(platform: DaijishouPlatform) = "$LAUNCHER_ID:${platform.uniqueId}/"

        /** Daijishō's platform and player ids in a launch option's id. */
        private fun idsOf(profileId: String): Pair<String, String>? =
            profileId.removePrefix("$LAUNCHER_ID:").split('/', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }

        private fun fileName(platformId: String, prefix: String = FILE_PREFIX) = "$prefix$platformId.json"

        private fun platformIdOf(file: File) = file.name.removePrefix(FILE_PREFIX).removeSuffix(".json")

        /**
         * The player's arguments as SaveSlots relays them: Daijishō's, with RetroArch's core named
         * by its file (as ES-DE does) so SaveSlots knows the core's save folder.
         */
        fun emulatorArguments(player: DaijishouPlayer): List<String> = player.arguments.map { arg ->
            val m = Regex("""^(-e|--es) LIBRETRO ([A-Za-z0-9_]+)$""").find(arg)
            val pkg = player.component?.packageName
            if (m == null || pkg == null) arg
            else "${m.groupValues[1]} LIBRETRO /data/data/$pkg/cores/${m.groupValues[2]}_libretro_android.so"
        }
    }

    /**
     * [restore]: Daijishō's own files for platforms SaveSlots' players were added to and no longer
     * are (importing one takes our players away). [obsolete]: names of separate SaveSlots
     * platforms no longer written, to delete in Daijishō.
     */
    data class Result(val files: List<File>, val restore: List<File>, val obsolete: List<String>)

    /** The files [write] would write, by name, with their content. */
    fun contents(profiles: List<LauncherProfileEntity>, mode: Mode): Map<String, String> {
        val byPlatform = profiles.mapNotNull { p -> idsOf(p.id)?.let { (platform, _) -> platform to p } }
            .groupBy({ it.first }, { it.second })
        return byPlatform.mapNotNull { (id, ps) ->
            val platform = catalog.platform(id) ?: return@mapNotNull null
            val players = ps.sortedBy { it.id }.mapNotNull { p -> player(platform, p) }
            if (players.isEmpty()) null else fileName(id) to platformJson(platform, players, mode).toString(2) + "\n"
        }.toMap()
    }

    /** Whether [dir] holds exactly what [write] would write there. */
    fun isWritten(dir: File, profiles: List<LauncherProfileEntity>, mode: Mode): Boolean {
        val want = contents(profiles, mode)
        val have = ours(dir).associate { it.name to it.readText() }
        return have == want
    }

    fun write(dir: File, profiles: List<LauncherProfileEntity>, mode: Mode): Result {
        val want = contents(profiles, mode)
        dir.mkdirs()
        val restore = mutableListOf<File>()
        val obsolete = mutableListOf<String>()
        // What the last write made that this one doesn't: it stays in Daijishō until the user acts.
        for (f in ours(dir)) {
            val platform = catalog.platform(platformIdOf(f)) ?: continue
            val was = modeOf(f)
            if (f.name in want && was == mode) continue
            if (was == Mode.REPLACE) {
                restore += File(dir, fileName(platform.uniqueId, RESTORE_PREFIX))
                    .apply { writeText(platform.json.toString(2) + "\n") }
            } else obsolete += separateName(platform)
            if (f.name !in want) f.delete()
        }
        val files = want.map { (name, text) ->
            if (mode == Mode.REPLACE) File(dir, name.replaceFirst(FILE_PREFIX, RESTORE_PREFIX)).delete()   // offered again
            File(dir, name).apply { writeText(text) }
        }
        return Result(files, restore, obsolete)
    }

    /** Whether [dir] holds any platform file SaveSlots wrote. */
    fun hasFiles(dir: File) = ours(dir).isNotEmpty()

    private fun ours(dir: File) =
        dir.listFiles { f -> f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(".json") }.orEmpty().toList()

    /** How [file] was written: a platform id of our own means [Mode.SEPARATE]. */
    private fun modeOf(file: File): Mode = runCatching {
        val id = JSONObject(file.readText()).getJSONObject("platform").getString("uniqueId")
        if (id.startsWith(ID_PREFIX)) Mode.SEPARATE else Mode.REPLACE
    }.getOrDefault(Mode.SEPARATE)

    private fun separateName(platform: DaijishouPlatform) = "${platform.name} (SaveSlots)"

    private fun player(platform: DaijishouPlatform, p: LauncherProfileEntity): JSONObject? {
        val (_, playerId) = idsOf(p.id) ?: return null
        val player = platform.players.firstOrNull { it.uniqueId == playerId } ?: return null
        val arguments = emulatorArguments(player).map { if (it.startsWith("-n ")) "-n $SAVESLOTS" else it } + listOf(
            "-e ${LaunchContract.EXTRA_PROFILE} ${p.id}",
            "-e ${LaunchContract.EXTRA_ROM_PATH} $ROM_PATH",
            "-e ${LaunchContract.EXTRA_LAUNCHER} $LAUNCHER_ID"
        )
        // A copy of Daijishō's player: fields SaveSlots doesn't set stay as Daijishō has them.
        return JSONObject(player.json.toString())
            .put("uniqueId", ID_PREFIX + player.uniqueId)
            .put("name", player.name.replaceFirst(player.title, "SaveSlots: ${player.title}"))
            .put("description", "Pick a save slot, then play with ${player.title}.")
            .put("amStartArguments", arguments.joinToString("\n"))
            // Daijishō would close SaveSlots, not the emulator; SaveSlots checks the emulator itself.
            .put("killPackageProcesses", false)
    }

    private fun platformJson(platform: DaijishouPlatform, players: List<JSONObject>, mode: Mode): JSONObject {
        val file = JSONObject(platform.json.toString())
        when (mode) {
            // After Daijishō's own players, so the platform's default player stays Daijishō's.
            Mode.REPLACE -> file.getJSONArray("playerList").let { list -> players.forEach { list.put(it) } }
            Mode.SEPARATE -> {
                val p = file.getJSONObject("platform")
                p.put("uniqueId", ID_PREFIX + platform.uniqueId)
                    .put("name", separateName(platform))
                    .put("shortname", "ss-" + p.getString("shortname"))
                    .put("description", "${platform.name} games with save slots: SaveSlots asks which slot, then starts the emulator.")
                file.put("playerList", JSONArray(players))
            }
        }
        return file
    }
}
