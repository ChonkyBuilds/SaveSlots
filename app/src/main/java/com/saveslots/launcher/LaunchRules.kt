package com.saveslots.launcher

import com.saveslots.data.db.LaunchRuleDao
import com.saveslots.data.db.LaunchRuleEntity
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * For launches that name no profile (a launcher without an integration): which emulator app and
 * platform play a ROM. Set by the launch wizard, per ROM folder or per single ROM; the ROM's own
 * rule wins. Where that app keeps the platform's saves is its emulator setup.
 */
class LaunchRules(private val rules: LaunchRuleDao) {

    fun all(): Flow<List<LaunchRuleEntity>> = rules.all()

    /** The rule for [romPath], or null if there is none (→ wizard). */
    suspend fun ruleFor(romPath: String): LaunchRuleEntity? {
        val rom = File(romPath)
        return listOfNotNull(rom.path, rom.parent).firstNotNullOfOrNull { rules.get(it) }
    }

    suspend fun set(rule: LaunchRuleEntity) = rules.upsert(rule)

    suspend fun remove(key: String) = rules.delete(key)

    companion object {
        /** Rule key for every game in [rom]'s folder, or for [rom] alone. */
        fun keyFor(rom: File, wholeFolder: Boolean): String = if (wholeFolder) rom.parent ?: rom.path else rom.path
    }
}
