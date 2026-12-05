package com.saveslots.domain

import com.saveslots.data.model.CustomEntry
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.GameTracking
import com.saveslots.data.model.SaveLayout
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * One resolved entry of a save set: a concrete folder, or a file pattern (`*` allowed in the
 * file name) in a concrete directory. [key] names its folder in a slot: the definition entry's
 * index ("0", "1", …) or a [CustomEntry.key] ("c…") for a file / folder the user added.
 * [rom] is the game's ROM file: never part of a save, even when a pattern like `{romName}.*`
 * or a tracked folder would include it.
 */
data class LiveEntry(val key: String, val isDir: Boolean, val file: File, val rom: File? = null) {

    /** Files currently present for this entry, keyed by path relative to the entry. */
    fun liveFiles(): Map<String, File> {
        val found = if (isDir) filesUnder(file)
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
        val romPath = rom?.absoluteFile?.normalize() ?: return found
        return found.filterValues { it.absoluteFile.normalize() != romPath }
    }

    /** Whether the game's ROM is inside this (folder) entry, so it can't be cleared wholesale. */
    val containsRom: Boolean
        get() = isDir && rom != null &&
            rom.absoluteFile.normalize().path.startsWith(file.absoluteFile.normalize().path + File.separator)
}

/**
 * Where an emulator keeps one platform's saves, ready to use for a launch: the emulator setup's
 * definition and layout, with the base folder resolved for the launch (e.g. {core}).
 */
data class SaveStrategy(
    val definition: EmulatorDefinition,
    val layout: SaveLayout,
    val baseDir: String,
    val enabledOptional: Set<Int>
)

/** A save-set entry as the game menu lists it, tracked or not. */
data class TrackableEntry(
    val entry: LiveEntry,
    val tracked: Boolean,
    val label: String?,            // the definition's label for an optional entry ("Save states")
    val definitionIndex: Int?,     // null for a file / folder the user added
    val custom: CustomEntry?
)

/**
 * Moves save sets between the emulator's live location and a slot's stored copy, a folder
 * `{saveDir}/{entryKey}/...` (where slots live is up to [com.saveslots.data.repository.SlotStore]).
 *
 * Slots are compared by a content hash rather than timestamps: copying resets mtimes and
 * handheld storage reports them unreliably.
 */
class SaveSetManager {

    /**
     * The entries a load or save works on: those [tracking] (or the setup's defaults) switch on.
     * Without a [strategy] (an emulator SaveSlots doesn't know) only the game's own picks.
     */
    fun resolve(
        strategy: SaveStrategy?, rom: RomIdentity, tracking: GameTracking = GameTracking()
    ): List<LiveEntry> = trackable(strategy, rom, tracking).filter { it.tracked }.map { it.entry }

    /**
     * Identifies where [strategy]'s emulator keeps this game's save, as the resolved paths of the
     * layout's required entries (optional ones like save states, and the game's own picks, don't
     * change where the save is). Two apps writing the same files share a location (melonDS and
     * its nightly build set to one folder); each RetroArch core folder is its own. "" without a
     * strategy (the game's own picks only: one location per game).
     */
    fun location(strategy: SaveStrategy?, rom: RomIdentity): String {
        val st = strategy ?: return ""
        val base = File(rom.expand(st.baseDir))
        return st.layout.entries.filter { it.optionalLabel == null }
            .map { File(base, rom.expand(it.path)).normalize().path }
            .sorted().joinToString("\n")
    }

    /** Every entry the game could track: the strategy's (on or off), then the user's own. */
    fun trackable(strategy: SaveStrategy?, rom: RomIdentity, tracking: GameTracking): List<TrackableEntry> {
        val own = strategy?.let { st ->
            val base = File(rom.expand(st.baseDir))
            st.layout.entries.mapIndexed { i, entry ->
                val default = entry.optionalLabel == null || i in st.enabledOptional
                TrackableEntry(
                    LiveEntry("$i", entry.isDir, File(base, rom.expand(entry.path)).normalize(), rom.romFile),
                    tracked = tracking.overrides[GameTracking.overrideKey(st.definition.id, i)] ?: default,
                    label = entry.optionalLabel, definitionIndex = i, custom = null
                )
            }
        }.orEmpty()
        return own + tracking.custom.map { c ->
            TrackableEntry(LiveEntry(c.key, c.isDir, File(c.path), rom.romFile), tracked = true, label = null,
                definitionIndex = null, custom = c)
        }
    }

    /** Hash of the live save set, or null when no save exists yet. */
    fun hashLive(entries: List<LiveEntry>): String? =
        hash(entries.associate { it.key to it.liveFiles() })

    /** Newest modification time of the live save files; null if none (or unknown: 0). */
    fun liveModifiedAt(entries: List<LiveEntry>): Long? =
        entries.flatMap { it.liveFiles().values }.maxOfOrNull { it.lastModified() }?.takeIf { it > 0 }

    /** Hash of the slot's stored copy of [entries] it holds (what a restore would write). */
    fun hashStored(entries: List<LiveEntry>, saveDir: File): String? =
        hash(held(entries, saveDir).associate { it.key to filesUnder(File(saveDir, it.key)) })

    /**
     * Hash of everything the slot holds, whatever its entries mean: for a slot in another
     * definition's format, whose entries the current one can't resolve.
     */
    fun hashHeld(saveDir: File): String? =
        hash(storedKeys(saveDir).associateWith { filesUnder(File(saveDir, it)) })

    /**
     * The [entries] a slot's stored copy speaks for; a load leaves the others alone. A slot
     * records them in [ENTRIES_FILE] when saved. A slot never saved (no save folder) holds
     * everything, all empty: loading it starts the game fresh. A slot without the record (made
     * by hand) holds the entries it has a folder for.
     */
    fun held(entries: List<LiveEntry>, saveDir: File): List<LiveEntry> {
        if (!saveDir.exists()) return entries
        val keys = storedKeys(saveDir)
        return entries.filter { it.key in keys }
    }

    /** The entry keys a slot holds: recorded ones; for a slot without the record, its entry folders. */
    fun storedKeys(saveDir: File): Set<String> =
        File(saveDir, ENTRIES_FILE).takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() }?.toSet()
            ?: saveDir.listFiles { f -> f.isDirectory }.orEmpty().map { it.name }.toSet()

    /**
     * Copy the live save set into the slot. Returns the stored hash (null = nothing to store).
     * If [accept] rejects the copy's hash, the slot keeps its previous contents and this throws
     * [CaptureMismatchException]. What the slot holds for entries not in [entries] (untracked
     * since) is kept as it is, if [keep] says so: untracked items are left alone, but entries of
     * another definition (the slot was in another format) mean nothing now and are dropped.
     */
    fun capture(
        entries: List<LiveEntry>, dest: File,
        accept: (String?) -> Boolean = { true },
        keep: (String) -> Boolean = { true }
    ): String? {
        val tmp = File(dest.path + ".tmp").apply { deleteRecursively(); mkdirs() }
        val stored = entries.associate { entry ->
            entry.key to entry.liveFiles().mapValues { (rel, src) ->
                copyDurably(src, File(tmp, "${entry.key}/$rel"))
            }
        }
        val storedHash = hash(stored)   // before the rename: `stored` points into tmp
        if (!accept(storedHash)) {
            tmp.deleteRecursively()
            throw CaptureMismatchException()
        }
        val tracked = entries.map { it.key }.toSet()
        val kept = mutableSetOf<String>()
        if (dest.isDirectory) {
            for (key in storedKeys(dest) - tracked) {
                if (!keep(key)) continue
                File(dest, key).takeIf { it.exists() }?.let { if (!it.renameTo(File(tmp, key))) error("Could not keep $it") }
                kept += key
            }
        }
        File(tmp, ENTRIES_FILE).writeText((tracked + kept).sorted().joinToString("\n"))
        // Swap in the complete copy only once it is fully written.
        dest.deleteRecursively()
        if (!tmp.renameTo(dest)) error("Could not store save in $dest")
        return storedHash
    }

    /**
     * Replace the live save set with the slot's stored copy, for the entries the slot holds
     * ([held]); others are left alone. An empty slot clears the live save so the game starts
     * fresh — callers must capture the live save first.
     */
    fun restore(entries: List<LiveEntry>, src: File) {
        for (entry in held(entries, src)) {
            if (entry.isDir && !entry.containsRom) entry.file.deleteRecursively()
            else entry.liveFiles().values.forEach { it.delete() }   // never the ROM

            val stored = File(src, entry.key)
            if (!stored.exists()) continue
            val target = if (entry.isDir) entry.file else entry.file.parentFile ?: continue
            filesUnder(stored).forEach { (rel, f) -> copyDurably(f, File(target, rel)) }
        }
    }

    /**
     * Definition entries ("0", "1", …) in numeric order, then the user's ("c…"). The digest input
     * is unchanged from when keys were plain indices, so existing slots keep their hashes.
     */
    private fun hash(entries: Map<String, Map<String, File>>): String? {
        if (entries.values.all { it.isEmpty() }) return null
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        val order = compareBy<String>({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it })
        for ((index, files) in entries.toSortedMap(order)) {
            for ((rel, f) in files.toSortedMap()) {
                md.update("$index/$rel\u0000${f.length()}\u0000".toByteArray())
                f.inputStream().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** A definition entry's key ("0", "1", …), as opposed to a file / folder the user added ("c…"). */
        fun isDefinitionKey(key: String) = key.toIntOrNull() != null

        /** In a slot's save folder: the entry keys it holds, one per line. */
        const val ENTRIES_FILE = ".entries"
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

/** Copy a folder tree, fsyncing each file (moving slot storage). */
fun copyTreeDurably(src: File, dst: File) {
    filesUnder(src).forEach { (rel, f) -> copyDurably(f, File(dst, rel)) }
}

/** Newest modification time of anything (files and folders) under [dir], 0 if empty. */
fun newestUnder(dir: File): Long =
    if (!dir.exists()) 0 else dir.walkTopDown().maxOf { it.lastModified() }

private fun filesUnder(dir: File): Map<String, File> =
    if (!dir.isDirectory) emptyMap()
    else dir.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(dir).path }
