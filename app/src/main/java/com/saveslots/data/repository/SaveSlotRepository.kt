package com.saveslots.data.repository

import com.saveslots.data.db.GameEntity
import com.saveslots.data.db.SaveSlotDao
import com.saveslots.data.db.SaveSlotEntity
import kotlinx.coroutines.flow.Flow

class SaveSlotRepository(private val dao: SaveSlotDao) {

    fun slotsForGame(gameKey: String): Flow<List<SaveSlotEntity>> = dao.slotsForGame(gameKey)

    fun gameFlow(gameKey: String): Flow<GameEntity?> = dao.gameFlow(gameKey)

    suspend fun slot(id: Long): SaveSlotEntity? = dao.slot(id)

    suspend fun activeSlotId(gameKey: String): Long? = dao.game(gameKey)?.activeSlotId

    suspend fun setActiveSlot(gameKey: String, slotId: Long?) =
        dao.upsertGame(GameEntity(gameKey, slotId))

    suspend fun createSlot(gameKey: String, name: String): Long {
        val now = System.currentTimeMillis()
        return dao.insertSlot(
            SaveSlotEntity(gameKey = gameKey, slotName = name, createdAt = now, lastModifiedAt = now, contentHash = null)
        )
    }

    /** Record that the slot's stored content changed. */
    /** [savedAt]: when the game wrote this save (file time); null = unknown, use now. */
    suspend fun setSlotContent(slotId: Long, hash: String?, savedAt: Long? = null) {
        val slot = dao.slot(slotId) ?: return
        dao.updateSlot(slot.copy(contentHash = hash, lastModifiedAt = savedAt ?: System.currentTimeMillis()))
    }

    suspend fun renameSlot(slotId: Long, newName: String) {
        val slot = dao.slot(slotId) ?: return
        dao.updateSlot(slot.copy(slotName = newName))
    }

    suspend fun deleteSlot(slotId: Long) {
        val slot = dao.slot(slotId) ?: return
        dao.deleteSlot(slot)
        if (activeSlotId(slot.gameKey) == slotId) setActiveSlot(slot.gameKey, null)
    }
}
