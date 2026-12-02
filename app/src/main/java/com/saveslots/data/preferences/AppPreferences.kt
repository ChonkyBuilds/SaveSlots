package com.saveslots.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.saveslots.data.model.SlotSort
import com.saveslots.ui.input.ButtonMapping
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

class AppPreferences(private val context: Context) {

    companion object {
        private val KEY_ESDE_DIR = stringPreferencesKey("esde_dir")
        private val KEY_ROM_DIR = stringPreferencesKey("rom_dir")
        private val KEY_LAUNCH_DELAY_MS = intPreferencesKey("launch_delay_ms")
        private val KEY_BUTTON_MAPPING = stringPreferencesKey("button_mapping")
        private val KEY_SLOT_SORT = stringPreferencesKey("slot_sort")
        private val KEY_SLOTS_DIR = stringPreferencesKey("slots_dir")
        private val KEY_ROOT_DIR = stringPreferencesKey("root_dir")
        /** Device-only (never in the config file): a fresh install has neither, so the wizard runs. */
        private val KEY_SETUP_DONE = booleanPreferencesKey("setup_done")
        private val KEY_SETUP_RERUN = booleanPreferencesKey("setup_rerun")

        /** Settings that belong to the user's setup and go into SaveSlots/config (see ConfigStore). */
        private val PORTABLE_STRINGS = listOf(KEY_ESDE_DIR, KEY_ROM_DIR, KEY_BUTTON_MAPPING, KEY_SLOT_SORT, KEY_SLOTS_DIR)
        private val PORTABLE_INTS = listOf(KEY_LAUNCH_DELAY_MS)

        const val DEFAULT_ESDE_DIR = "/storage/emulated/0/ES-DE"
        const val DEFAULT_ROM_DIR = "/storage/emulated/0/ROMs"
        const val DEFAULT_LAUNCH_DELAY_MS = 600
        /** Visible (survives uninstalling), next to the user's emulator definitions folder. */
        const val DEFAULT_SLOTS_DIR = "/storage/emulated/0/SaveSlots/saves"
        /** SaveSlots' own folder: config/, emulators/ and (by default) saves/. Not meant to be synced. */
        const val DEFAULT_ROOT_DIR = "/storage/emulated/0/SaveSlots"
    }

    val esdeDir: Flow<String> = context.dataStore.data.map { it[KEY_ESDE_DIR] ?: DEFAULT_ESDE_DIR }
    val romDir: Flow<String> = context.dataStore.data.map { it[KEY_ROM_DIR] ?: DEFAULT_ROM_DIR }
    val launchDelayMs: Flow<Int> = context.dataStore.data.map {
        it[KEY_LAUNCH_DELAY_MS] ?: DEFAULT_LAUNCH_DELAY_MS
    }

    val buttonMapping: Flow<ButtonMapping> = context.dataStore.data.map { ButtonMapping.parse(it[KEY_BUTTON_MAPPING]) }

    val slotsDir: Flow<String> = context.dataStore.data.map { it[KEY_SLOTS_DIR] ?: DEFAULT_SLOTS_DIR }
    val slotSort: Flow<SlotSort> = context.dataStore.data.map { SlotSort.parse(it[KEY_SLOT_SORT]) }

    val rootDir: Flow<String> = context.dataStore.data.map { it[KEY_ROOT_DIR] ?: DEFAULT_ROOT_DIR }

    /** False: the setup wizard shows instead of the app. */
    val setupDone: Flow<Boolean> = context.dataStore.data.map { it[KEY_SETUP_DONE] == true }.distinctUntilChanged()
    /** The wizard was started again from setup (so it can be cancelled). */
    val setupRerun: Flow<Boolean> = context.dataStore.data.map { it[KEY_SETUP_RERUN] == true }

    /** The settings that go into the config file, as JSON; emits on every change to one of them. */
    val portable: Flow<JSONObject> = context.dataStore.data.map { p ->
        JSONObject().apply {
            PORTABLE_STRINGS.forEach { k -> p[k]?.let { put(k.name, it) } }
            PORTABLE_INTS.forEach { k -> p[k]?.let { put(k.name, it) } }
        }
    }.distinctUntilChanged { a, b -> a.toString() == b.toString() }

    /** Replaces the portable settings with [j]'s (a key missing there goes back to its default). */
    suspend fun importPortable(j: JSONObject) = context.dataStore.edit { p ->
        PORTABLE_STRINGS.forEach { k -> if (j.has(k.name)) p[k] = j.getString(k.name) else p.remove(k) }
        PORTABLE_INTS.forEach { k -> if (j.has(k.name)) p[k] = j.getInt(k.name) else p.remove(k) }
    }

    /**
     * An install that predates the wizard: has it been set up (any setting stored)? Then it's
     * marked done, so updating doesn't show the wizard; a fresh install has nothing stored.
     */
    suspend fun markSetupDoneIfConfigured(hasProfiles: Boolean) {
        val p = context.dataStore.data.first()
        if (p[KEY_SETUP_DONE] != null) return
        if (hasProfiles || p.asMap().isNotEmpty()) context.dataStore.edit { it[KEY_SETUP_DONE] = true }
    }

    suspend fun setSetupDone(done: Boolean, rerun: Boolean = false) = context.dataStore.edit {
        it[KEY_SETUP_DONE] = done
        it[KEY_SETUP_RERUN] = rerun
    }

    suspend fun setRootDir(path: String) = context.dataStore.edit { it[KEY_ROOT_DIR] = path }
    suspend fun setEsdeDir(path: String) = context.dataStore.edit { it[KEY_ESDE_DIR] = path }
    suspend fun setRomDir(path: String) = context.dataStore.edit { it[KEY_ROM_DIR] = path }
    suspend fun setLaunchDelayMs(ms: Int) = context.dataStore.edit { it[KEY_LAUNCH_DELAY_MS] = ms }
    suspend fun setSlotsDir(path: String) = context.dataStore.edit { it[KEY_SLOTS_DIR] = path }
    suspend fun setSlotSort(sort: SlotSort) = context.dataStore.edit { it[KEY_SLOT_SORT] = sort.serialize() }
    suspend fun setButtonMapping(m: ButtonMapping?) = context.dataStore.edit {
        if (m == null) it.remove(KEY_BUTTON_MAPPING) else it[KEY_BUTTON_MAPPING] = m.serialize()
    }
}
