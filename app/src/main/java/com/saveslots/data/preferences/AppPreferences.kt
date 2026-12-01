package com.saveslots.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.saveslots.data.model.SlotSort
import com.saveslots.ui.input.ButtonMapping
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

class AppPreferences(private val context: Context) {

    companion object {
        private val KEY_ESDE_DIR = stringPreferencesKey("esde_dir")
        private val KEY_ROM_DIR = stringPreferencesKey("rom_dir")
        private val KEY_LAUNCH_DELAY_MS = intPreferencesKey("launch_delay_ms")
        private val KEY_BUTTON_MAPPING = stringPreferencesKey("button_mapping")
        private val KEY_SLOT_SORT = stringPreferencesKey("slot_sort")
        private val KEY_SLOTS_DIR = stringPreferencesKey("slots_dir")

        const val DEFAULT_ESDE_DIR = "/storage/emulated/0/ES-DE"
        const val DEFAULT_ROM_DIR = "/storage/emulated/0/ROMs"
        const val DEFAULT_LAUNCH_DELAY_MS = 600
        /** Visible (survives uninstalling), next to the user's emulator definitions folder. */
        const val DEFAULT_SLOTS_DIR = "/storage/emulated/0/SaveSlots/saves"
    }

    val esdeDir: Flow<String> = context.dataStore.data.map { it[KEY_ESDE_DIR] ?: DEFAULT_ESDE_DIR }
    val romDir: Flow<String> = context.dataStore.data.map { it[KEY_ROM_DIR] ?: DEFAULT_ROM_DIR }
    val launchDelayMs: Flow<Int> = context.dataStore.data.map {
        it[KEY_LAUNCH_DELAY_MS] ?: DEFAULT_LAUNCH_DELAY_MS
    }

    val buttonMapping: Flow<ButtonMapping> = context.dataStore.data.map { ButtonMapping.parse(it[KEY_BUTTON_MAPPING]) }

    val slotsDir: Flow<String> = context.dataStore.data.map { it[KEY_SLOTS_DIR] ?: DEFAULT_SLOTS_DIR }
    val slotSort: Flow<SlotSort> = context.dataStore.data.map { SlotSort.parse(it[KEY_SLOT_SORT]) }

    suspend fun setEsdeDir(path: String) = context.dataStore.edit { it[KEY_ESDE_DIR] = path }
    suspend fun setRomDir(path: String) = context.dataStore.edit { it[KEY_ROM_DIR] = path }
    suspend fun setLaunchDelayMs(ms: Int) = context.dataStore.edit { it[KEY_LAUNCH_DELAY_MS] = ms }
    suspend fun setSlotsDir(path: String) = context.dataStore.edit { it[KEY_SLOTS_DIR] = path }
    suspend fun setSlotSort(sort: SlotSort) = context.dataStore.edit { it[KEY_SLOT_SORT] = sort.serialize() }
    suspend fun setButtonMapping(m: ButtonMapping?) = context.dataStore.edit {
        if (m == null) it.remove(KEY_BUTTON_MAPPING) else it[KEY_BUTTON_MAPPING] = m.serialize()
    }
}
