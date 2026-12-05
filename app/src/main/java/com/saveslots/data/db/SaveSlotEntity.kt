package com.saveslots.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Which slot one live save location holds, on this device. A game is identified by ES-DE system
 * + ROM file name ([gameKey] = "nds/Game (USA).nds"), so the same file name on two systems gets
 * separate slots. [location] is where an emulator keeps the game's save
 * ([com.saveslots.domain.SaveSetManager.location]): each emulator (or RetroArch core folder)
 * keeps its own copy, so each has its own record, and switching emulators never mistakes one's
 * stale copy for new progress. Per device: never in the slot folder.
 */
@Entity(tableName = "active_slots", primaryKeys = ["gameKey", "location"], indices = [Index("slotId")])
data class ActiveSlotEntity(
    val gameKey: String,
    val location: String,
    /** The slot whose save this location holds. */
    val slotId: Long,
    /**
     * What that slot held (content hash) when this location last stored or loaded it. If the
     * slot's hash differs now, it changed elsewhere: another device (synced slot folder) or
     * another emulator on this one.
     */
    val hash: String?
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
 * Which emulator plays games launched without a profile (a launcher SaveSlots has no integration
 * for): [key] is a ROM folder (every game in it) or a single ROM file (that game only, wins over
 * its folder). Made by the launch wizard; device-local. Where the saves are is the platform's
 * emulator setup for the app ([EmulatorSetupEntity]).
 */
@Entity(tableName = "launch_rules")
data class LaunchRuleEntity(
    @PrimaryKey val key: String,
    val platform: String,
    val targetComponent: String,     // the emulator activity the launch is relayed to
    val appLabel: String
) {
    val packageName get() = targetComponent.substringBefore('/')
}

@Entity(tableName = "save_slots", indices = [Index("gameKey")])
data class SaveSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameKey: String,
    val slotName: String,
    val createdAt: Long,
    val lastModifiedAt: Long,
    val contentHash: String?,        // hash of the stored save set; null = empty slot
    /**
     * The save definition whose files the slot holds (its entries "0", "1", … are that
     * definition's), null if it holds none (empty, or only files the user added). Another
     * definition's emulator can't load it. Set at each capture.
     */
    val definitionId: String? = null,
    /** The app that last stored the slot (package and label at the time), shown when it isn't the one launching. */
    val appPackage: String? = null,
    val appName: String? = null
)

/**
 * How one emulator app keeps saves on one platform: SaveSlots' own setup, shared by every
 * launcher (Setup → Emulators). [definitionId] names the save definition, "" when SaveSlots
 * doesn't know the app: then each game's files are picked in the picker (NoSavesPrompt) or game menu. [savesLike] is the
 * package whose definition entry applies (the app's own, or for a fork the app it's a build of).
 * [confirmed]: the user has checked it; a setup made from SaveSlots' guess isn't.
 */
@Entity(tableName = "emulator_setups", primaryKeys = ["platform", "packageName"])
data class EmulatorSetupEntity(
    val platform: String,
    val packageName: String,
    val savesLike: String,
    val definitionId: String,
    val layoutId: String,
    val baseDir: String,              // may keep {core}, resolved per launch
    val enabledOptional: String = "", // comma-separated indices of enabled optional entries
    val confirmed: Boolean = false
) {
    val hasDefinition get() = definitionId.isNotEmpty()
    val enabledOptionalSet: Set<Int>
        get() = enabledOptional.split(',').mapNotNull { it.toIntOrNull() }.toSet()
}

/**
 * One libretro core of an app (RetroArch) keeping a platform's saves differently from the app's
 * setup ([EmulatorSetupEntity]), e.g. a core with RetroArch's per-core override of its save
 * folder. [core] is the core's file id ("gambatte"), as launches name it; a launch with that core
 * uses [layoutId] + [baseDir] instead of the setup's. Set in Setup → Emulators.
 */
@Entity(tableName = "core_overrides", primaryKeys = ["platform", "packageName", "core"])
data class CoreOverrideEntity(
    val platform: String,
    val packageName: String,
    val core: String,
    val layoutId: String,
    val baseDir: String               // may keep {core}, resolved per launch
)

/**
 * A launch option a launcher integration writes into its launcher (ES-DE: a "SaveSlots: …"
 * alternative emulator): one emulator app for one platform. [id] ("nds/drastic") comes back in a
 * launch's SS_PROFILE extra; integrations other than ES-DE prefix theirs ("<launcherId>:…").
 * Where its saves are is the platform's emulator setup for the app, not part of the profile.
 */
@Entity(tableName = "launcher_profiles")
data class LauncherProfileEntity(
    @PrimaryKey val id: String,
    val launcherId: String,
    val platform: String,
    val sourceLabel: String,         // what it was derived from, e.g. "DraStic (Standalone)"
    val command: String,             // the launcher's command for the real emulator, unmodified
    val targetComponent: String,     // flattened ComponentName of the real emulator activity
    val matchKind: String,           // how the launcher found the emulator (its own terms, e.g. ES-DE's EXACT/FORK/GENERIC)
    val savesLike: String            // see EmulatorSetupEntity.savesLike
) {
    val packageName get() = targetComponent.substringBefore('/')
}
