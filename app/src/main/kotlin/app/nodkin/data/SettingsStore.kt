package app.nodkin.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ClockFormat { PHONE, HOURS_12, HOURS_24 }

class SettingsStore(private val store: DataStore<Preferences>) {
    val clockFormat: Flow<ClockFormat> = store.data.map { prefs ->
        ClockFormat.entries.firstOrNull { it.name == prefs[CLOCK] } ?: ClockFormat.PHONE
    }

    val lastBackup: Flow<Instant?> = store.data.map { prefs -> prefs[LAST_BACKUP]?.let(Instant::ofEpochMilli) }

    /** The parent's own wake window in minutes, or null to work it out. */
    val manualWindow: Flow<Int?> = store.data.map { it[MANUAL_WINDOW] }

    suspend fun setManualWindow(minutes: Int?) {
        store.edit { if (minutes == null) it.remove(MANUAL_WINDOW) else it[MANUAL_WINDOW] = minutes }
    }

    suspend fun setClockFormat(format: ClockFormat) {
        store.edit { it[CLOCK] = format.name }
    }

    suspend fun setLastBackup(at: Instant) {
        store.edit { it[LAST_BACKUP] = at.toEpochMilli() }
    }

    suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val CLOCK = stringPreferencesKey("clock_format")
        val MANUAL_WINDOW = intPreferencesKey("manual_window")
        val LAST_BACKUP = longPreferencesKey("last_backup")
    }
}
