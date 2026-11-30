package com.saveslots.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SaveSlotDao {

    @Query("SELECT * FROM save_slots WHERE gameKey = :gameKey ORDER BY createdAt ASC")
    fun slotsForGame(gameKey: String): Flow<List<SaveSlotEntity>>

    @Query("SELECT * FROM save_slots WHERE id = :id")
    suspend fun slot(id: Long): SaveSlotEntity?

    @Insert
    suspend fun insertSlot(slot: SaveSlotEntity): Long

    @Update
    suspend fun updateSlot(slot: SaveSlotEntity)

    @Delete
    suspend fun deleteSlot(slot: SaveSlotEntity)

    @Query("SELECT * FROM games WHERE gameKey = :gameKey")
    fun gameFlow(gameKey: String): Flow<GameEntity?>

    @Query("SELECT * FROM games WHERE gameKey = :gameKey")
    suspend fun game(gameKey: String): GameEntity?

    @Upsert
    suspend fun upsertGame(game: GameEntity)
}

@Dao
interface ProfileDao {

    @Query("SELECT * FROM profiles ORDER BY system, esdeLabel")
    fun all(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles ORDER BY system, esdeLabel")
    suspend fun allNow(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun get(id: String): ProfileEntity?

    @Upsert
    suspend fun upsert(profile: ProfileEntity)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: String)
}
