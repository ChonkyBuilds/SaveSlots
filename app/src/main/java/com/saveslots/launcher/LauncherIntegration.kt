package com.saveslots.launcher

import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.model.GameInfo
import java.io.File

/*
 * Launcher support, plugin-style (docs/LAUNCHERS.md, "Adding a launcher").
 *
 * SaveSlots works with any launcher through [LaunchContract] alone. An integration adds what a
 * particular launcher can offer on top: the game's name and cover art from the launcher's own
 * metadata, and optionally writing SaveSlots' emulator entries into the launcher's config.
 * Integrations are registered in [Launchers.ALL] (like Qt's Q_IMPORT_PLUGIN for static plugins).
 *
 * ES-DE ([com.saveslots.launcher.esde.EsDeIntegration]) is the built-in one; setup's emulator
 * discovery also comes from ES-DE's catalog.
 */

/** One launcher's integration. Everything but [id] and [name] is optional. */
interface LauncherIntegration {
    val id: String
    val name: String

    /**
     * Name and cover art for the game in [rom] on [system] (a SaveSlots profile's system), or
     * null if this launcher has nothing for it. Called off the main thread.
     */
    suspend fun metadata(rom: File, system: String): GameInfo? = null

    /** Writes SaveSlots' profiles into the launcher's config, if the launcher supports that. */
    val config: LauncherConfig? get() = null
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

    /**
     * The first integration's metadata for the game, or a plain fallback (the ROM's file name, no
     * cover) when no launcher knows it, e.g. a launch set up by hand from another launcher.
     */
    suspend fun metadata(rom: File, system: String): GameInfo =
        all.firstNotNullOfOrNull { runCatching { it.metadata(rom, system) }.getOrNull() }
            ?: GameInfo(name = rom.nameWithoutExtension, coverArtPath = null, systemName = system)
}
