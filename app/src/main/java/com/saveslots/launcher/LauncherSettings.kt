package com.saveslots.launcher

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * A launcher integration's own settings (e.g. ES-DE's folder), from `AppPreferences.launcher(id)`;
 * pass it to the integration when registering it in `SaveSlotsApp`. Kept in DataStore under the
 * integration's id, and saved in SaveSlots' config file with the rest of the setup, so they
 * survive reinstalling and the setup wizard can fill them in again.
 */
class LauncherSettings(
    private val read: (key: String, default: String) -> Flow<String>,
    private val write: suspend (key: String, value: String) -> Unit
) {
    /** A setting, live; [default] while it was never set. */
    fun string(key: String, default: String): Flow<String> = read(key, default)

    suspend fun get(key: String, default: String): String = read(key, default).first()

    suspend fun set(key: String, value: String) = write(key, value)
}
