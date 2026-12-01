package com.saveslots.domain.saveinfo

import android.util.Log
import java.io.File
import java.io.RandomAccessFile

/*
 * Save info: what a slot's save says about the game in it (player name, play time, Pokédex,
 * badges), shown in the slot list.
 *
 * Extensible like Qt plugins: a reader implements [SaveInfoReader] (the plugin interface) and is
 * listed in [SaveInfoReaders.ALL] (the registry, like Q_IMPORT_PLUGIN for static plugins).
 * [SaveInfoService] asks each reader that accepts the game, in order, and takes the first answer.
 *
 * Readers recognise games by the ROM header ([GameId]): randomizers and most hacks keep the base
 * game's header code, and their saves stay compatible. Each reader then verifies the save itself
 * (its checksums), and every value is sanity-checked: a field that can't be verified is left out
 * rather than shown wrong, so a heavily changed hack degrades to e.g. name + play time.
 */

/** One part of the summary line; each can be hidden per game (game menu). */
enum class InfoField(val label: String) {
    Player("Player name"),
    PlayTime("Play time"),
    Pokedex("Pokédex caught / seen"),
    Badges("Badges"),
    Champion("Champion (Elite Four beaten)")
}

/** Play time as the game counts it. */
data class PlayTime(val hours: Int, val minutes: Int, val seconds: Int) {
    override fun toString() = "%d:%02d".format(hours, minutes)

    companion object {
        /** Null unless it's a plausible clock (minutes and seconds < 60, hours ≤ [maxHours]). */
        fun of(hours: Int, minutes: Int, seconds: Int, maxHours: Int = 999): PlayTime? =
            if (hours in 0..maxHours && minutes in 0..59 && seconds in 0..59) PlayTime(hours, minutes, seconds) else null
    }
}

/** What a save says. Every field is optional: readers leave out what they couldn't verify. */
data class SaveInfo(
    val player: String? = null,
    val playTime: PlayTime? = null,
    val seen: Int? = null,
    val caught: Int? = null,
    val badges: Int? = null,
    val badgesMax: Int? = null,
    val champion: Boolean? = null     // beat the Elite Four (true), or unknown (null)
) {
    /**
     * Nothing worth showing. Includes a game that was never really played: Gen 5, for one,
     * formats a valid save on first boot, with no name and no play time.
     */
    val isEmpty get() = player == null && (playTime == null || playTime == PlayTime(0, 0, 0))

    /** "RED · 12:34 · 45 caught / 120 seen · 5/8 badges · Champion", without the [hidden] fields. */
    fun summary(hidden: Set<InfoField> = emptySet()): String = InfoField.entries
        .filter { it !in hidden }
        .mapNotNull { f ->
            when (f) {
                InfoField.Player -> player
                InfoField.PlayTime -> playTime?.toString()
                InfoField.Pokedex -> if (seen != null && caught != null) "$caught caught / $seen seen" else null
                InfoField.Badges -> badges?.let { b -> badgesMax?.let { "$b/$it badges" } ?: "$b badges" }
                InfoField.Champion -> if (champion == true) "Champion" else null
            }
        }
        .joinToString(" · ")

    /** The fields this save has a value for. */
    val fields: Set<InfoField>
        get() = buildSet {
            if (player != null) add(InfoField.Player)
            if (playTime != null) add(InfoField.PlayTime)
            if (seen != null && caught != null) add(InfoField.Pokedex)
            if (badges != null) add(InfoField.Badges)
            if (champion == true) add(InfoField.Champion)
        }

    companion object {
        /** [seen] / [caught] if consistent (caught ≤ seen ≤ [dexSize]), else neither. */
        fun dex(seen: Int, caught: Int, dexSize: Int): Pair<Int?, Int?> =
            if (caught in 0..seen && seen <= dexSize) seen to caught else null to null

        fun badges(count: Int, max: Int): Int? = count.takeIf { it in 0..max }
    }
}

/** A game as its ROM identifies it. */
data class GameId(
    val system: String,
    val code: String?,        // GBA/NDS game code ("BPEE", "IPKE"), GB/GBC title ("POKEMON RED")
    val japanese: Boolean,    // Japanese release: different text encoding / layout in Gen 1-3
    val titleId: Long?        // 3DS title ID
) {
    /** First three characters of the game code: the game without its region letter. */
    val code3 get() = code?.take(3)

    companion object {
        fun of(romFile: File, system: String, titleId: () -> Long?): GameId = runCatching {
            RandomAccessFile(romFile, "r").use { raf ->
                fun ascii(offset: Long, length: Int): String {
                    val b = ByteArray(length); raf.seek(offset); raf.readFully(b)
                    return b.takeWhile { it in 0x20..0x7E }.map { it.toInt().toChar() }.joinToString("").trim()
                }
                fun byte(offset: Long): Int { raf.seek(offset); return raf.read() }
                when (system) {
                    // GB/GBC: title at 0x134 (16 bytes, CGB games use the last 4-5 for codes),
                    // destination code at 0x14A (0 = Japan).
                    "gb", "gbc", "gbcolor" -> GameId(system, ascii(0x134, 16), byte(0x14A) == 0, null)
                    "gba" -> ascii(0xAC, 4).let { GameId(system, it, it.endsWith("J"), null) }
                    "nds" -> ascii(0x0C, 4).let { GameId(system, it, it.endsWith("J"), null) }
                    "n3ds" -> GameId(system, null, false, titleId())
                    else -> GameId(system, null, false, null)
                }
            }
        }.getOrDefault(GameId(system, null, false, null))
    }
}

/**
 * The files of one stored save set (a slot's save folder), for readers to look through. Battery
 * saves are found by size; emulator extras are trimmed: a DeSmuME footer (DraStic's .dsv), or a
 * few hundred bytes of real-time-clock data some emulators append.
 */
class SaveFiles(private val root: File) {

    private val files: List<File> by lazy {
        root.walkTopDown().filter { it.isFile && !it.name.startsWith(".") && it.length() <= MAX_SIZE }.toList()
    }

    /** Contents of each file that is [size] bytes once emulator extras are trimmed. */
    fun withSize(vararg size: Int): Sequence<ByteArray> = files.asSequence().mapNotNull { f ->
        val data = trimmed(f.readBytes())
        size.firstOrNull { data.size >= it && data.size - it <= MAX_EXTRA }?.let { data.copyOf(it) }
    }

    /** Contents of files named [name] (e.g. a 3DS save archive's "main"). */
    fun named(name: String): Sequence<ByteArray> =
        files.asSequence().filter { it.name == name }.map { it.readBytes() }

    private fun trimmed(data: ByteArray): ByteArray {
        // DeSmuME format: raw save, then a text footer starting with "|<--Snip above here".
        val tail = String(data, (data.size - 0x200).coerceAtLeast(0), data.size.coerceAtMost(0x200), Charsets.ISO_8859_1)
        val snip = tail.indexOf("|<--Snip")
        return if (snip < 0) data else data.copyOf((data.size - 0x200).coerceAtLeast(0) + snip)
    }

    private companion object {
        const val MAX_SIZE = 2L * 1024 * 1024
        const val MAX_EXTRA = 0x200
    }
}

/** A save-info plugin: see the top of this file. */
interface SaveInfoReader {
    /** Whether this reader understands [game]'s saves. Cheap: looks at the ROM header only. */
    fun accepts(game: GameId): Boolean

    /** What [save] says, or null if none of its files is a save this reader can verify. */
    fun read(game: GameId, save: SaveFiles): SaveInfo?
}

/** The registry: every reader, asked in this order. Add a new reader here. */
object SaveInfoReaders {
    val ALL: List<SaveInfoReader> = listOf(
        PokemonGen1Reader,
        PokemonGen2Reader,
        PokemonGen3Reader,
        PokemonGen4Reader,
        PokemonGen5Reader,
        PokemonGen67Reader
    )
}

class SaveInfoService(private val readers: List<SaveInfoReader> = SaveInfoReaders.ALL) {

    /** Some reader understands [game]'s saves. */
    fun supports(game: GameId) = readers.any { it.accepts(game) }

    /** Reads the ROM header. File IO. */
    fun identify(romFile: File, system: String, titleId: () -> Long?) = GameId.of(romFile, system, titleId)

    /** Info from the save set stored in [saveDir], or null if no reader can tell. File IO. */
    fun read(game: GameId, saveDir: File): SaveInfo? {
        if (!saveDir.isDirectory) return null
        val files = SaveFiles(saveDir)
        for (reader in readers) {
            if (!reader.accepts(game)) continue
            val info = runCatching { reader.read(game, files) }
                .onFailure { Log.e("SaveSlots", "${reader::class.simpleName} failed on $saveDir", it) }
                .getOrNull()
            if (info != null && !info.isEmpty) return info
        }
        return null
    }
}
