package app.nodkin

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import app.nodkin.alerts.TimerNotification
import app.nodkin.data.BackupRepository
import app.nodkin.data.ImportRepository
import app.nodkin.data.NodkinDatabase
import app.nodkin.data.PredictionRepository
import app.nodkin.data.SettingsStore
import app.nodkin.data.SleepRepository
import java.io.File
import java.time.Clock
import java.time.ZoneId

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
    val imports by lazy { ImportRepository(db, Clock.systemUTC(), onChanged = ::refresh) }

    /** Brings the estimate, and everything outside the app's screens, in line with the saved sleeps. */
    suspend fun refresh() {
        predictions.update()
        timerNotification.show(sleeps.currentlyRunning())
    }
}

val Context.nodkin: NodkinApp get() = applicationContext as NodkinApp
