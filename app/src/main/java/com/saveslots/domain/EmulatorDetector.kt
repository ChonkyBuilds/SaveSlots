package com.saveslots.domain

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.launcher.esde.EsDeCatalog
import com.saveslots.launcher.esde.EsDeSystem

/** How a profile's emulator was found: from ES-DE's rules (EXACT, FORK), by file type (GENERIC), or picked in the launch wizard (MANUAL; never written into ES-DE). */
enum class MatchKind { EXACT, FORK, GENERIC, MANUAL }

/** An installed app that can launch games of [system], with the ES-DE command to do it. */
data class EmulatorCandidate(
    val system: String,
    val slug: String,                     // unique within the system; ES-DE label is "saveslots_$slug"
    val sourceLabel: String,              // ES-DE command label, or app label for generic
    val command: String,                  // ES-DE launch command template for the real emulator
    val component: ComponentName,
    val appLabel: String,
    val match: MatchKind,
    val definition: EmulatorDefinition?,  // null = SaveSlots doesn't know where this emulator saves
    /** The package whose save knowledge applies: the app's own, or for a fork the app it's a build of. */
    val savesLike: String
) {
    val profileId get() = "$system/$slug"
    val esdeLabel get() = "saveslots_$slug"
}

data class InstalledApp(val packageName: String, val label: String)

/**
 * Works out how to launch installed apps, in order of confidence:
 *  1. EXACT   — the app is named in ES-DE's find rules: use ES-DE's command.
 *  2. FORK    — the app contains an activity class ES-DE's rules name (e.g. a renamed Azahar
 *               build still has org.citra.citra_emu.activities.EmulationActivity).
 *  3. GENERIC — the app declares it can VIEW a content:// file ("Open with"): send the ROM URI.
 */
class EmulatorDetector(
    private val context: Context,
    private val definitions: EmulatorDefinitionLoader
) {
    private val pm = context.packageManager

    companion object {
        const val GENERIC_COMMAND = "%EMULATOR_GENERIC% %ACTION%=android.intent.action.VIEW %DATA%=%ROMSAF%"
    }

    fun installedApps(): List<InstalledApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** All EXACT and FORK candidates for [system]. */
    fun detect(catalog: EsDeCatalog, system: EsDeSystem, apps: List<InstalledApp>): List<EmulatorCandidate> {
        // Apps ES-DE knows by package are never forks: Azahar and Citra share activity classes,
        // so without this each would also be offered "as" the other.
        val knownPackages = catalog.findRules.values.flatten().map { it.packageName }.toSet()
        val activitiesByPackage = apps.filter { it.packageName !in knownPackages }
            .associate { it.packageName to activityClasses(it.packageName) }
        val forkMatched = mutableSetOf<String>()
        val raw = mutableListOf<EmulatorCandidate>()
        for (cmd in system.commands) {
            val emu = cmd.emulatorName ?: continue
            val rules = catalog.findRules[emu] ?: continue
            val label = cmd.label ?: emu

            // EXACT: first installed entry wins, like ES-DE itself. Where it saves is SaveSlots'
            // own knowledge, by the app's package.
            val exact = rules.firstOrNull { activityExists(it) }
            if (exact != null) {
                raw += EmulatorCandidate(system.name, "", label, cmd.command, exact, appLabel(exact.packageName),
                    MatchKind.EXACT, definitions.forPackage(exact.packageName, system.name), exact.packageName)
            }
            // FORK: unknown apps containing one of the rule's activity classes. Commands are in
            // ES-DE's preference order, so each fork is offered once, under the first match. A
            // fork SaveSlots doesn't know saves like the app it's a build of.
            for ((pkg, classes) in activitiesByPackage) {
                if (pkg in forkMatched) continue
                val rule = rules.firstOrNull { it.className in classes } ?: continue
                forkMatched += pkg
                val def = definitions.forPackage(pkg, system.name) ?: definitions.forPackage(rule.packageName, system.name)
                raw += EmulatorCandidate(system.name, "", "$label (as ${appLabel(pkg)})", cmd.command,
                    ComponentName(pkg, rule.className), appLabel(pkg), MatchKind.FORK, def,
                    if (definitions.forPackage(pkg, system.name) != null) pkg else rule.packageName)
            }
        }
        return assignSlugs(raw)
    }

    /** Best way to launch an arbitrary app on [system], or null if it can't open ROMs. */
    fun resolveApp(catalog: EsDeCatalog, system: EsDeSystem, pkg: String, takenSlugs: Set<String>): EmulatorCandidate? {
        val app = listOf(InstalledApp(pkg, appLabel(pkg)))
        detect(catalog, system, app).firstOrNull { it.component.packageName == pkg }?.let {
            return assignSlugs(listOf(it.copy(slug = "")), takenSlugs).single()
        }
        val probe = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse("content://probe/rom.bin"), "application/octet-stream")
            .setPackage(pkg)
        val activity = pm.queryIntentActivities(probe, 0).firstOrNull()?.activityInfo ?: return null
        val generic = EmulatorCandidate(system.name, "", appLabel(pkg), GENERIC_COMMAND,
            ComponentName(activity.packageName, activity.name), appLabel(pkg), MatchKind.GENERIC,
            definitions.forPackage(pkg, system.name), pkg)
        return assignSlugs(listOf(generic), takenSlugs).single()
    }

    private fun activityExists(c: ComponentName) =
        runCatching { pm.getActivityInfo(c, 0) }.isSuccess

    private fun activityClasses(pkg: String): Set<String> = runCatching {
        pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities?.map { it.name }?.toSet()
    }.getOrNull().orEmpty()

    private fun appLabel(pkg: String): String = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** "DraStic (Standalone)" -> "drastic"; on a clash within the system keep the full label. */
    private fun assignSlugs(list: List<EmulatorCandidate>, taken: Set<String> = emptySet()): List<EmulatorCandidate> {
        fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        val short = list.map { slug(it.sourceLabel.replace("(Standalone)", "", ignoreCase = true)) }
        val used = taken.toMutableSet()
        return list.mapIndexed { i, c ->
            if (c.slug.isNotEmpty()) return@mapIndexed c.also { used += it.slug }
            var s = if (short.count { it == short[i] } > 1) slug(c.sourceLabel) else short[i]
            var n = 2
            while (s in used) s = "${short[i]}_${n++}"
            used += s
            c.copy(slug = s)
        }
    }
}
