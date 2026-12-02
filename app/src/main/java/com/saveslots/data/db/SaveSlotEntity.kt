package com.saveslots.data.db

import androidx.room.ColumnInfo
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
 * One emulator enabled for one system, with where it keeps saves. [launcherId] is the launcher
 * integration that made it (and writes it into its launcher's config, e.g. ES-DE's `saveslots_*`
 * commands), or "" for one made by the launch wizard. [id] ("nds/drastic") comes back in a
 * launch's SS_PROFILE extra; integrations other than ES-DE prefix theirs ("<launcherId>:…").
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
    val enabledOptional: String = "", // comma-separated indices of enabled optional entries
    @ColumnInfo(defaultValue = "")
    val launcherId: String = ""
) {
    val enabledOptionalSet: Set<Int>
        get() = enabledOptional.split(',').mapNotNull { it.toIntOrNull() }.toSet()
}
