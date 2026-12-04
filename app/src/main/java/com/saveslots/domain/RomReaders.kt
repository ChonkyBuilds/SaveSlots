package com.saveslots.domain

import java.io.File
import java.io.RandomAccessFile

/**
 * Reads identifiers out of a ROM file for save-definition variables ({titleId}, …): a save
 * named after something inside the game rather than its file name. One reader per format;
 * register it in [RomReaders.ALL]. A definition may only use a reader's variables on the
 * platforms the reader covers (checked when definitions load).
 */
interface RomIdReader {
    /** Platforms (ES-DE system names) whose ROMs this reads. */
    val systems: Set<String>
    /** Variable names (without braces) it provides. */
    val variables: Set<String>
    /** What it can read, for the error when it can't (e.g. "only .3ds/.cci/.cxi headers"). */
    val formats: String
    /** The variables' values for [rom], or null when the file isn't in a format it reads. */
    fun read(rom: File): Map<String, String>?
}

object RomReaders {
    val ALL: List<RomIdReader> = listOf(N3dsTitleId)

    /** Variables every ROM has, from its path alone. */
    val BUILT_IN = setOf("romName", "romFile", "romDir", "system")

    /** Resolved per launch from the launch itself (the libretro core it loads). */
    const val CORE = "core"

    fun forVariable(system: String, variable: String): RomIdReader? =
        ALL.firstOrNull { system in it.systems && variable in it.variables }

    /** Variables a definition may use on [system]. */
    fun available(system: String): Set<String> =
        BUILT_IN + CORE + ALL.filter { system in it.systems }.flatMap { it.variables }
}

/** 3DS: the title ID in the cartridge (NCSD) or program (NCCH) header. */
object N3dsTitleId : RomIdReader {
    override val systems = setOf("n3ds")
    override val variables = setOf("titleId", "titleIdLow", "extdataId")
    override val formats = "only .3ds/.cci/.cxi headers are supported"

    override fun read(rom: File): Map<String, String>? {
        val id = titleId(rom) ?: return null
        val low = id and 0xFFFFFFFFL
        return mapOf(
            "titleId" to "%016x".format(id),
            "titleIdLow" to "%08x".format(low),
            // Extdata ID is conventionally the unique-ID part of the title (low >> 8), uppercase.
            "extdataId" to "%08X".format(low shr 8)
        )
    }

    /** The title ID; null when the format has none (e.g. .3dsx). */
    fun titleId(file: File): Long? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4).also { raf.seek(0x100); raf.readFully(it) }.toString(Charsets.US_ASCII)
            val offset = when (magic) {
                "NCSD" -> 0x108L   // .3ds/.cci cartridge image: media ID
                "NCCH" -> 0x118L   // .cxi/.app: program ID
                else -> return@use null
            }
            val bytes = ByteArray(8).also { raf.seek(offset); raf.readFully(it) }
            bytes.foldIndexed(0L) { i, acc, b -> acc or ((b.toLong() and 0xFF) shl (8 * i)) }  // little-endian
        }
    }.getOrNull()
}
