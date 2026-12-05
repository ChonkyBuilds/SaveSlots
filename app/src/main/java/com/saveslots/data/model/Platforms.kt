package com.saveslots.data.model

import android.content.Context
import org.json.JSONObject

/** A platform: its id (an ES-DE system name, used in slot folders and game keys), name and ROM extensions. */
data class PlatformInfo(
    val name: String,
    val fullName: String,
    /** Lowercase, without the dot. */
    val extensions: Set<String>,
    /** ES-DE's commands for it, in ES-DE's order of preference. */
    val commands: List<PlatformCommand>
) {
    /** The emulators ES-DE offers for it ([Platforms.emulatorComponents] has their activities), in ES-DE's order. */
    val emulators: List<String> get() = commands.map { it.emulator }.distinct()
}

/**
 * One of ES-DE's ways to run a platform: its label ("Gambatte"), its emulator (ES-DE's name, e.g.
 * "RETROARCH") and, for a libretro core, the core's file id ("gambatte", as a launch names it).
 */
data class PlatformCommand(val label: String, val emulator: String, val core: String?)

/**
 * The platforms SaveSlots knows, with display names and the emulator apps that run them: a
 * snapshot of ES-DE's bundled systems and find rules, shipped as `assets/platforms/platforms.json`
 * (regenerated with `dev.ps1 platforms`; ES-DE's MIT notice is next to it). Nothing here needs
 * ES-DE installed. Only the ES-DE integration reads the installed ES-DE, to write its config.
 */
class Platforms(systems: List<PlatformInfo>, emulatorComponents: Map<String, List<String>>) {

    private val byName = systems.associateBy { it.name }
    private val components = emulatorComponents

    /** Every platform id. */
    val all: Set<String> get() = byName.keys

    fun info(platform: String): PlatformInfo? = byName[platform]

    /** "Nintendo DS" for "nds"; the id itself for a platform the snapshot doesn't have. */
    fun displayName(platform: String): String = names[platform] ?: platform

    /** The platform [extension] (lowercase, no dot) belongs to, if it belongs to exactly one. */
    fun soleOwner(extension: String): String? = extensionOwners[extension]?.singleOrNull()

    /**
     * The libretro cores ES-DE offers for [platform] on the app [packageName] (RetroArch and its
     * builds): (core file id, ES-DE's label), in ES-DE's order. Says nothing about which are
     * installed: that's in RetroArch's private storage.
     */
    fun cores(platform: String, packageName: String): List<Pair<String, String>> =
        byName[platform]?.commands.orEmpty()
            .filter { c -> c.core != null && components[c.emulator].orEmpty().any { it.substringBefore('/') == packageName } }
            .map { it.core!! to it.label }.distinctBy { it.first }

    /** Activities ("package/class") of the apps that run [platform], in ES-DE's order of preference. */
    fun emulatorComponents(platform: String): List<String> =
        byName[platform]?.emulators.orEmpty().flatMap { components[it].orEmpty() }.distinct()

    private val extensionOwners: Map<String, List<String>> =
        systems.flatMap { s -> s.extensions.map { it to s.name } }.groupBy({ it.first }, { it.second })

    // ES-DE gives some regional variants the same name (megadrive / megadrivejp: "Sega Mega
    // Drive"); they're told apart by the region their id ends with.
    private val names: Map<String, String> = systems.groupBy { it.fullName }.flatMap { (fullName, same) ->
        same.map { s -> s.name to if (same.size == 1) fullName else fullName + regionOf(s.name, same.map { it.name }) }
    }.toMap()

    private fun regionOf(id: String, ids: List<String>): String {
        val base = ids.minBy { it.length }
        return when (val suffix = id.removePrefix(base)) {
            "" -> ""
            "jp" -> " (Japan)"
            "na" -> " (North America)"
            "eu" -> " (Europe)"
            else -> " ($suffix)"
        }
    }

    companion object {
        private const val ASSET = "platforms/platforms.json"

        fun load(context: Context): Platforms =
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })

        fun parse(json: String): Platforms {
            val root = JSONObject(json)
            val systems = root.getJSONArray("systems").let { a ->
                (0 until a.length()).map { i ->
                    val s = a.getJSONObject(i)
                    val ext = s.getJSONArray("extensions")
                    val commands = s.getJSONArray("commands")
                    PlatformInfo(
                        name = s.getString("name"),
                        fullName = s.getString("fullName"),
                        extensions = (0 until ext.length()).map { ext.getString(it) }.toSet(),
                        commands = (0 until commands.length()).map { commands.getJSONObject(it) }.map { c ->
                            PlatformCommand(c.getString("label"), c.getString("emulator"),
                                c.optString("core").takeIf { it.isNotEmpty() })
                        }
                    )
                }
            }
            val emulators = root.getJSONObject("emulators").let { o ->
                o.keys().asSequence().associateWith { k ->
                    o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
                }
            }
            return Platforms(systems, emulators)
        }
    }
}
