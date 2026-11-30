package com.saveslots.domain

import java.io.File
import java.io.RandomAccessFile

class SaveResolveException(message: String) : Exception(message)

/** Expands `{variables}` in save-definition paths for one ROM. */
class RomIdentity(val romFile: File, val system: String) {

    val gameKey get() = "$system/${romFile.name}"

    /** 3DS title ID from the ROM header; null when the format has none (e.g. .3dsx). */
    val titleId: Long? by lazy { read3dsTitleId(romFile) }

    fun expand(template: String): String {
        var out = template
            .replace("{romName}", romFile.nameWithoutExtension)
            .replace("{romFile}", romFile.name)
            .replace("{romDir}", romFile.parent.orEmpty())
            .replace("{system}", system)
        if ("{titleId" in out || "{extdataId}" in out) {
            val id = titleId ?: throw SaveResolveException(
                "Can't read a 3DS title ID from ${romFile.name} (only .3ds/.cci/.cxi headers are supported)"
            )
            val low = id and 0xFFFFFFFFL
            out = out
                .replace("{titleId}", "%016x".format(id))
                .replace("{titleIdLow}", "%08x".format(low))
                // Extdata ID is conventionally the unique-ID part of the title (low >> 8), uppercase.
                .replace("{extdataId}", "%08X".format(low shr 8))
        }
        Regex("\\{[A-Za-z]+\\}").find(out)?.let { throw SaveResolveException("Unknown variable ${it.value} in '$template'") }
        return out
    }

    private fun read3dsTitleId(file: File): Long? = runCatching {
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
