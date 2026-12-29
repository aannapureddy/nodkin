package app.nodkin.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settings by preferencesDataStore("settings")

enum class ClockFormat { PHONE, HOURS_12, HOURS_24 }

class SettingsStore(private val context: Context) {
    private val clockKey = stringPreferencesKey("clock_format")

    val clockFormat: Flow<ClockFormat> = context.settings.data.map { prefs ->
        ClockFormat.entries.firstOrNull { it.name == prefs[clockKey] } ?: ClockFormat.PHONE
    }

    suspend fun setClockFormat(format: ClockFormat) {
        context.settings.edit { it[clockKey] = format.name }
    }
}
