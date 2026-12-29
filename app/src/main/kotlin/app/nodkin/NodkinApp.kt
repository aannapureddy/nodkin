package app.nodkin

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import app.nodkin.alerts.NapAlerts
import app.nodkin.alerts.TimerNotification
import app.nodkin.data.BackupRepository
import app.nodkin.data.ImportRepository
import app.nodkin.data.NodkinDatabase
import app.nodkin.data.PredictionRepository
import app.nodkin.data.SettingsStore
import app.nodkin.data.ReportRepository
import app.nodkin.data.SleepRepository
import app.nodkin.ui.TimeText
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.settingsFile by preferencesDataStore("settings")

/** Holds the few objects the app shares. Small enough not to need a library for it. */
class NodkinApp : Application() {
    val db by lazy { NodkinDatabase.open(this) }
    val settings by lazy { SettingsStore(settingsFile) }
    val timerNotification by lazy { TimerNotification(this) }
    val sleeps: SleepRepository by lazy {
        SleepRepository(db, Clock.systemUTC(), ZoneId::systemDefault, onChanged = ::refresh)
    }

    val backups by lazy {
        BackupRepository(db, settings, Clock.systemUTC(), File(filesDir, "before-restore.json"), onChanged = ::refresh)
    }

    val predictions by lazy { PredictionRepository(db, settings, Clock.systemUTC()) }
    val imports by lazy { ImportRepository(db, Clock.systemUTC(), onChanged = { refresh(silently = true) }) }

    val reports by lazy { ReportRepository(db, settings, Clock.systemUTC()) }
    val napAlerts by lazy { NapAlerts(this, Clock.systemUTC()) }
    private val refreshing = Mutex()

    /** Brings the estimate, and everything outside the app's screens, in line with the saved sleeps. */
    suspend fun refresh() = refresh(silently = false)

    /** [silently] is for imports, which never set off an alert for a time that has already passed. */
    private suspend fun refresh(silently: Boolean) = refreshing.withLock {
        val prediction = predictions.update()
        val running = sleeps.currentlyRunning()
        val words = TimeText.of(this, settings.clockFormat.first())
        timerNotification.show(running, Instant.now())
        napAlerts.checkOnLongSleep(running)
        napAlerts.update(prediction?.outlook, settings.alerts.first(), words, silently)
        napAlerts.store.handled?.let { (sleepId, at) -> predictions.markAlerted(sleepId, at) }
    }
}

val Context.nodkin: NodkinApp get() = applicationContext as NodkinApp
