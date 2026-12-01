package com.saveslots.data.repository

import android.util.Log
import com.saveslots.data.db.GameEntity
import com.saveslots.data.db.SaveSlotDao
import com.saveslots.data.db.SaveSlotEntity
import com.saveslots.domain.copyTreeDurably
import com.saveslots.domain.newestUnder
import com.saveslots.data.preferences.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Save slots, stored in a user-visible folder ([root]) that is the source of truth; the Room
 * database is an index of it, rebuilt per game by [sync]. So slots survive uninstalling, and the
 * folder can be backed up, synced or moved to another device.
 *
 * ```
 * {root}/{system}/{romFile}/game.json          {"activeSlotId": 18}
 * {root}/{system}/{romFile}/{slotId}/slot.json  name, createdAt, savedAt, hash
 * {root}/{system}/{romFile}/{slotId}/save/...   the save set, {entryIndex}/... (SaveSetManager)
 * ```
 * Slot folders are named by id, so renaming a slot never moves files. Every change is written to
 * the folder first, then to the database. File work blocks: call from Dispatchers.IO, holding
 * [lock] (it serializes all slot file work, including moving the folder in setup).
 */
class SlotStore(private val dao: SaveSlotDao, private val prefs: AppPreferences) {

    val lock = Mutex()

    /** Read on every use, so a folder changed in setup applies everywhere at once. */
    suspend fun root() = File(prefs.slotsDir.first())

    fun slotsForGame(gameKey: String): Flow<List<SaveSlotEntity>> = dao.slotsForGame(gameKey)
    fun gameFlow(gameKey: String): Flow<GameEntity?> = dao.gameFlow(gameKey)
    suspend fun slot(id: Long): SaveSlotEntity? = dao.slot(id)
    suspend fun slotsNow(gameKey: String): List<SaveSlotEntity> = dao.slotsForGameNow(gameKey)
    suspend fun activeSlotId(gameKey: String): Long? = dao.game(gameKey)?.activeSlotId

    private suspend fun gameDir(gameKey: String) = File(root(), gameKey)
    private suspend fun slotDir(gameKey: String, id: Long) = File(gameDir(gameKey), id.toString())

    /** Where a slot's save set is stored: what SaveSetManager captures into and restores from. */
    suspend fun saveDir(gameKey: String, id: Long) = File(slotDir(gameKey, id), SAVE_DIR)

    suspend fun createSlot(gameKey: String, name: String): Long {
        val now = System.currentTimeMillis()
        val draft = SaveSlotEntity(gameKey = gameKey, slotName = name, createdAt = now, lastModifiedAt = now, contentHash = null)
        val slot = draft.copy(id = dao.insertSlot(draft))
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

    suspend fun setActiveSlot(gameKey: String, slotId: Long?) {
        writeJson(File(gameDir(gameKey), GAME_META), JSONObject().put("activeSlotId", slotId ?: JSONObject.NULL))
        dao.upsertGame(GameEntity(gameKey, slotId))
    }

    suspend fun deleteSlot(slotId: Long) {
        val slot = dao.slot(slotId) ?: return
        val dir = slotDir(slot.gameKey, slotId)
        if (!dir.deleteRecursively()) throw IOException("Could not delete $dir")
        dao.deleteSlot(slot)
        if (activeSlotId(slot.gameKey) == slotId) setActiveSlot(slot.gameKey, null)
    }

    /**
     * Bring the database in line with [gameKey]'s folder (the folder wins): slot folders become
     * rows, rows without a folder are dropped, the active slot comes from game.json. A slot whose
     * files are newer than its slot.json was changed outside SaveSlots (edited, restored from a
     * backup, synced): its hash is recomputed with [hashOf] (the save folder → its hash).
     * Throws, changing nothing, if the root folder can't be used.
     */
    suspend fun sync(gameKey: String, hashOf: (File) -> String?) {
        ensureRoot()
        val seen = mutableSetOf<Long>()
        val dirs = gameDir(gameKey).listFiles { f -> f.isDirectory && !f.name.endsWith(".tmp") }.orEmpty()
        for (found in dirs) {
            val meta = readSlotMeta(found, gameKey)
            var slot = meta ?: run {
                // A folder without (valid) slot.json, e.g. copied in by hand: adopt it.
                val t = found.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
                SaveSlotEntity(gameKey = gameKey, slotName = "Slot ${found.name}", createdAt = t, lastModifiedAt = t, contentHash = null)
            }
            // The folder name is the id. Give it a fresh one if it isn't a number or another
            // game already uses that id (folders brought over from another device).
            var dir = found
            val folderId = found.name.toLongOrNull()
            if (folderId == null || dao.slot(folderId)?.let { it.gameKey != gameKey } == true) {
                val id = dao.insertSlot(slot.copy(id = 0))
                dir = slotDir(gameKey, id)
                if (!found.renameTo(dir)) {
                    dao.deleteSlot(slot.copy(id = id))
                    Log.e(TAG, "Couldn't rename $found to $dir; skipped")
                    continue
                }
                slot = slot.copy(id = id)
            } else {
                slot = slot.copy(id = folderId)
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

        val active = readJson(File(gameDir(gameKey), GAME_META))
            ?.optLong("activeSlotId", -1)?.takeIf { it in seen }
        dao.upsertGame(GameEntity(gameKey, active))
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
        for (game in dao.allGames()) {
            writeJson(File(gameDir(game.gameKey), GAME_META),
                JSONObject().put("activeSlotId", game.activeSlotId ?: JSONObject.NULL))
        }
        legacy.deleteRecursively()
        Log.e(TAG, "Moved slots from $legacy to ${root()}")
    }

    /** What changing the slot folder to a new one would involve; see [checkNewRoot]. */
    data class RootChange(val target: File, val currentHasSlots: Boolean, val targetHasSlots: Boolean)

    /** Null if [to] is the current folder. Throws if one folder is inside the other. */
    suspend fun checkNewRoot(to: File): RootChange? {
        val src = root().canonicalFile
        val dst = to.canonicalFile
        if (src == dst) return null
        if (dst.path.startsWith(src.path + File.separator) || src.path.startsWith(dst.path + File.separator))
            throw IOException("The new folder can't be inside the current one, or the other way round.")
        return RootChange(dst, hasSlots(src), hasSlots(dst))
    }

    /**
     * Move the slots to [to] (which must hold none) and use it: copies, checks every file
     * arrived, switches, then deletes the old folder. Call holding [lock].
     */
    suspend fun moveRoot(to: File) {
        val src = root().canonicalFile
        val dst = to.canonicalFile
        if (hasSlots(dst)) throw IOException("$dst already contains save slots.")
        copyTreeDurably(src, dst)
        if (treeSummary(src) != treeSummary(dst)) throw IOException("Copying the save slots to $dst failed; nothing was changed.")
        prefs.setSlotsDir(dst.path)
        src.deleteRecursively()
        Log.e(TAG, "Moved slots to $dst")
    }

    /**
     * Use [to] as it is, leaving the current folder untouched. Call holding [lock].
     * The emulators' current saves belong to the old folder's slots, so [to]'s active-slot
     * markers are cleared: otherwise the next backup would copy a current save over whatever
     * [to] marks active (e.g. a slot in a backup). The backup then makes a slot with the same
     * content active, or stores the save in a new "Recovered" slot.
     */
    suspend fun switchRoot(to: File) {
        val dst = to.canonicalFile
        if (!dst.isDirectory && !dst.mkdirs()) throw IOException("Can't create $dst")
        dst.listFiles { f -> f.isDirectory }.orEmpty()
            .flatMap { sys -> sys.listFiles { f -> File(f, GAME_META).isFile }.orEmpty().toList() }
            .forEach { game -> writeJson(File(game, GAME_META), JSONObject().put("activeSlotId", JSONObject.NULL)) }
        prefs.setSlotsDir(dst.path)
        Log.e(TAG, "Switched slot folder to $dst")
    }

    private suspend fun ensureRoot() {
        val root = root()
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Can't create the save slot folder $root")
        if (!root.canWrite()) throw IOException("Can't write to the save slot folder $root")
        File(root, ".nomedia").let { if (!it.exists()) it.createNewFile() }   // keep media apps out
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
        const val GAME_META = "game.json"
        const val SAVE_DIR = "save"

        private fun hasSlots(dir: File) = dir.listFiles { f -> f.isDirectory }?.isNotEmpty() == true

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
