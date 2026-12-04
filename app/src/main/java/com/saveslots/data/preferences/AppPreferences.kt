package com.saveslots.data.preferences

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.saveslots.data.model.SlotSort
import com.saveslots.launcher.LauncherSettings
import com.saveslots.ui.input.ButtonMapping
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_prefs",
    // Run before the first read, so nothing ever sees the old keys.
    produceMigrations = { listOf(LegacyLauncherKeys, LegacySlotsDir) }
)

/**
 * The slot folder used to be a setting of its own (`slots_dir`); now it's always `saves` in the
 * SaveSlots folder. An old slot folder named `saves` gives its parent as the SaveSlots folder; any
 * other becomes the SaveSlots folder itself, and its slots move into `saves`
 * (SlotStore.adoptLooseSlots).
 */
private object LegacySlotsDir : DataMigration<Preferences> {
    private val OLD = stringPreferencesKey("slots_dir")
    private val ROOT = stringPreferencesKey("root_dir")

    override suspend fun shouldMigrate(currentData: Preferences) = currentData.contains(OLD)

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            val old = java.io.File(this[OLD]!!)
            this[ROOT] = if (old.name == "saves") old.parent ?: old.path else old.path
            remove(OLD)
        }.toPreferences()

    override suspend fun cleanUp() {}
}

/** Launcher-specific settings, prefixed `launcher.<id>.` (see [AppPreferences.launcher]). */
private const val LAUNCHER_PREFIX = "launcher."

/** Settings stored before launcher integrations had their own (old key → new key). */
private val LEGACY_LAUNCHER_KEYS = mapOf("esde_dir" to "launcher.esde.dir", "rom_dir" to "launcher.esde.romDir")

/** Moves [LEGACY_LAUNCHER_KEYS] to their new names, once. */
private object LegacyLauncherKeys : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences) =
        LEGACY_LAUNCHER_KEYS.keys.any { currentData.contains(stringPreferencesKey(it)) }

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            for ((old, new) in LEGACY_LAUNCHER_KEYS) {
                val value = this[stringPreferencesKey(old)] ?: continue
                if (this[stringPreferencesKey(new)] == null) this[stringPreferencesKey(new)] = value
                remove(stringPreferencesKey(old))
            }
        }.toPreferences()

    override suspend fun cleanUp() {}
}

class AppPreferences(private val context: Context) {

    companion object {
        private val KEY_LAUNCH_DELAY_MS = intPreferencesKey("launch_delay_ms")
        private val KEY_BUTTON_MAPPING = stringPreferencesKey("button_mapping")
        private val KEY_SLOT_SORT = stringPreferencesKey("slot_sort")
        private val KEY_ROOT_DIR = stringPreferencesKey("root_dir")
        /** Device-only (never in the config file): a fresh install has neither, so the wizard runs. */
        private val KEY_SETUP_DONE = booleanPreferencesKey("setup_done")
        private val KEY_SETUP_RERUN = booleanPreferencesKey("setup_rerun")
        /** Which [SETUP_VERSION] the setup was made with. Device-only. */
        private val KEY_SETUP_VERSION = intPreferencesKey("setup_version")

        /** 2: emulator setups per platform + app, separate from launchers' profiles. */
        const val SETUP_VERSION = 2

        /**
         * Settings that belong to the user's setup and go into SaveSlots/config (see ConfigStore),
         * together with every launcher integration's settings ([launcher]).
         */
        private val PORTABLE_STRINGS = listOf(KEY_BUTTON_MAPPING, KEY_SLOT_SORT)
        private val PORTABLE_INTS = listOf(KEY_LAUNCH_DELAY_MS)

        const val DEFAULT_LAUNCH_DELAY_MS = 600
        /** SaveSlots' own folder: config/, emulators/ and (by default) saves/. Not meant to be synced. */
        const val DEFAULT_ROOT_DIR = "/storage/emulated/0/SaveSlots"
    }

    val launchDelayMs: Flow<Int> = context.dataStore.data.map {
        it[KEY_LAUNCH_DELAY_MS] ?: DEFAULT_LAUNCH_DELAY_MS
    }

    val buttonMapping: Flow<ButtonMapping> = context.dataStore.data.map { ButtonMapping.parse(it[KEY_BUTTON_MAPPING]) }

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
            p.asMap().forEach { (k, v) -> if (k.name.startsWith(LAUNCHER_PREFIX) && v is String) put(k.name, v) }
        }
    }.distinctUntilChanged { a, b -> a.toString() == b.toString() }

    /** Replaces the portable settings with [j]'s (a key missing there goes back to its default). */
    suspend fun importPortable(j: JSONObject) = context.dataStore.edit { p ->
        PORTABLE_STRINGS.forEach { k -> if (j.has(k.name)) p[k] = j.getString(k.name) else p.remove(k) }
        PORTABLE_INTS.forEach { k -> if (j.has(k.name)) p[k] = j.getInt(k.name) else p.remove(k) }
        p.asMap().keys.filter { it.name.startsWith(LAUNCHER_PREFIX) }.forEach { p.remove(it) }
        for (name in j.keys()) {
            // A config written before launchers had their own settings uses the old names.
            val key = LEGACY_LAUNCHER_KEYS[name] ?: name
            if (key.startsWith(LAUNCHER_PREFIX) && j.get(name) is String) p[stringPreferencesKey(key)] = j.getString(name)
        }
    }

    /**
     * A launcher integration's own settings (stored as `launcher.<id>.<key>`). They're saved in
     * the config file and restored with it like SaveSlots' own (ConfigStore).
     */
    fun launcher(id: String) = LauncherSettings(
        read = { key, default -> context.dataStore.data.map { it[stringPreferencesKey("$LAUNCHER_PREFIX$id.$key")] ?: default } },
        write = { key, value -> context.dataStore.edit { it[stringPreferencesKey("$LAUNCHER_PREFIX$id.$key")] = value } }
    )

    /**
     * A setup made by a SaveSlots whose setup worked differently (an older [SETUP_VERSION]) can't
     * be used as it is: the setup wizard runs again (it restores what it can from the config file).
     */
    suspend fun checkSetupVersion() {
        if (context.dataStore.data.first()[KEY_SETUP_VERSION] == SETUP_VERSION) return
        context.dataStore.edit {
            if (it[KEY_SETUP_DONE] == true) it[KEY_SETUP_DONE] = false
            it[KEY_SETUP_RERUN] = false
            it[KEY_SETUP_VERSION] = SETUP_VERSION
        }
    }

    suspend fun setSetupDone(done: Boolean, rerun: Boolean = false) = context.dataStore.edit {
        it[KEY_SETUP_DONE] = done
        it[KEY_SETUP_RERUN] = rerun
    }

    suspend fun setRootDir(path: String) = context.dataStore.edit { it[KEY_ROOT_DIR] = path }
    suspend fun setLaunchDelayMs(ms: Int) = context.dataStore.edit { it[KEY_LAUNCH_DELAY_MS] = ms }
    suspend fun setSlotSort(sort: SlotSort) = context.dataStore.edit { it[KEY_SLOT_SORT] = sort.serialize() }
    suspend fun setButtonMapping(m: ButtonMapping?) = context.dataStore.edit {
        if (m == null) it.remove(KEY_BUTTON_MAPPING) else it[KEY_BUTTON_MAPPING] = m.serialize()
    }
}
