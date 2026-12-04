package com.saveslots.domain

import java.io.File

class SaveResolveException(message: String) : Exception(message)

/**
 * Expands `{variables}` in save-definition paths for one ROM: the built-in ones from its path,
 * the rest from the platform's ROM readers ([RomReaders]), read once and only when needed.
 */
class RomIdentity(val romFile: File, val system: String) {

    val gameKey get() = "$system/${romFile.name}"

    /** 3DS title ID from the ROM header; null when the format has none (e.g. .3dsx). */
    val titleId: Long? by lazy { N3dsTitleId.titleId(romFile) }

    private val read = mutableMapOf<RomIdReader, Map<String, String>?>()

    fun expand(template: String): String {
        var out = template
            .replace("{romName}", romFile.nameWithoutExtension)
            .replace("{romFile}", romFile.name)
            .replace("{romDir}", romFile.parent.orEmpty())
            .replace("{system}", system)
        for (m in VARIABLE.findAll(out).toList()) {
            val name = m.groupValues[1]
            val reader = RomReaders.forVariable(system, name)
                ?: throw SaveResolveException("Unknown variable {$name} in '$template' for $system")
            val values = synchronized(read) { read.getOrPut(reader) { reader.read(romFile) } }
                ?: throw SaveResolveException("Can't read {$name} from ${romFile.name} (${reader.formats})")
            out = out.replace("{$name}", values.getValue(name))
        }
        return out
    }

    companion object {
        val VARIABLE = Regex("\\{([A-Za-z]+)\\}")
    }
}
