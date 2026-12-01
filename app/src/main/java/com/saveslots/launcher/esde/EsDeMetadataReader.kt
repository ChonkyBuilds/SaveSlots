package com.saveslots.launcher.esde

import android.util.Xml
import com.saveslots.data.model.GameInfo
import com.saveslots.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File

class EsDeMetadataReader(private val prefs: AppPreferences) {

    /** Name and cover from ES-DE's gamelist / downloaded media, or null if ES-DE has neither. */
    suspend fun find(romFile: File, systemName: String?): GameInfo? =
        withContext(Dispatchers.IO) {
            val romDisplayName = romFile.nameWithoutExtension
            val system = systemName ?: inferSystem(romFile)
            val coverArt = findCoverArt(romFile, romDisplayName, system)
            val xmlName = readNameFromGamelist(romFile, system)
            if (coverArt == null && xmlName == null) return@withContext null
            GameInfo(
                name = xmlName ?: romDisplayName,
                coverArtPath = coverArt,
                systemName = system
            )
        }

    private suspend fun findCoverArt(romFile: File, romName: String, system: String?): String? {
        val mediaRoot = "${prefs.esdeDir.first()}/downloaded_media"

        val candidates = buildList {
            if (system != null) {
                add(File("$mediaRoot/$system/covers/$romName.png"))
                add(File("$mediaRoot/$system/covers/$romName.jpg"))
                add(File("$mediaRoot/$system/screenshots/$romName.png"))
                add(File("$mediaRoot/$system/marquees/$romName.png"))
            }
            // Also search media without knowing system
            add(File("$mediaRoot/covers/$romName.png"))
        }

        return candidates.firstOrNull { it.exists() }?.absolutePath
    }

    private suspend fun readNameFromGamelist(romFile: File, system: String?): String? {
        if (system == null) return null
        val gamelistPath = "${prefs.esdeDir.first()}/gamelists"
        val gamelistFile = File("$gamelistPath/$system/gamelist.xml")
        if (!gamelistFile.exists()) return null

        return runCatching {
            parseGamelistForName(gamelistFile, romFile.name)
        }.getOrNull()
    }

    private fun parseGamelistForName(gamelistFile: File, romFilename: String): String? {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(gamelistFile.inputStream(), null)
        }

        var inGame = false
        var pathMatches = false
        var name: String? = null
        var currentTag: String? = null

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (parser.name == "game") {
                        inGame = true
                        pathMatches = false
                        name = null
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text.trim()
                    if (inGame && text.isNotEmpty()) {
                        when (currentTag) {
                            "path" -> pathMatches = text.endsWith(romFilename)
                            "name" -> name = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "game" && inGame) {
                        if (pathMatches && name != null) return name
                        inGame = false
                    }
                    currentTag = null
                }
            }
        }
        return null
    }

    private fun inferSystem(romFile: File): String? {
        // Walk up to find a parent directory whose name matches known ES-DE system names
        val knownSystems = setOf(
            "nes", "snes", "n64", "gba", "gbc", "gb", "nds", "3ds",
            "genesis", "megadrive", "mastersystem", "gamegear", "saturn",
            "psx", "ps2", "psp", "arcade", "mame", "fba",
            "atarilynx", "atari2600", "atari7800"
        )
        var dir = romFile.parentFile
        while (dir != null) {
            if (dir.name.lowercase() in knownSystems) return dir.name.lowercase()
            dir = dir.parentFile
        }
        return null
    }
}
