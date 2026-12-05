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
import java.io.File
import com.saveslots.launcher.LaunchContract

class EmulatorLauncher {

    companion object {
        private const val TAG = "SaveSlots"
        /** Kept from the launcher's intent; the grant flags only when it sent them (see [forward]). */
        private const val FORWARDED_FLAGS =
            Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Enables [isRunning]; run once from a PC. */
        const val GRANT_COMMAND = "adb shell \"pm grant com.saveslots android.permission.DUMP; " +
            "pm grant com.saveslots android.permission.PACKAGE_USAGE_STATS\""

        /**
         * The same grant as a script in the SaveSlots folder, for running on the device: many
         * handhelds have a tool that runs scripts as root (root may grant what adb may), or from
         * a PC: `adb shell sh <path>`. Written by [writeGrantScript].
         */
        const val GRANT_SCRIPT = "grant-running-check.sh"

        private fun grantScript(pkg: String) = """
            |#!/system/bin/sh
            |# SaveSlots: turns on the running-emulator check, which warns you when an emulator
            |# still has a game open in the background (it could write that game's save over the
            |# slot you load). Run it once, as root (e.g. your handheld's "run script as root"
            |# tool) or from a PC:  adb shell sh /path/to/$GRANT_SCRIPT
            |# It only grants SaveSlots two permissions, DUMP and PACKAGE_USAGE_STATS, which let it
            |# read Android's list of open apps. Uninstalling SaveSlots removes them.
            |if pm grant $pkg android.permission.DUMP &&
            |   pm grant $pkg android.permission.PACKAGE_USAGE_STATS; then
            |    echo "SaveSlots: running-emulator check turned on."
            |else
            |    echo "SaveSlots: failed. Run this as root or with adb shell."
            |    exit 1
            |fi
            |""".trimMargin()

        /**
         * Writes [GRANT_SCRIPT] into the SaveSlots folder [home] (unless it's there already, as
         * is) and returns it. Blocking. Plain LF line endings: Android's shell runs it.
         */
        fun writeGrantScript(home: File, pkg: String): File {
            val file = File(home, GRANT_SCRIPT)
            val text = grantScript(pkg) + "\n"
            if (!(file.isFile && file.readText() == text)) {
                home.mkdirs()
                file.writeText(text)
            }
            return file
        }
    }

    /**
     * Relay the launch intent we received to the real emulator [targetComponent]. By the launch
     * contract ([LaunchContract]) it is what the launcher would have sent the emulator (ES-DE
     * builds it from its own command for that emulator), so action, data, extras and flags are
     * already right; only the component changes and our own extras are removed.
     *
     * URI grants are passed on exactly as received. ES-DE's ROM URIs (%ROMSAF%) carry none: each
     * emulator reads them through the persisted ROM-folder access it obtained during its own
     * setup, and adding a grant we don't hold throws SecurityException. Daijishou grants read
     * access with its URIs (it holds the folder access, the emulator may not); SaveSlots then
     * holds that grant and passes it on, or the emulator can't open the ROM (verified on device).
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
