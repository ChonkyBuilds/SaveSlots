package com.saveslots.data.model

import android.content.Intent

/**
 * A game launch relayed by ES-DE through a `saveslots_*` alternative emulator. [forwardIntent]
 * is exactly what ES-DE would have sent the real emulator; it is relayed once a slot is chosen.
 */
data class LaunchRequest(
    val romPath: String,
    val profileId: String,
    val forwardIntent: Intent
)
