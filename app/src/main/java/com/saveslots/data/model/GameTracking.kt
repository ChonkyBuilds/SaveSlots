package com.saveslots.data.model

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * What this device tracks for one game on top of its emulator's save definition.
 * - [overrides]: definition entries switched on/off for this game ("definitionId:index" → on),
 *   instead of the profile's default (required entries on, optional ones as set in setup).
 * - [custom]: files and folders the user added, by absolute path.
 * - [hiddenInfo]: save-info fields not shown in this game's slot list (InfoField names).
 */
data class GameTracking(
    val overrides: Map<String, Boolean> = emptyMap(),
    val custom: List<CustomEntry> = emptyList(),
    val hiddenInfo: Set<String> = emptySet()
) {
    fun serialize(): String = JSONObject()
        .put("overrides", JSONObject().apply { overrides.forEach { (k, v) -> put(k, v) } })
        .put("custom", JSONArray().apply {
            custom.forEach { put(JSONObject().put("path", it.path).put("dir", it.isDir)) }
        })
        .put("hiddenInfo", JSONArray().apply { hiddenInfo.sorted().forEach { put(it) } })
        .toString()

    companion object {
        fun overrideKey(definitionId: String, index: Int) = "$definitionId:$index"

        fun parse(json: String?): GameTracking {
            val j = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return GameTracking()
            val o = j.optJSONObject("overrides")
            val c = j.optJSONArray("custom")
            val h = j.optJSONArray("hiddenInfo")
            return GameTracking(
                hiddenInfo = (0 until (h?.length() ?: 0)).mapNotNull { h!!.optString(it).ifEmpty { null } }.toSet(),
                overrides = o?.keys()?.asSequence()?.associateWith { o.optBoolean(it) }.orEmpty(),
                custom = (0 until (c?.length() ?: 0)).mapNotNull { i ->
                    c!!.optJSONObject(i)?.let { CustomEntry(it.optString("path"), it.optBoolean("dir")) }
                }.filter { it.path.isNotBlank() }
            )
        }
    }
}

/** A file or folder the user added to a game's tracking. */
data class CustomEntry(val path: String, val isDir: Boolean) {
    /**
     * Folder name inside a slot's save folder. Derived from the path, so two devices tracking the
     * same path store it under the same name; the "c" prefix keeps it apart from definition
     * entries, which are numbered.
     */
    val key: String
        get() = "c" + MessageDigest.getInstance("SHA-1").digest(path.toByteArray())
            .take(6).joinToString("") { "%02x".format(it) }
}
