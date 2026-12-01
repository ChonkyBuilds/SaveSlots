package com.saveslots.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A game is identified by ES-DE system + ROM file name ([gameKey] = "nds/Game (USA).nds"),
 * so the same file name on two systems gets separate slots.
 */
@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey val gameKey: String,
    /** Slot whose save this device's emulator currently holds. Per device: never in the slot folder. */
    val activeSlotId: Long?,
    /**
     * What that slot held (content hash) when this device last stored or loaded it. If the slot's
     * hash differs now, another device changed it via a synced slot folder.
     */
    val activeHash: String? = null
)

/**
 * What this device tracks for one game, beyond its emulator's save definition: per-entry on/off
 * overrides and files / folders the user added ([com.saveslots.data.model.GameTracking] as JSON).
 * Device-local, like profiles: the paths are this device's.
 */
@Entity(tableName = "game_tracking")
data class GameTrackingEntity(
    @PrimaryKey val gameKey: String,
    val json: String
)

/**
 * Which profile plays games launched without one (a launcher SaveSlots has no integration for):
 * [key] is a ROM folder (every game in it) or a single ROM file (that game only, wins over its
 * folder). Made by the setup wizard; device-local.
 */
@Entity(tableName = "launch_rules")
data class LaunchRuleEntity(
    @PrimaryKey val key: String,
    val profileId: String
)

@Entity(tableName = "save_slots", indices = [Index("gameKey")])
data class SaveSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameKey: String,
    val slotName: String,
    val createdAt: Long,
    val lastModifiedAt: Long,
    val contentHash: String?         // hash of the stored save set; null = empty slot
)

/**
 * One emulator enabled for one ES-DE system; becomes a `saveslots_*` command in ES-DE.
 * [id] ("nds/drastic") is passed back to us by ES-DE in the SS_PROFILE extra.
 */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val system: String,
    val esdeLabel: String,           // label shown in ES-DE, e.g. "saveslots_drastic"
    val sourceLabel: String,         // what it was derived from, e.g. "DraStic (Standalone)"
    val command: String,             // ES-DE launch command for the real emulator, unmodified
    val targetComponent: String,     // flattened ComponentName of the real emulator activity
    val matchKind: String,           // MatchKind name: how the launch command was found
    val definitionId: String,
    val layoutId: String,
    val baseDir: String,
    val enabledOptional: String = "" // comma-separated indices of enabled optional entries
) {
    val enabledOptionalSet: Set<Int>
        get() = enabledOptional.split(',').mapNotNull { it.toIntOrNull() }.toSet()
}
