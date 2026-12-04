package com.saveslots.data.repository

import android.util.Log
import com.saveslots.data.db.GameEntity
import com.saveslots.data.db.GameTrackingEntity
import com.saveslots.data.db.SaveSlotDao
import com.saveslots.data.db.SaveSlotEntity
import com.saveslots.data.model.GameTracking
import com.saveslots.data.preferences.AppPreferences
import com.saveslots.domain.copyTreeDurably
import com.saveslots.domain.newestUnder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.SecureRandom

/**
 * Save slots, stored in a user-visible folder ([root] = `{SaveSlots folder}/saves`) that is the
 * source of truth for the slots themselves; the Room database indexes it, rebuilt per game by
 * [sync]. So slots survive uninstalling, and the folder can be backed up, moved, or synced between
 * devices (only `saves`: the rest of the SaveSlots folder, [home], is this device's setup).
 *
 * ```
 * {root}/{system}/{romFile}/{slotId}/slot.json  name, createdAt, savedAt, hash
 * {root}/{system}/{romFile}/{slotId}/save/...   the save set, {entryKey}/... + .entries (SaveSetManager)
 * ```
 * - Slot ids are random ([newSlotId]), so devices sharing the folder never reuse one. Folders are
 *   named by id, so renaming a slot never moves files.
 * - Which slot is active is per device (it says whose save this device's emulator holds), so it
 *   lives only in the database ([GameEntity]), never in the shared folder.
 *
 * Every change is written to the folder first, then to the database. File work blocks: call from
 * Dispatchers.IO, holding [lock] (it serializes all slot file work, including folder changes).
 */
class SlotStore(private val dao: SaveSlotDao, private val prefs: AppPreferences) {

    val lock = Mutex()
    private val random = SecureRandom()

    /** The SaveSlots folder. Read on every use, so a folder changed in setup applies everywhere at once. */
    suspend fun home() = File(prefs.rootDir.first())

    /** The slot folder: always `saves` inside the SaveSlots folder. */
    suspend fun root() = File(home(), SAVES_DIR)

    /** [adoptLooseSlots] has run for this folder (once per process and folder). */
    @Volatile private var adoptedIn: File? = null

    fun slotsForGame(gameKey: String): Flow<List<SaveSlotEntity>> = dao.slotsForGame(gameKey)
    fun gameFlow(gameKey: String): Flow<GameEntity?> = dao.gameFlow(gameKey)
    suspend fun slot(id: Long): SaveSlotEntity? = dao.slot(id)
    suspend fun slotsNow(gameKey: String): List<SaveSlotEntity> = dao.slotsForGameNow(gameKey)
    suspend fun game(gameKey: String): GameEntity? = dao.game(gameKey)

    /** What this device tracks for [gameKey] beyond the emulator's defaults. Device-local: DB only. */
    suspend fun tracking(gameKey: String): GameTracking = GameTracking.parse(dao.tracking(gameKey)?.json)

    /** Every game's tracking, by game key. */
    suspend fun allTracking(): Map<String, GameTracking> =
        dao.allTrackingNow().associate { it.gameKey to GameTracking.parse(it.json) }

    suspend fun setTracking(gameKey: String, t: GameTracking) =
        if (t == GameTracking()) dao.deleteTracking(gameKey)
        else dao.upsertTracking(GameTrackingEntity(gameKey, t.serialize()))

    private suspend fun gameDir(gameKey: String) = File(root(), gameKey)
    private suspend fun slotDir(gameKey: String, id: Long) = File(gameDir(gameKey), id.toString())

    /** Where a slot's save set is stored: what SaveSetManager captures into and restores from. */
    suspend fun saveDir(gameKey: String, id: Long) = File(slotDir(gameKey, id), SAVE_DIR)

    /**
     * A random positive id above the old counter range: unique across devices for all practical
     * purposes (63 random bits), unlike the database's own counter, which every device starts at 1.
     */
    private suspend fun newSlotId(): Long {
        while (true) {
            val id = random.nextLong() and Long.MAX_VALUE
            if (id > LEGACY_MAX_ID && dao.slot(id) == null) return id
        }
    }

    suspend fun createSlot(gameKey: String, name: String): Long {
        val now = System.currentTimeMillis()
        val slot = SaveSlotEntity(id = newSlotId(), gameKey = gameKey, slotName = name,
            createdAt = now, lastModifiedAt = now, contentHash = null)
        dao.insertSlot(slot)
        try {
            writeSlotMeta(slot)
        } catch (e: IOException) {
            dao.deleteSlot(slot)
            throw e
        }
        return slot.id
    }

    /** Record that the slot's stored content changed. [savedAt]: the save file's time; null = now. */
    suspend fun setSlotContent(slotId: Long, hash: String?, savedAt: Long? = null) {
        val slot = dao.slot(slotId) ?: return
        update(slot.copy(contentHash = hash, lastModifiedAt = savedAt ?: System.currentTimeMillis()))
    }

    suspend fun renameSlot(slotId: Long, newName: String) {
        val slot = dao.slot(slotId) ?: return
        update(slot.copy(slotName = newName))
    }

    private suspend fun update(slot: SaveSlotEntity) {
        writeSlotMeta(slot)
        dao.updateSlot(slot)
    }

    /**
     * This device's emulator now holds [slotId]'s save, whose content hashes to [hash]
     * (see [GameEntity.activeHash]). Device-local: database only.
     */
    suspend fun setActiveSlot(gameKey: String, slotId: Long?, hash: String?) =
        dao.upsertGame(GameEntity(gameKey, slotId, hash.takeIf { slotId != null }))

    suspend fun deleteSlot(slotId: Long) {
        val slot = dao.slot(slotId) ?: return
        val dir = slotDir(slot.gameKey, slotId)
        if (!dir.deleteRecursively()) throw IOException("Could not delete $dir")
        dao.deleteSlot(slot)
        if (game(slot.gameKey)?.activeSlotId == slotId) setActiveSlot(slot.gameKey, null, null)
    }

    /**
     * Bring the database in line with [gameKey]'s folder (the folder wins): slot folders become
     * rows, rows without a folder are dropped (and stop being active). A folder whose name isn't
     * a fresh-style id (hand-made, an old counter id, or one another game uses) gets a new random
     * id. A slot whose files are newer than its slot.json was changed outside SaveSlots (edited,
     * restored from a backup, synced): its hash is recomputed with [hashOf] (save folder → hash).
     * Throws, changing nothing, if the root folder can't be used.
     */
    suspend fun sync(gameKey: String, hashOf: (File) -> String?) {
        ensureRoot()
        var game = dao.game(gameKey)
        val seen = mutableSetOf<Long>()
        val dirs = gameDir(gameKey).listFiles { f -> f.isDirectory && !f.name.endsWith(".tmp") }.orEmpty()
        for (found in dirs) {
            val meta = readSlotMeta(found, gameKey)
            var slot = meta ?: run {
                // A folder without (valid) slot.json, e.g. copied in by hand: adopt it.
                val t = found.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
                SaveSlotEntity(gameKey = gameKey, slotName = "Slot ${found.name}", createdAt = t, lastModifiedAt = t, contentHash = null)
            }
            var dir = found
            val folderId = found.name.toLongOrNull()
            val needsNewId = folderId == null || folderId <= LEGACY_MAX_ID ||
                dao.slot(folderId)?.let { it.gameKey != gameKey } == true
            if (needsNewId) {
                // Old counter ids (1, 2, …) clash between devices sharing the folder: replace them.
                val id = newSlotId()
                dir = slotDir(gameKey, id)
                if (!found.renameTo(dir)) {
                    Log.e(TAG, "Couldn't rename $found to $dir; skipped")
                    continue
                }
                folderId?.let { old ->
                    dao.slot(old)?.takeIf { it.gameKey == gameKey }?.let { dao.deleteSlot(it) }
                    if (game?.activeSlotId == old) game = game?.copy(activeSlotId = id)
                }
                slot = slot.copy(id = id)
                writeSlotMeta(slot)   // its "id" field
                Log.e(TAG, "Slot folder $found of $gameKey is now $id")
            } else {
                slot = slot.copy(id = folderId!!)
            }

            val save = File(dir, SAVE_DIR)
            if (meta == null || newestUnder(save) > File(dir, SLOT_META).lastModified()) {
                val hash = hashOf(save)
                if (meta == null || hash != slot.contentHash) {
                    val savedAt = save.walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() }
                    slot = slot.copy(contentHash = hash, lastModifiedAt = savedAt ?: System.currentTimeMillis())
                    Log.e(TAG, "Slot ${slot.id} of $gameKey changed outside SaveSlots; rehashed")
                }
                writeSlotMeta(slot)   // also marks it checked (newer than its files)
            }
            dao.upsertSlot(slot)
            seen += slot.id
        }
        dao.slotsForGameNow(gameKey).filter { it.id !in seen }.forEach { dao.deleteSlot(it) }

        // The active slot is this device's own record; drop it if its slot is gone.
        val g = game
        if (g != null && g.activeSlotId != null && g.activeSlotId !in seen) setActiveSlot(gameKey, null, null)
        else if (g != dao.game(gameKey)) g?.let { dao.upsertGame(it) }
        // Older versions kept the active slot in the shared folder; that was wrong across devices.
        File(gameDir(gameKey), LEGACY_GAME_META).delete()
    }

    /**
     * One-time move from the old private storage (`filesDir/games/{gameKey}/slots/{id}/...`),
     * for every game in the database. The old folder is deleted only once every copy checks out.
     */
    suspend fun migrateFrom(legacy: File) {
        if (!legacy.exists()) return
        ensureRoot()
        for (slot in dao.allSlots()) {
            val src = File(legacy, "${slot.gameKey}/slots/${slot.id}")
            val dst = saveDir(slot.gameKey, slot.id)
            if (src.exists()) {
                dst.deleteRecursively()
                copyTreeDurably(src, dst)
                if (treeSummary(src) != treeSummary(dst)) throw IOException("Moving slot ${slot.id} to $dst failed")
            }
            writeSlotMeta(slot)
        }
        legacy.deleteRecursively()
        Log.e(TAG, "Moved slots from $legacy to ${root()}")
    }

    /**
     * What changing the SaveSlots folder to [target] would involve; see [checkNewHome].
     * [currentHasContent]: the current folder holds anything (slots, setup, definitions).
     * [targetHasSlots] / [targetHasConfig]: [target] is a SaveSlots folder already.
     */
    data class HomeChange(
        val target: File,
        val currentHasContent: Boolean,
        val targetHasSlots: Boolean,
        val targetHasConfig: Boolean
    )

    /** Null if [to] is the current SaveSlots folder. Throws if one folder is inside the other. */
    suspend fun checkNewHome(to: File, hasConfig: (File) -> Boolean): HomeChange? {
        val src = home().canonicalFile
        val dst = to.canonicalFile
        if (src == dst) return null
        if (dst.path.startsWith(src.path + File.separator) || src.path.startsWith(dst.path + File.separator))
            throw IOException("The new folder can't be inside the current one, or the other way round.")
        val content = src.listFiles { f -> f.name != NOMEDIA }?.isNotEmpty() == true
        return HomeChange(dst, content, countGames(dst) > 0, hasConfig(dst))
    }

    /**
     * Move the whole SaveSlots folder (slots, setup, definitions) to [to] (which must hold no
     * slots) and use it: copies, checks every file arrived, switches, then deletes the old
     * folder. Call holding [lock].
     */
    suspend fun moveHome(to: File) {
        val src = home().canonicalFile
        val dst = to.canonicalFile
        if (countGames(dst) > 0) throw IOException("$dst already contains save slots.")
        copyTreeDurably(src, dst)
        if (treeSummary(src) != treeSummary(dst)) throw IOException("Copying to $dst failed; nothing was changed.")
        prefs.setRootDir(dst.path)
        src.deleteRecursively()
        Log.e(TAG, "Moved the SaveSlots folder to $dst")
    }

    /**
     * Use [to] as it is, leaving the current folder untouched. Call holding [lock].
     * Active slots need no fixing: they're this device's records, and [sync] drops any whose slot
     * isn't in [to]. Then the next backup makes a slot with identical content active, or stores
     * the emulator's save in a new "Recovered" slot.
     */
    suspend fun switchHome(to: File) {
        val dst = to.canonicalFile
        if (!dst.isDirectory && !dst.mkdirs()) throw IOException("Can't create $dst")
        prefs.setRootDir(dst.path)
        Log.e(TAG, "Switched the SaveSlots folder to $dst")
    }

    private suspend fun ensureRoot() {
        val home = home()
        if (adoptedIn != home) {
            adoptLooseSlots(home)
            adoptedIn = home
        }
        val root = root()
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Can't create the save slot folder $root")
        if (!root.canWrite()) throw IOException("Can't write to the save slot folder $root")
        File(root, NOMEDIA).let { if (!it.exists()) it.createNewFile() }   // keep media apps out
    }

    private suspend fun writeSlotMeta(slot: SaveSlotEntity) = writeJson(
        File(slotDir(slot.gameKey, slot.id), SLOT_META),
        JSONObject()
            .put("id", slot.id)
            .put("name", slot.slotName)
            .put("createdAt", slot.createdAt)
            .put("savedAt", slot.lastModifiedAt)
            .put("hash", slot.contentHash ?: JSONObject.NULL)
    )

    private fun readSlotMeta(dir: File, gameKey: String): SaveSlotEntity? {
        val j = readJson(File(dir, SLOT_META)) ?: return null
        val name = j.optString("name").takeIf { it.isNotBlank() } ?: return null
        val created = j.optLong("createdAt", 0).takeIf { it > 0 } ?: return null
        return SaveSlotEntity(
            gameKey = gameKey,
            slotName = name,
            createdAt = created,
            lastModifiedAt = j.optLong("savedAt", created),
            contentHash = if (j.isNull("hash")) null else j.optString("hash")
        )
    }

    companion object {
        private const val TAG = "SaveSlots"
        const val SLOT_META = "slot.json"
        const val SAVE_DIR = "save"
        /** The slot folder inside the SaveSlots folder. */
        const val SAVES_DIR = "saves"
        private const val NOMEDIA = ".nomedia"
        /** SaveSlots' own folders next to `saves`; never taken for a system's slots. */
        private val OWN_DIRS = setOf(SAVES_DIR, "config", "emulators")
        /** Kept the active slot in the shared folder; deleted on sync. */
        private const val LEGACY_GAME_META = "game.json"

        /** Ids up to this came from a per-device counter and are replaced by random ones. */
        private const val LEGACY_MAX_ID = 1_000_000_000L

        /** Whether [dir] looks like one system's slots: game folders holding slot folders. */
        private fun isSystemSlots(dir: File) = dir.listFiles { f -> f.isDirectory }.orEmpty().any { game ->
            game.listFiles { f -> f.isDirectory }.orEmpty().any { slot ->
                File(slot, SLOT_META).isFile || File(slot, SAVE_DIR).isDirectory
            }
        }

        /** System folders of slots lying directly in the SaveSlots folder (from when it was the slot folder). */
        private fun looseSystems(home: File) =
            home.listFiles { f -> f.isDirectory && f.name !in OWN_DIRS && isSystemSlots(f) }.orEmpty().toList()

        /** Games with slots in the SaveSlots folder [home] (in `saves`, or still loose). */
        fun countGames(home: File): Int {
            fun games(sys: File) = sys.listFiles { f -> f.isDirectory }?.size ?: 0
            val saved = File(home, SAVES_DIR).listFiles { f -> f.isDirectory }.orEmpty().sumOf(::games)
            return saved + looseSystems(home).sumOf(::games)
        }

        /**
         * Slots that lie directly in the SaveSlots folder [home] (it used to be the slot folder)
         * move into `saves`, by renaming folders: nothing is copied. Merged down to single slots
         * where `saves` has the system or game already (slot ids are random, so they don't clash;
         * a slot that somehow exists in both is left where it is and logged). Call holding [lock].
         */
        fun adoptLooseSlots(home: File) {
            val saves = File(home, SAVES_DIR)
            for (sys in looseSystems(home)) {
                saves.mkdirs()
                moveMerging(sys, File(saves, sys.name), levels = 2)
            }
        }

        /**
         * Moves [src] to [dst] by renaming; if [dst] exists, moves [src]'s folders into it the same
         * way, [levels] deep (system → game → slot). Leftover files (e.g. an old game.json) stay;
         * emptied folders are removed.
         */
        private fun moveMerging(src: File, dst: File, levels: Int) {
            if (!dst.exists()) {
                if (src.renameTo(dst)) Log.e(TAG, "Moved $src to $dst") else Log.e(TAG, "Could not move $src to $dst")
                return
            }
            if (levels == 0) { Log.e(TAG, "Not moving $src: $dst exists"); return }
            for (child in src.listFiles { f -> f.isDirectory }.orEmpty()) moveMerging(child, File(dst, child.name), levels - 1)
            if (src.listFiles()?.isEmpty() == true) src.delete()
        }

        /** File count and total size, to check a copy is complete. */
        private fun treeSummary(dir: File): Pair<Int, Long> {
            val files = dir.walkTopDown().filter { it.isFile }.toList()
            return files.size to files.sumOf { it.length() }
        }

        private fun readJson(f: File): JSONObject? =
            runCatching { JSONObject(f.readText()) }.getOrNull()

        /** Write via a temp file + rename, so a crash never leaves a half-written file. */
        private fun writeJson(f: File, j: JSONObject) {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            FileOutputStream(tmp).use { out ->
                out.write(j.toString(2).toByteArray())
                out.fd.sync()
            }
            if (!tmp.renameTo(f)) throw IOException("Could not write $f")
        }
    }
}
