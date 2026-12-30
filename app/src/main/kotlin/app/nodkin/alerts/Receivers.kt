package app.nodkin.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.nodkin.core.sleep.SleepType
import app.nodkin.nodkin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

/** Handles Stop on the timer notification. It carries the sleep's id, so an old tap can't stop a newer sleep. */
class StopTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(SLEEP_ID) ?: return
        runAsync { context.nodkin.sleeps.stop(id) }
    }

    companion object {
        private const val SLEEP_ID = "sleep_id"

        fun intent(context: Context, sleepId: String): Intent =
            Intent(context, StopTimerReceiver::class.java).putExtra(SLEEP_ID, sleepId)
    }
}

/** The nap alert's alarm. Runs before the first unlock too, so it touches nothing but [AlertStore]. */
class NapAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.nodkin.napAlerts.fire()
}

/** The bedtime alert's alarm, which can also go off before the first unlock. */
class BedtimeAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.nodkin.bedtimeAlerts.fire()
}

/** Sets the alarms again after a restart, even if the phone is never unlocked. */
class LockedBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        context.nodkin.napAlerts.rearm()
        context.nodkin.bedtimeAlerts.rearm()
    }
}

/** Handles Start nap on the alert. */
class StartNapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync { context.nodkin.sleeps.start() }
}

/** Handles Start night sleep on the bedtime alert. The parent has said it is the night, whatever the time. */
class StartNightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync { context.nodkin.sleeps.start(SleepType.NIGHT) }
}

/** Turns the timer notification into the "still asleep?" question. */
class LongSleepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync { context.nodkin.refresh() }
}

/**
 * Puts the notifications and alarms back after a restart or an app update, which clear
 * them, and sets them again after the phone's clock or time zone is changed.
 */
class RestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> runAsync {
                context.nodkin.refresh()
                context.nodkin.refreshFeeds()
            }
        }
    }
}
