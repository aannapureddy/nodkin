package app.nodkin.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.alert.QuietHours
import app.nodkin.core.feed.VolumeUnit
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ClockFormat { PHONE, HOURS_12, HOURS_24 }

/** [unit] is null until the parent picks one, so the phone's region decides. */
data class FeedSettings(val onHome: Boolean = true, val unit: VolumeUnit? = null, val ask: Boolean = true) {
    val shownUnit: VolumeUnit get() = unit ?: if (Locale.getDefault().country == "US") VolumeUnit.OZ else VolumeUnit.ML
}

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

    val alerts: Flow<AlertSettings> = store.data.map { prefs ->
        fun time(key: Preferences.Key<Int>, otherwise: LocalTime) = prefs[key]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: otherwise
        AlertSettings(
            on = prefs[ALERTS_ON] ?: true,
            lead = Duration.ofMinutes((prefs[LEAD] ?: DEFAULT_LEAD).toLong()),
            quiet = if (prefs[QUIET_ON] == true) {
                QuietHours(time(QUIET_FROM, LocalTime.of(20, 0)), time(QUIET_TO, LocalTime.of(6, 0)))
            } else {
                null
            },
            bedtimeOn = prefs[BEDTIME_ALERT_ON] ?: true,
            bedtimeLead = Duration.ofMinutes((prefs[BEDTIME_LEAD] ?: DEFAULT_BEDTIME_LEAD).toLong()),
        )
    }

    suspend fun setAlerts(alerts: AlertSettings) {
        store.edit { prefs ->
            prefs[ALERTS_ON] = alerts.on
            prefs[LEAD] = alerts.lead.toMinutes().toInt()
            prefs[BEDTIME_ALERT_ON] = alerts.bedtimeOn
            prefs[BEDTIME_LEAD] = alerts.bedtimeLead.toMinutes().toInt()
            prefs[QUIET_ON] = alerts.quiet != null
            alerts.quiet?.let {
                prefs[QUIET_FROM] = it.from.toSecondOfDay() / 60
                prefs[QUIET_TO] = it.to.toSecondOfDay() / 60
            }
        }
    }

    val feeds: Flow<FeedSettings> = store.data.map { prefs ->
        FeedSettings(
            onHome = prefs[FEEDS_ON_HOME] ?: true,
            unit = VolumeUnit.entries.firstOrNull { it.name == prefs[BOTTLE_UNIT] },
            ask = prefs[ASK_STILL_FEEDING] ?: true,
        )
    }

    suspend fun setFeeds(feeds: FeedSettings) {
        store.edit { prefs ->
            prefs[FEEDS_ON_HOME] = feeds.onHome
            prefs[ASK_STILL_FEEDING] = feeds.ask
            if (feeds.unit == null) prefs.remove(BOTTLE_UNIT) else prefs[BOTTLE_UNIT] = feeds.unit.name
        }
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
        const val DEFAULT_LEAD = 15
        const val DEFAULT_BEDTIME_LEAD = 30
        val ALERTS_ON = booleanPreferencesKey("alerts_on")
        val LEAD = intPreferencesKey("alert_lead")
        val BEDTIME_ALERT_ON = booleanPreferencesKey("bedtime_alert_on")
        val BEDTIME_LEAD = intPreferencesKey("bedtime_alert_lead")
        val QUIET_ON = booleanPreferencesKey("quiet_on")
        val QUIET_FROM = intPreferencesKey("quiet_from")
        val QUIET_TO = intPreferencesKey("quiet_to")
        val FEEDS_ON_HOME = booleanPreferencesKey("feeds_on_home")
        val BOTTLE_UNIT = stringPreferencesKey("bottle_unit")
        val ASK_STILL_FEEDING = booleanPreferencesKey("ask_still_feeding")
        val MANUAL_WINDOW = intPreferencesKey("manual_window")
        val LAST_BACKUP = longPreferencesKey("last_backup")
    }
}
