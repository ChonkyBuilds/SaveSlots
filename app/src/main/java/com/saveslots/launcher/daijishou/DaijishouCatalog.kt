package com.saveslots.launcher.daijishou

import android.content.ComponentName
import android.content.Context
import org.json.JSONObject

/** One of Daijishō's players (an emulator launch for a platform): `am start` arguments, one per line. */
class DaijishouPlayer(
    val uniqueId: String,
    /** Daijishō's name, e.g. "nds - Drastic". */
    val name: String,
    val arguments: List<String>,
    /** The file as Daijishō wrote it, so SaveSlots' player keeps every field it doesn't change. */
    val json: JSONObject
) {
    /** "Drastic" for "nds - Drastic". */
    val title: String get() = name.substringAfter(" - ", name)

    /** The emulator activity it starts (`-n`), or null if it names none. */
    val component: ComponentName? =
        arguments.firstNotNullOfOrNull { it.removePrefixOrNull("-n ") }?.let(ComponentName::unflattenFromString)
}

/** One of Daijishō's platforms with its players. */
class DaijishouPlatform(
    /** Daijishō's id, e.g. "nds" or "3ds". */
    val uniqueId: String,
    val name: String,
    /** The SaveSlots platform (ES-DE system name) its games are, e.g. "n3ds" for Daijishō's "3ds". */
    val platform: String,
    val players: List<DaijishouPlayer>,
    /** The whole platform file (databaseVersion, revisionNumber, platform, playerList). */
    val json: JSONObject
)

/**
 * Daijishō's own platform files, bundled as `assets/daijishou/platforms.json` (a snapshot of its
 * GitHub repository made with `dev.ps1 daijishou`; Daijishō's MIT notice is next to it). They give
 * each platform's scraper settings and box-art shapes, and players whose launch arguments
 * Daijishō's maintainers have tested; SaveSlots' platforms are built from them.
 */
class DaijishouCatalog(val platforms: List<DaijishouPlatform>) {

    private val byId = platforms.associateBy { it.uniqueId }

    fun platform(uniqueId: String): DaijishouPlatform? = byId[uniqueId]

    companion object {
        private const val ASSET = "daijishou/platforms.json"

        /**
         * Daijishō ids that differ from the platform's ES-DE system name (SaveSlots' platform ids,
         * which name the slot folders): games launched from either launcher share their slots.
         * An id not listed here and unknown to ES-DE stays SaveSlots' id as it is.
         */
        private val ES_DE_NAMES = mapOf(
            "3ds" to "n3ds", "appleii" to "apple2", "cdi" to "cdimono1", "coleco" to "colecovision",
            "cpc" to "amstradcpc", "gw" to "gameandwatch", "jaguar" to "atarijaguar", "jaguarcd" to "atarijaguarcd",
            "lynx" to "atarilynx", "master" to "mastersystem", "sg1000" to "sg-1000", "tgcd" to "tg-cd",
            "vita" to "psvita", "ws" to "wonderswan", "wsc" to "wonderswancolor"
        )

        fun load(context: Context): DaijishouCatalog =
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })

        fun parse(json: String): DaijishouCatalog {
            val files = JSONObject(json).getJSONArray("platforms")
            return DaijishouCatalog((0 until files.length()).map { i ->
                val file = files.getJSONObject(i)
                val p = file.getJSONObject("platform")
                val id = p.getString("uniqueId")
                val players = file.getJSONArray("playerList").let { a ->
                    (0 until a.length()).map { k ->
                        val pl = a.getJSONObject(k)
                        DaijishouPlayer(
                            uniqueId = pl.getString("uniqueId"),
                            name = pl.getString("name"),
                            arguments = pl.getString("amStartArguments").lines().map { it.trim() }.filter { it.isNotEmpty() },
                            json = pl
                        )
                    }
                }
                DaijishouPlatform(id, p.getString("name"), ES_DE_NAMES[id] ?: id, players, file)
            })
        }
    }
}

private fun String.removePrefixOrNull(prefix: String) = if (startsWith(prefix)) removePrefix(prefix).trim() else null
