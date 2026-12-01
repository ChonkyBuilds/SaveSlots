package com.saveslots.launcher

import android.content.Intent
import android.net.Uri
import com.saveslots.data.model.LaunchRequest
import com.saveslots.util.documentUriToPath

/**
 * How any launcher starts a game through SaveSlots (docs/LAUNCHERS.md). Launcher-neutral: ES-DE
 * uses it through the commands SaveSlots writes, and any other launcher can be set up by hand.
 *
 * Send `com.saveslots/.MainActivity` the intent you would send the emulator, with:
 * - the ROM: [EXTRA_ROM_PATH] (a file path), or else the intent's data as a file:// URI or a
 *   storage content:// URI (what system file pickers and most launchers produce).
 * - optionally [EXTRA_PROFILE]: the SaveSlots profile id (e.g. "nds/drastic"), which names the
 *   system, the real emulator and where it keeps saves. Without it, SaveSlots uses the launch
 *   rule for the ROM or its folder ([LaunchRules]), or runs the launch wizard to make one.
 * - optionally [EXTRA_LAUNCHER]: the launcher integration's id ([LauncherIntegration.id]), so
 *   SaveSlots asks that integration for the game's name and cover art.
 * After the slot is chosen, SaveSlots relays the intent unchanged (minus these extras) to the
 * profile's emulator.
 */
object LaunchContract {
    const val EXTRA_PROFILE = "SS_PROFILE"
    const val EXTRA_ROM_PATH = "ROM_PATH"
    /** Optional: the id of the launcher integration whose launch options these are. */
    const val EXTRA_LAUNCHER = "SS_LAUNCHER"

    /** The game launch in [intent], or null if it isn't one (e.g. opened from the app icon). */
    fun parse(intent: Intent): LaunchRequest? {
        val profileId = intent.getStringExtra(EXTRA_PROFILE)?.takeIf { it.isNotBlank() }
        val romPath = intent.getStringExtra(EXTRA_ROM_PATH)?.takeIf { it.isNotBlank() }
            ?: intent.data?.let(::romPathOf)
            ?: return null
        val launcherId = intent.getStringExtra(EXTRA_LAUNCHER)?.takeIf { it.isNotBlank() }
        return LaunchRequest(romPath, profileId, Intent(intent), launcherId)
    }

    /** A ROM's file path from a file:// or device-storage content:// URI. */
    private fun romPathOf(uri: Uri): String? = when (uri.scheme) {
        "file" -> uri.path
        "content" -> documentUriToPath(uri)
        else -> null
    }
}
