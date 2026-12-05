package com.saveslots.domain

import android.util.Log
import com.saveslots.data.model.EmulatorDefinition
import org.json.JSONObject
import java.io.File

/**
 * Which libretro cores RetroArch has actually run a platform's games with, from its "History"
 * playlist (`content_history.lpl`, next to `retroarch.cfg` in its Android/data folder, which
 * SaveSlots can read). RetroArch's installed cores themselves are in its private storage, out of
 * reach for other apps.
 */
object RetroArchHistory {

    private const val TAG = "SaveSlots"

    /**
     * Core file ids ("gambatte") RetroArch ([packageName]) ran any of [roms] with, or a ROM in one
     * of their folders; most used first. Empty if the history can't be read.
     */
    fun coresFor(packageName: String, roms: List<File>): List<String> {
        if (roms.isEmpty()) return emptyList()
        val file = File("/storage/emulated/0/Android/data/$packageName/files/content_history.lpl")
        if (!file.isFile) return emptyList()
        val items = runCatching { JSONObject(file.readText()).getJSONArray("items") }
            .onFailure { Log.e(TAG, "Can't read $file: $it") }.getOrNull() ?: return emptyList()
        val paths = roms.map { it.path }.toSet()
        val folders = roms.mapNotNull { it.parent }.toSet()
        val used = (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            // An archive member is "<archive>#<file inside>": the archive is what ES-DE lists.
            val rom = File(item.optString("path").substringBefore('#'))
            if (rom.path !in paths && rom.parent?.let { it in folders } != true) return@mapNotNull null
            EmulatorDefinition.coreId(item.optString("core_path"))
        }
        return used.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
}
