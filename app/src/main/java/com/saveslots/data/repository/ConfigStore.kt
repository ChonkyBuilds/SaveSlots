package com.saveslots.data.repository

import androidx.room.withTransaction
import com.saveslots.data.db.AppDatabase
import com.saveslots.data.db.GameTrackingEntity
import com.saveslots.data.db.LaunchRuleEntity
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.preferences.AppPreferences
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * SaveSlots' setup, kept in its own folder (`{root}/config/saveslots.json`) so it survives
 * uninstalling: profiles (emulator + save location), launch rules, per-game tracking and the
 * portable settings ([AppPreferences.portable]). The database and DataStore are the working copy;
 * this file is written from them after every change once setup is done (SaveSlotsApp), and read
 * back by the setup wizard. Device-specific by design (paths, installed apps): the root folder
 * isn't meant to be synced, unlike the slot folder.
 */
class ConfigStore(private val db: AppDatabase, private val prefs: AppPreferences) {

    /** What a config file holds, for the wizard to describe it. */
    data class Summary(val savedAt: Long, val profiles: Int, val launchRules: Int, val slotsDir: String?)

    fun file(root: File) = File(root, "config/$FILE_NAME")

    fun summary(root: File): Summary? {
        val j = read(root) ?: return null
        return Summary(
            savedAt = j.optLong("savedAt"),
            profiles = j.optJSONArray("profiles")?.length() ?: 0,
            launchRules = j.optJSONArray("launchRules")?.length() ?: 0,
            slotsDir = j.optJSONObject("settings")?.optString(SLOTS_DIR_KEY)?.takeIf { it.isNotEmpty() }
        )
    }

    /** Writes the current setup to [root]'s config file (atomically: a crash leaves the old one). */
    suspend fun save(root: File) {
        val j = JSONObject()
            .put("version", VERSION)
            .put("savedAt", System.currentTimeMillis())
            .put("settings", prefs.portable.first())
            .put("profiles", JSONArray(db.profileDao().allNow().map(::profileJson)))
            .put("launchRules", JSONArray(db.launchRuleDao().allNow().map {
                JSONObject().put("key", it.key).put("profileId", it.profileId)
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
     * Returns false (changing nothing) if there is none.
     */
    suspend fun restore(root: File): Boolean {
        val j = read(root) ?: return false
        val profiles = j.optJSONArray("profiles").objects().map(::profileOf)
        val rules = j.optJSONArray("launchRules").objects()
            .map { LaunchRuleEntity(it.getString("key"), it.getString("profileId")) }
        val tracking = j.optJSONArray("gameTracking").objects()
            .map { GameTrackingEntity(it.getString("gameKey"), it.getJSONObject("tracking").toString()) }
        db.withTransaction {
            db.profileDao().deleteAll()
            profiles.forEach { db.profileDao().upsert(it) }
            db.launchRuleDao().deleteAll()
            rules.forEach { db.launchRuleDao().upsert(it) }
            db.saveSlotDao().deleteAllTracking()
            tracking.forEach { db.saveSlotDao().upsertTracking(it) }
        }
        prefs.importPortable(j.optJSONObject("settings") ?: JSONObject())
        return true
    }

    private fun read(root: File): JSONObject? =
        runCatching { JSONObject(file(root).readText()) }.getOrNull()

    private fun profileJson(p: ProfileEntity) = JSONObject()
        .put("id", p.id).put("system", p.system).put("esdeLabel", p.esdeLabel)
        .put("sourceLabel", p.sourceLabel).put("command", p.command)
        .put("targetComponent", p.targetComponent).put("matchKind", p.matchKind)
        .put("definitionId", p.definitionId).put("layoutId", p.layoutId).put("baseDir", p.baseDir)
        .put("enabledOptional", p.enabledOptional).put("launcherId", p.launcherId)

    private fun profileOf(j: JSONObject) = ProfileEntity(
        id = j.getString("id"), system = j.getString("system"), esdeLabel = j.getString("esdeLabel"),
        sourceLabel = j.getString("sourceLabel"), command = j.getString("command"),
        targetComponent = j.getString("targetComponent"), matchKind = j.getString("matchKind"),
        definitionId = j.getString("definitionId"), layoutId = j.getString("layoutId"),
        baseDir = j.getString("baseDir"), enabledOptional = j.optString("enabledOptional"),
        // Written before profiles had an owner: all but the launch wizard's were ES-DE's.
        launcherId = if (j.has("launcherId")) j.getString("launcherId")
            else if (j.getString("matchKind") == "MANUAL") "" else "esde"
    )

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private companion object {
        const val FILE_NAME = "saveslots.json"
        const val VERSION = 1
        /** AppPreferences' key name for the slot folder, as stored in "settings". */
        const val SLOTS_DIR_KEY = "slots_dir"
    }
}
