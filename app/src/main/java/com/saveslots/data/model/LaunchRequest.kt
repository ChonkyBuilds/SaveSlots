package com.saveslots.data.model

import android.content.Intent

/**
 * A game launch (see [com.saveslots.launcher.LaunchContract]): from ES-DE through a "SaveSlots: …"
 * alternative emulator, or from another launcher set up by hand. [forwardIntent] is what the
 * launcher would have sent the real emulator; it is relayed once a slot is chosen.
 * [profileId] is null when the launcher named none: a launch rule or the wizard supplies it.
 */
data class LaunchRequest(
    val romPath: String,
    val profileId: String?,
    val forwardIntent: Intent,
    /** The launcher integration that sent it (SS_LAUNCHER), if it said. */
    val launcherId: String? = null
)
