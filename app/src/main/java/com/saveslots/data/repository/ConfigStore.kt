package com.saveslots.data.repository

import androidx.room.withTransaction
import com.saveslots.data.db.AppDatabase
import com.saveslots.data.db.GameTrackingEntity
import com.saveslots.data.db.LaunchRuleEntity
import com.saveslots.data.db.EmulatorSetupEntity
import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.data.preferences.AppPreferences
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * SaveSlots' setup, kept in its own folder (`{root}/config/saveslots.json`) so it survives
 * uninstalling: emulator setups (where each app keeps each platform's saves), launcher profiles,
 * launch rules, per-game tracking and the portable settings ([AppPreferences.portable]). The
 * database and DataStore are the working copy; this file is written from them after every change
 * once setup is done (SaveSlotsApp), and read back by the setup wizard. Device-specific by design
 * (paths, installed apps): the root folder isn't meant to be synced, unlike the slot folder.
 */
class ConfigStore(private val db: AppDatabase, private val prefs: AppPreferences) {

    /** What a config file holds, for the wizard to describe it. */
    data class Summary(val savedAt: Long, val emulatorSetups: Int, val launchRules: Int)

    fun file(root: File) = File(root, "config/$FILE_NAME")

    fun summary(root: File): Summary? {
        val j = read(root) ?: return null
        val current = j.optInt("version") >= VERSION
        return Summary(
            savedAt = j.optLong("savedAt"),
            emulatorSetups = if (current) j.optJSONArray("emulatorSetups")?.length() ?: 0 else 0,
            launchRules = if (current) j.optJSONArray("launchRules")?.length() ?: 0 else 0
        )
    }

    /** Writes the current setup to [root]'s config file (atomically: a crash leaves the old one). */
    suspend fun save(root: File) {
        val j = JSONObject()
            .put("version", VERSION)
            .put("savedAt", System.currentTimeMillis())
            .put("settings", prefs.portable.first())
            .put("emulatorSetups", JSONArray(db.emulatorSetupDao().allNow().map(::setupJson)))
            .put("launcherProfiles", JSONArray(db.launcherProfileDao().allNow().map(::profileJson)))
            .put("launchRules", JSONArray(db.launchRuleDao().allNow().map {
                JSONObject().put("key", it.key).put("platform", it.platform)
                    .put("targetComponent", it.targetComponent).put("appLabel", it.appLabel)
            }))
            .put("gameTracking", JSONArray(db.saveSlotDao().allTrackingNow().map {
                JSONObject().put("gameKey", it.gameKey).put("tracking", JSONObject(it.json))
            }))
        val f = file(root)
        val dir = f.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create $dir")
        val tmp = File(dir, "$FILE_NAME.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(j.toString(2).toByteArray())
            out.fd.sync()
        }
        if (!tmp.renameTo(f)) throw IOException("Can't write $f")
    }

    /**
     * Replaces the database's setup and the portable settings with [root]'s config file.
     * Returns false (changing nothing) if there is none. A file from before the current
     * [VERSION] only brings its per-game tracking and settings: its emulator setup worked
     * differently and is set up again, so the database's setup is left as it is (e.g. what a
     * setup wizard interrupted after this step had already set up).
     */
    suspend fun restore(root: File): Boolean {
        val j = read(root) ?: return false
        val current = j.optInt("version") >= VERSION
        val setups = if (current) j.optJSONArray("emulatorSetups").objects().map(::setupOf) else emptyList()
        val profiles = if (current) j.optJSONArray("launcherProfiles").objects().map(::profileOf) else emptyList()
        val rules = if (current) j.optJSONArray("launchRules").objects().map {
            LaunchRuleEntity(it.getString("key"), it.getString("platform"), it.getString("targetComponent"),
                it.optString("appLabel"))
        } else emptyList()
        val tracking = j.optJSONArray("gameTracking").objects()
            .map { GameTrackingEntity(it.getString("gameKey"), it.getJSONObject("tracking").toString()) }
        db.withTransaction {
            if (current) {
                db.emulatorSetupDao().deleteAll()
                setups.forEach { db.emulatorSetupDao().upsert(it) }
                db.launcherProfileDao().deleteAll()
                profiles.forEach { db.launcherProfileDao().upsert(it) }
                db.launchRuleDao().deleteAll()
                rules.forEach { db.launchRuleDao().upsert(it) }
            }
            db.saveSlotDao().deleteAllTracking()
            tracking.forEach { db.saveSlotDao().upsertTracking(it) }
        }
        prefs.importPortable(j.optJSONObject("settings") ?: JSONObject())
        return true
    }

    private fun read(root: File): JSONObject? =
        runCatching { JSONObject(file(root).readText()) }.getOrNull()

    private fun setupJson(s: EmulatorSetupEntity) = JSONObject()
        .put("platform", s.platform).put("packageName", s.packageName).put("savesLike", s.savesLike)
        .put("definitionId", s.definitionId).put("layoutId", s.layoutId).put("baseDir", s.baseDir)
        .put("enabledOptional", s.enabledOptional).put("confirmed", s.confirmed)

    private fun setupOf(j: JSONObject) = EmulatorSetupEntity(
        platform = j.getString("platform"), packageName = j.getString("packageName"),
        savesLike = j.optString("savesLike").ifEmpty { j.getString("packageName") },
        definitionId = j.optString("definitionId"), layoutId = j.optString("layoutId"),
        baseDir = j.optString("baseDir"), enabledOptional = j.optString("enabledOptional"),
        confirmed = j.optBoolean("confirmed")
    )

    private fun profileJson(p: LauncherProfileEntity) = JSONObject()
        .put("id", p.id).put("launcherId", p.launcherId).put("platform", p.platform).put("label", p.label)
        .put("sourceLabel", p.sourceLabel).put("command", p.command).put("targetComponent", p.targetComponent)
        .put("matchKind", p.matchKind).put("savesLike", p.savesLike)

    private fun profileOf(j: JSONObject) = LauncherProfileEntity(
        id = j.getString("id"), launcherId = j.getString("launcherId"), platform = j.getString("platform"),
        label = j.getString("label"), sourceLabel = j.optString("sourceLabel"), command = j.getString("command"),
        targetComponent = j.getString("targetComponent"), matchKind = j.optString("matchKind"),
        savesLike = j.optString("savesLike").ifEmpty { j.getString("targetComponent").substringBefore('/') }
    )

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private companion object {
        const val FILE_NAME = "saveslots.json"
        /** 2: emulator setups + launcher profiles (1 had profiles combining both). */
        const val VERSION = 2
    }
}
