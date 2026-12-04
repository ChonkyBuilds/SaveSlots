package com.saveslots.launcher

import com.saveslots.data.db.LauncherProfileDao
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.LaunchRequest

/**
 * What a launch plays: the emulator app (its activity the launch is relayed to) on a platform.
 * Where it keeps saves follows from those two (EmulatorSetups), never from the launcher.
 */
data class LaunchTarget(
    val platform: String,
    val targetComponent: String,
    val appLabel: String,
    /** The package whose save knowledge applies (a fork's original app); usually the app's own. */
    val savesLike: String,
    /** Made by the launch wizard for a launcher without an integration (the user may change it). */
    val fromRule: Boolean
) {
    val packageName get() = targetComponent.substringBefore('/')
}

/** Finds a launch's target: the launcher profile it names, else the launch rule for its ROM. */
class LaunchTargets(private val profiles: LauncherProfileDao, private val rules: LaunchRules) {

    sealed interface Result {
        data class Found(val target: LaunchTarget) : Result
        /** The launch names a profile SaveSlots doesn't have (config written by another setup). */
        data class UnknownProfile(val id: String) : Result
        /** No profile and no rule: the launch wizard asks. */
        data object Ask : Result
    }

    suspend fun resolve(request: LaunchRequest): Result {
        request.profileId?.let { id ->
            val p = profiles.get(id) ?: return Result.UnknownProfile(id)
            return Result.Found(LaunchTarget(p.platform, p.targetComponent, p.sourceLabel, p.savesLike, fromRule = false))
        }
        val rule = rules.ruleFor(request.romPath) ?: return Result.Ask
        return Result.Found(LaunchTarget(rule.platform, rule.targetComponent, rule.appLabel, rule.packageName, fromRule = true))
    }

    companion object {
        /** The libretro core a launch loads (from its extras, e.g. ES-DE's LIBRETRO), if any. */
        @Suppress("DEPRECATION")
        fun coreOf(request: LaunchRequest): String? {
            val extras = request.forwardIntent.extras ?: return null
            return extras.keySet().firstNotNullOfOrNull { k -> (extras.get(k) as? String)?.let(EmulatorDefinition::coreId) }
        }
    }
}
