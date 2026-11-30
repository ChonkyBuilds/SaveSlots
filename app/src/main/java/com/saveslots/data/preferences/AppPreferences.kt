package com.saveslots.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

class AppPreferences(private val context: Context) {

    companion object {
        private val KEY_ESDE_DIR = stringPreferencesKey("esde_dir")
        private val KEY_ROM_DIR = stringPreferencesKey("rom_dir")
        private val KEY_LAUNCH_DELAY_MS = intPreferencesKey("launch_delay_ms")

        const val DEFAULT_ESDE_DIR = "/storage/emulated/0/ES-DE"
        const val DEFAULT_ROM_DIR = "/storage/emulated/0/ROMs"
        const val DEFAULT_LAUNCH_DELAY_MS = 600
    }

    val esdeDir: Flow<String> = context.dataStore.data.map { it[KEY_ESDE_DIR] ?: DEFAULT_ESDE_DIR }
    val romDir: Flow<String> = context.dataStore.data.map { it[KEY_ROM_DIR] ?: DEFAULT_ROM_DIR }
    val launchDelayMs: Flow<Int> = context.dataStore.data.map {
        it[KEY_LAUNCH_DELAY_MS] ?: DEFAULT_LAUNCH_DELAY_MS
    }

    suspend fun setEsdeDir(path: String) = context.dataStore.edit { it[KEY_ESDE_DIR] = path }
    suspend fun setRomDir(path: String) = context.dataStore.edit { it[KEY_ROM_DIR] = path }
    suspend fun setLaunchDelayMs(ms: Int) = context.dataStore.edit { it[KEY_LAUNCH_DELAY_MS] = ms }
}
