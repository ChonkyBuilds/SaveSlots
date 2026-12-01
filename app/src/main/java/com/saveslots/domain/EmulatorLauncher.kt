package com.saveslots.domain

import android.Manifest
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log
import com.saveslots.launcher.LaunchContract

class EmulatorLauncher {

    companion object {
        private const val TAG = "SaveSlots"
        private const val FORWARDED_FLAGS =
            Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

        /** Enables [isRunning]; run once from a PC. */
        const val GRANT_COMMAND = "adb shell \"pm grant com.saveslots android.permission.DUMP; " +
            "pm grant com.saveslots android.permission.PACKAGE_USAGE_STATS\""
    }

    /**
     * Relay the launch intent we received to the real emulator [targetComponent]. By the launch
     * contract ([LaunchContract]) it is what the launcher would have sent the emulator (ES-DE
     * builds it from its own command for that emulator), so action, data, extras and flags are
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
            removeExtra(LaunchContract.EXTRA_PROFILE)
            removeExtra(LaunchContract.EXTRA_ROM_PATH)
            removeExtra(LaunchContract.EXTRA_LAUNCHER)
        }

        Log.e(TAG, "Forwarding to $intent")  // error level: see MainActivity.parseIntent
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw EmulatorNotFoundException("${target.flattenToShortString()} is not installed")
        }
    }

    /**
     * Whether the emulator still has a live activity (a game left open via Home), or null if we
     * can't tell. Android offers apps no way to see other apps' processes, so this reads
     * `dumpsys activity activities`. That needs DUMP and PACKAGE_USAGE_STATS, "development"
     * permissions that only adb can grant ([GRANT_COMMAND]).
     * Blocking: call off the main thread.
     */
    fun isRunning(context: Context, targetComponent: String): Boolean? {
        if (!canDetectRunning(context)) return null
        val pkg = packageOf(targetComponent) ?: return null
        val running = try {
            hasLiveActivity(pkg)
        } catch (e: Exception) {
            Log.e(TAG, "Running-emulator check failed", e)
            null
        }
        Log.e(TAG, "$pkg running: $running")
        return running
    }

    private fun packageOf(component: String) = ComponentName.unflattenFromString(component)?.packageName

    /** Whether [pkg] has a live activity. Throws if dumpsys fails. */
    private fun hasLiveActivity(pkg: String): Boolean {
        val proc = ProcessBuilder("dumpsys", "activity", "activities").redirectErrorStream(true).start()
        try {
            // Live activities are listed as "* Hist  #0: ActivityRecord{1a2b3c u0 pkg/.Activity t42}"
            return proc.inputStream.bufferedReader().useLines { lines ->
                lines.any { it.trimStart().startsWith("* Hist") && " $pkg/" in it }
            }
        } finally {
            proc.destroy()
        }
    }

    fun canDetectRunning(context: Context): Boolean {
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        if (!granted(Manifest.permission.DUMP) || !granted(Manifest.permission.PACKAGE_USAGE_STATS)) return false
        // dumpsys also checks the usage-stats AppOp; it passes unless it was explicitly denied.
        val mode = context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }
}

class EmulatorNotFoundException(message: String) : Exception(message)
