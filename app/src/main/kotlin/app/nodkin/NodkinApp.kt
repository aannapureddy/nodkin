package app.nodkin

import android.app.Application
import android.content.Context
import app.nodkin.alerts.TimerNotification
import app.nodkin.data.NodkinDatabase
import app.nodkin.data.SettingsStore
import app.nodkin.data.SleepRepository
import java.time.Clock
import java.time.ZoneId

/** Holds the few objects the app shares. Small enough not to need a library for it. */
class NodkinApp : Application() {
    val db by lazy { NodkinDatabase.open(this) }
    val settings by lazy { SettingsStore(this) }
    val timerNotification by lazy { TimerNotification(this) }
    val sleeps: SleepRepository by lazy {
        SleepRepository(db, Clock.systemUTC(), ZoneId::systemDefault, onChanged = ::refresh)
    }

    /** Brings everything outside the app's screens in line with the saved sleeps. */
    suspend fun refresh() {
        timerNotification.show(sleeps.currentlyRunning())
    }
}

val Context.nodkin: NodkinApp get() = applicationContext as NodkinApp
