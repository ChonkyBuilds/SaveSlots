package com.saveslots.domain

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

class EmulatorLauncher {

    companion object {
        private const val TAG = "SaveSlots"
        private const val FORWARDED_FLAGS =
            Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    /**
     * Relay the intent ES-DE sent us to the real emulator [targetComponent]. ES-DE built it
     * from its own launch command for that emulator, so action, data, extras and flags are
     * already right; only the component changes and our own extras are removed.
     *
     * ES-DE's ROM URIs (%ROMSAF%) carry no URI grant: each emulator reads them through the
     * persisted ROM-folder access it obtained during its own setup. So we must not add grant
     * flags either — we hold no grant, and asking to pass one on throws SecurityException.
     */
    fun forward(context: Context, original: Intent, targetComponent: String) {
        val target = ComponentName.unflattenFromString(targetComponent)
            ?: throw EmulatorNotFoundException("Invalid emulator component '$targetComponent'")

        val intent = Intent(original).apply {
            component = target
            flags = (original.flags and FORWARDED_FLAGS) or Intent.FLAG_ACTIVITY_NEW_TASK
            removeExtra(EsDeConfigWriter.EXTRA_PROFILE)
            removeExtra(EsDeConfigWriter.EXTRA_ROM_PATH)
        }

        Log.e(TAG, "Forwarding to $intent")  // error level: see MainActivity.parseIntent
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw EmulatorNotFoundException("${target.flattenToShortString()} is not installed")
        }
    }
}

class EmulatorNotFoundException(message: String) : Exception(message)
