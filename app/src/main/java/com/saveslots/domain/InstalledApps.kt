package com.saveslots.domain

import android.content.Context
import android.content.Intent

data class InstalledApp(val packageName: String, val label: String)

/** The apps installed on the device (those with a launcher icon), for picking an emulator. */
class InstalledApps(private val context: Context) {
    private val pm = context.packageManager

    /** Every app with a launcher icon except SaveSlots, by label. */
    fun all(): List<InstalledApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** The app's label, or [pkg] itself if it isn't installed. */
    fun label(pkg: String): String = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
