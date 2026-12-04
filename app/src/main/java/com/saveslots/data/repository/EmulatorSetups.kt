package com.saveslots.data.repository

import android.util.Log
import com.saveslots.data.db.EmulatorSetupDao
import com.saveslots.data.db.EmulatorSetupEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.domain.EmulatorDefinitionLoader
import com.saveslots.domain.SaveLocationGuesser
import com.saveslots.domain.SaveResolveException
import com.saveslots.domain.SaveStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Emulator setups: how each emulator app keeps each platform's saves (Setup → Emulators), shared
 * by every launcher. A launch of an app on a platform without one gets a setup made from
 * SaveSlots' guess ([ensure]), not yet confirmed by the user.
 */
class EmulatorSetups(
    private val dao: EmulatorSetupDao,
    private val definitions: EmulatorDefinitionLoader,
    private val guesser: SaveLocationGuesser
) {
    fun all(): Flow<List<EmulatorSetupEntity>> = dao.all()
    suspend fun allNow() = dao.allNow()
    suspend fun get(platform: String, packageName: String) = dao.get(platform, packageName)
    suspend fun upsert(setup: EmulatorSetupEntity) = dao.upsert(setup)
    suspend fun delete(platform: String, packageName: String) = dao.delete(platform, packageName)

    /** The setup's save definition; null when SaveSlots doesn't know the app (or it was removed). */
    fun definitionOf(setup: EmulatorSetupEntity): EmulatorDefinition? =
        setup.definitionId.takeIf { it.isNotEmpty() }?.let(definitions::get)

    /**
     * The setup for [packageName] on [platform], made from SaveSlots' guess if there's none yet.
     * [savesLike]: whose save knowledge applies (a fork's original app); [roms]: some of the
     * platform's ROMs, to see where saves already are.
     */
    suspend fun ensure(
        platform: String, packageName: String, savesLike: String = packageName, roms: List<File> = emptyList()
    ): EmulatorSetupEntity {
        dao.get(platform, packageName)?.let { return it }
        return guessed(platform, packageName, savesLike, roms).also { dao.upsert(it) }
    }

    /** A new, unconfirmed setup from SaveSlots' guess (not stored). */
    suspend fun guessed(
        platform: String, packageName: String, savesLike: String, roms: List<File>,
        definition: EmulatorDefinition? = definitions.forPackage(packageName, platform)
            ?: definitions.forPackage(savesLike, platform)
    ): EmulatorSetupEntity {
        val none = EmulatorSetupEntity(platform, packageName, savesLike, definitionId = "", layoutId = "", baseDir = "")
        val def = definition ?: return none
        val g = withContext(Dispatchers.IO) { guesser.guess(def, packageName, savesLike, platform, roms) }
        Log.e(TAG, "Save location for $packageName on $platform: ${g.location} (${g.reason})")
        return none.copy(definitionId = def.id, layoutId = g.location.layoutId, baseDir = g.location.baseDir)
    }

    /**
     * What a launch of [setup]'s app uses, with `{core}` resolved for [core] (the libretro core
     * the launch loads, if any). Null for a setup without a definition: game-specific saves only.
     * Throws [SaveResolveException] if its definition or layout no longer exists.
     */
    fun strategy(setup: EmulatorSetupEntity, core: String?): SaveStrategy? {
        if (!setup.hasDefinition) return null
        val def = definitions.get(setup.definitionId)
            ?: throw SaveResolveException("The save definition '${setup.definitionId}' no longer exists. " +
                "Check ${setup.packageName} for ${setup.platform} in Setup → Emulators.")
        val layout = def.layout(setup.layoutId)
            ?: throw SaveResolveException("Save layout '${setup.layoutId}' no longer exists in ${def.name}. " +
                "Check ${setup.packageName} for ${setup.platform} in Setup → Emulators.")
        return SaveStrategy(def, layout, guesser.resolveCore(def, setup.baseDir, core), setup.enabledOptionalSet)
    }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
