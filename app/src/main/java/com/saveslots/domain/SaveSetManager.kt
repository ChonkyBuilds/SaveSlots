package com.saveslots.domain

import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * One resolved entry of a save set: a concrete folder, or a file pattern (`*` allowed in the
 * file name) in a concrete directory.
 */
data class LiveEntry(val index: Int, val isDir: Boolean, val file: File) {

    /** Files currently present for this entry, keyed by path relative to the entry. */
    fun liveFiles(): Map<String, File> =
        if (isDir) filesUnder(file)
        else {
            val name = file.name
            if ('*' !in name) {
                if (file.isFile) mapOf(name to file) else emptyMap()
            } else {
                val regex = name.split('*').joinToString(".*") { Regex.escape(it) }.toRegex()
                file.parentFile?.listFiles { f -> f.isFile && regex.matches(f.name) }
                    ?.associateBy { it.name }.orEmpty()
            }
        }
}

/**
 * Moves save sets between the emulator's live location and SaveSlots' private storage:
 * `filesDir/games/{system}/{romFile}/slots/{slotId}/{entryIndex}/...`
 *
 * Slots are compared by a content hash rather than timestamps: copying resets mtimes and
 * handheld storage reports them unreliably.
 */
class SaveSetManager(private val filesDir: File) {

    fun resolve(profile: ProfileEntity, definition: EmulatorDefinition, rom: RomIdentity): List<LiveEntry> {
        val layout = definition.layout(profile.layoutId)
            ?: throw SaveResolveException("Save layout '${profile.layoutId}' no longer exists in ${definition.name}")
        val base = File(rom.expand(profile.baseDir))
        return layout.entries.mapIndexedNotNull { i, entry ->
            if (entry.optionalLabel != null && i !in profile.enabledOptionalSet) return@mapIndexedNotNull null
            LiveEntry(i, entry.isDir, File(base, rom.expand(entry.path)).normalize())
        }
    }

    fun slotDir(gameKey: String, slotId: Long) = File(filesDir, "games/$gameKey/slots/$slotId")

    /** Hash of the live save set, or null when no save exists yet. */
    fun hashLive(entries: List<LiveEntry>): String? =
        hash(entries.associate { it.index to it.liveFiles() })

    /** Newest modification time of the live save files; null if none (or unknown: 0). */
    fun liveModifiedAt(entries: List<LiveEntry>): Long? =
        entries.flatMap { it.liveFiles().values }.maxOfOrNull { it.lastModified() }?.takeIf { it > 0 }

    /** Hash of the slot's stored copy, limited to [entries] (what a restore would write). */
    fun hashStored(entries: List<LiveEntry>, gameKey: String, slotId: Long): String? {
        val dir = slotDir(gameKey, slotId)
        return hash(entries.associate { it.index to filesUnder(File(dir, "${it.index}")) })
    }

    /**
     * Copy the live save set into the slot. Returns the stored hash (null = nothing to store).
     * If [accept] rejects the copy's hash, the slot keeps its previous contents and this throws
     * [CaptureMismatchException].
     */
    fun capture(
        entries: List<LiveEntry>, gameKey: String, slotId: Long,
        accept: (String?) -> Boolean = { true }
    ): String? {
        val dest = slotDir(gameKey, slotId)
        val tmp = File(dest.path + ".tmp").apply { deleteRecursively() }
        val stored = entries.associate { entry ->
            entry.index to entry.liveFiles().mapValues { (rel, src) ->
                copyDurably(src, File(tmp, "${entry.index}/$rel"))
            }
        }
        val storedHash = hash(stored)   // before the rename: `stored` points into tmp
        if (!accept(storedHash)) {
            tmp.deleteRecursively()
            throw CaptureMismatchException()
        }
        // Swap in the complete copy only once it is fully written.
        dest.deleteRecursively()
        if (tmp.exists() && !tmp.renameTo(dest)) error("Could not store save in $dest")
        return storedHash
    }

    /**
     * Replace the live save set with the slot's stored copy. An empty slot clears the live
     * save so the game starts fresh — callers must capture the live save first.
     */
    fun restore(entries: List<LiveEntry>, gameKey: String, slotId: Long) {
        val src = slotDir(gameKey, slotId)
        for (entry in entries) {
            if (entry.isDir) entry.file.deleteRecursively()
            else entry.liveFiles().values.forEach { it.delete() }

            val stored = File(src, "${entry.index}")
            if (!stored.exists()) continue
            val target = if (entry.isDir) entry.file else entry.file.parentFile ?: continue
            filesUnder(stored).forEach { (rel, f) -> copyDurably(f, File(target, rel)) }
        }
    }

    fun deleteSlot(gameKey: String, slotId: Long) {
        slotDir(gameKey, slotId).deleteRecursively()
    }

    private fun hash(entries: Map<Int, Map<String, File>>): String? {
        if (entries.values.all { it.isEmpty() }) return null
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        for ((index, files) in entries.toSortedMap()) {
            for ((rel, f) in files.toSortedMap()) {
                md.update("$index/$rel\u0000${f.length()}\u0000".toByteArray())
                f.inputStream().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

class CaptureMismatchException : Exception("The copied save doesn't match the live save")

/**
 * Copy and fsync, so the bytes are on storage, not just in the kernel's page cache, before the
 * emulator starts (≈ QSaveFile::commit()). Without it a crash or power loss right after the swap
 * could leave a truncated save.
 */
private fun copyDurably(src: File, dst: File): File {
    dst.parentFile?.mkdirs()
    src.inputStream().use { input ->
        FileOutputStream(dst).use { out ->
            input.copyTo(out, 64 * 1024)
            out.fd.sync()
        }
    }
    return dst
}

private fun filesUnder(dir: File): Map<String, File> =
    if (!dir.isDirectory) emptyMap()
    else dir.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(dir).path }
