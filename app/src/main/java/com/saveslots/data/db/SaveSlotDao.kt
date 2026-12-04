package com.saveslots.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SaveSlotDao {

    @Query("SELECT * FROM save_slots WHERE gameKey = :gameKey ORDER BY createdAt ASC")
    fun slotsForGame(gameKey: String): Flow<List<SaveSlotEntity>>

    @Query("SELECT * FROM save_slots WHERE id = :id")
    suspend fun slot(id: Long): SaveSlotEntity?

    @Query("SELECT * FROM save_slots WHERE gameKey = :gameKey")
    suspend fun slotsForGameNow(gameKey: String): List<SaveSlotEntity>

    @Query("SELECT * FROM save_slots")
    suspend fun allSlots(): List<SaveSlotEntity>

    @Query("SELECT * FROM games")
    suspend fun allGames(): List<GameEntity>

    @Insert
    suspend fun insertSlot(slot: SaveSlotEntity): Long

    /** Insert or replace, keeping [SaveSlotEntity.id] (rebuilding the index from the folder). */
    @Upsert
    suspend fun upsertSlot(slot: SaveSlotEntity)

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

    @Query("SELECT * FROM game_tracking WHERE gameKey = :gameKey")
    fun trackingFlow(gameKey: String): Flow<GameTrackingEntity?>

    @Query("SELECT * FROM game_tracking WHERE gameKey = :gameKey")
    suspend fun tracking(gameKey: String): GameTrackingEntity?

    @Upsert
    suspend fun upsertTracking(tracking: GameTrackingEntity)

    @Query("DELETE FROM game_tracking WHERE gameKey = :gameKey")
    suspend fun deleteTracking(gameKey: String)

    @Query("SELECT * FROM game_tracking ORDER BY gameKey")
    fun allTracking(): Flow<List<GameTrackingEntity>>

    @Query("SELECT * FROM game_tracking ORDER BY gameKey")
    suspend fun allTrackingNow(): List<GameTrackingEntity>

    @Query("DELETE FROM game_tracking")
    suspend fun deleteAllTracking()
}

@Dao
interface LaunchRuleDao {

    @Query("SELECT * FROM launch_rules ORDER BY `key`")
    fun all(): Flow<List<LaunchRuleEntity>>

    @Query("SELECT * FROM launch_rules WHERE `key` = :key")
    suspend fun get(key: String): LaunchRuleEntity?

    @Upsert
    suspend fun upsert(rule: LaunchRuleEntity)

    @Query("DELETE FROM launch_rules WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("SELECT * FROM launch_rules ORDER BY `key`")
    suspend fun allNow(): List<LaunchRuleEntity>

    @Query("DELETE FROM launch_rules")
    suspend fun deleteAll()
}

@Dao
interface EmulatorSetupDao {

    @Query("SELECT * FROM emulator_setups ORDER BY platform, packageName")
    fun all(): Flow<List<EmulatorSetupEntity>>

    @Query("SELECT * FROM emulator_setups ORDER BY platform, packageName")
    suspend fun allNow(): List<EmulatorSetupEntity>

    @Query("SELECT * FROM emulator_setups WHERE platform = :platform AND packageName = :packageName")
    suspend fun get(platform: String, packageName: String): EmulatorSetupEntity?

    @Upsert
    suspend fun upsert(setup: EmulatorSetupEntity)

    @Query("DELETE FROM emulator_setups WHERE platform = :platform AND packageName = :packageName")
    suspend fun delete(platform: String, packageName: String)

    @Query("DELETE FROM emulator_setups")
    suspend fun deleteAll()
}

@Dao
interface LauncherProfileDao {

    @Query("SELECT * FROM launcher_profiles ORDER BY platform, label")
    fun all(): Flow<List<LauncherProfileEntity>>

    @Query("SELECT * FROM launcher_profiles ORDER BY platform, label")
    suspend fun allNow(): List<LauncherProfileEntity>

    @Query("SELECT * FROM launcher_profiles WHERE id = :id")
    suspend fun get(id: String): LauncherProfileEntity?

    @Upsert
    suspend fun upsert(profile: LauncherProfileEntity)

    @Query("DELETE FROM launcher_profiles WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM launcher_profiles")
    suspend fun deleteAll()
}
