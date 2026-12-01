package com.saveslots.launcher

import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.GameInfo
import java.io.File

/*
 * Launcher support, plugin-style (docs/LAUNCHERS.md, "Adding a launcher").
 *
 * SaveSlots works with any launcher through [LaunchContract] alone. An integration adds what a
 * particular launcher can offer on top: the game's name and cover art from the launcher's own
 * metadata, writing SaveSlots' emulator entries into the launcher's config, and its own page in
 * setup ([LauncherSetup]). Integrations are registered in `SaveSlotsApp.launchers` (like Qt's
 * Q_IMPORT_PLUGIN for static plugins).
 *
 * ES-DE ([com.saveslots.launcher.esde.EsDeIntegration]) is the built-in one; all of its setup
 * (emulator discovery from ES-DE's catalog, profiles, writing its config) lives in launcher/esde.
 */

/** One launcher's integration. Everything but [id] and [name] is optional. */
interface LauncherIntegration {
    /**
     * Stable id. Launches carry it in [LaunchContract.EXTRA_LAUNCHER] (put it in the launch
     * options the integration writes) so [metadata] is asked of the launcher that called.
     */
    val id: String
    val name: String

    /**
     * Name and cover art for the game in [rom] on [system] (a SaveSlots profile's system), or
     * null if this launcher has nothing for it. Called off the main thread.
     */
    suspend fun metadata(rom: File, system: String): GameInfo? = null

    /** Writes SaveSlots' profiles into the launcher's config, if the launcher supports that. */
    val config: LauncherConfig? get() = null

    /** Its row status and settings page in SaveSlots setup ([LauncherSetup]); null = none. */
    val setup: LauncherSetup? get() = null
}

/** A launcher configuration SaveSlots can write its emulator entries into. */
interface LauncherConfig {
    /** Whether the current config already has SaveSlots' entries. */
    suspend fun isWritten(): Boolean

    /** Writes an entry per profile; returns a message for the user (what was done, what next). */
    suspend fun write(profiles: List<ProfileEntity>): String
}

/** The registry, and what SaveSlots asks of launchers as a whole. */
class Launchers(val all: List<LauncherIntegration>) {

    fun byId(id: String?): LauncherIntegration? = id?.let { all.firstOrNull { i -> i.id == it } }

    /**
     * The game's name and cover. From the launcher that called ([launcherId], from the launch)
     * if it has an integration; for a launch that doesn't say (e.g. set up by hand), the first
     * integration that knows the game. Else a plain fallback: the ROM's file name, no cover.
     */
    suspend fun metadata(rom: File, system: String, launcherId: String?): GameInfo {
        val ask = byId(launcherId)?.let { listOf(it) } ?: all
        return ask.firstNotNullOfOrNull { runCatching { it.metadata(rom, system) }.getOrNull() }
            ?: GameInfo(name = rom.nameWithoutExtension, coverArtPath = null, systemName = system)
    }
}
