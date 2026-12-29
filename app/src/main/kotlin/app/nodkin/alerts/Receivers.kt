package app.nodkin.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.nodkin.nodkin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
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

/**
 * Puts the timer notification back after a restart or an app update, which clear it, and redraws it
 * after the phone's clock is changed, which would leave its counter wrong.
 */
class RestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            -> runAsync { context.nodkin.refresh() }
        }
    }
}
