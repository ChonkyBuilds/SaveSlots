package com.saveslots.launcher

import com.saveslots.data.db.LaunchRuleDao
import com.saveslots.data.db.LaunchRuleEntity
import com.saveslots.data.db.ProfileDao
import com.saveslots.domain.MatchKind
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * For launches that name no profile (a launcher without an integration): which profile plays a
 * ROM. Set by the launch wizard, per ROM folder or per single ROM; the ROM's own rule wins.
 */
class LaunchRules(private val rules: LaunchRuleDao, private val profiles: ProfileDao) {

    fun all(): Flow<List<LaunchRuleEntity>> = rules.all()

    /** The profile for [romPath], or null if there is no rule (→ wizard). */
    suspend fun profileFor(romPath: String): String? {
        val rom = File(romPath)
        for (key in listOfNotNull(rom.path, rom.parent)) {
            val rule = rules.get(key) ?: continue
            if (profiles.get(rule.profileId) != null) return rule.profileId
            rules.delete(key)   // its profile is gone
        }
        return null
    }

    /** Sets [key]'s profile (the wizard re-run replaces the old one, dropped if now unused). */
    suspend fun set(key: String, profileId: String) {
        val old = rules.get(key)?.profileId
        rules.upsert(LaunchRuleEntity(key, profileId))
        if (old != null && old != profileId) dropIfUnused(old)
    }

    /** Removes the rule, and its profile if the wizard made it and nothing else uses it. */
    suspend fun remove(key: String) {
        val rule = rules.get(key) ?: return
        rules.delete(key)
        dropIfUnused(rule.profileId)
    }

    private suspend fun dropIfUnused(profileId: String) {
        val p = profiles.get(profileId) ?: return
        if (p.matchKind == MatchKind.MANUAL.name && rules.countFor(p.id) == 0) profiles.delete(p.id)
    }

    companion object {
        /** Rule key for every game in [rom]'s folder, or for [rom] alone. */
        fun keyFor(rom: File, wholeFolder: Boolean): String = if (wholeFolder) rom.parent ?: rom.path else rom.path
    }
}
