package app.nodkin.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import app.nodkin.R
import app.nodkin.core.alert.AlertPlan
import app.nodkin.core.alert.AlertPlanner
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.predict.Outlook
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.clockLength
import app.nodkin.ui.TimeText
import java.time.Clock
import java.time.Instant

/** The next nap alert or bedtime alert. Holds times only, never anything about the baby. */
data class DueAlert(
    val sleepId: String,
    val woke: Instant,
    val alertAt: Instant,
    /** The nap or bedtime it is about. */
    val at: Instant,
    /** That time and the wake-up, as the parent reads them. The clock setting can't be read before the first unlock. */
    val atText: String,
    val wokeText: String,
)

/**
 * Remembers the next alert of one kind where it can be read before the phone is first unlocked after a restart.
 * Everything else the app stores stays encrypted until then.
 */
class AlertStore(context: Context, name: String = "next_alert") {
    private val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE)

    /** Written at once, because the phone may be switched off straight after. */
    var due: DueAlert?
        get() {
            val sleepId = prefs.getString("sleep", null) ?: return null
            fun time(key: String) = Instant.ofEpochMilli(prefs.getLong(key, 0))
            return DueAlert(sleepId, time("woke"), time("alert"), time("nap"), prefs.getString("text", null).orEmpty(), prefs.getString("woke_text", null).orEmpty())
        }
        set(alert) = prefs.edit(commit = true) {
            if (alert == null) {
                listOf("sleep", "woke", "alert", "nap", "text", "woke_text").forEach(::remove)
            } else {
                putString("sleep", alert.sleepId)
                putLong("woke", alert.woke.toEpochMilli())
                putLong("alert", alert.alertAt.toEpochMilli())
                putLong("nap", alert.at.toEpochMilli())
                putString("text", alert.atText)
                putString("woke_text", alert.wokeText)
            }
        }

    /** The waking last alerted about, or deliberately passed over, and when. */
    val handled: Pair<String, Instant>?
        get() = prefs.getString("handled", null)?.let { it to Instant.ofEpochMilli(prefs.getLong("handled_at", 0)) }

    fun markHandled(sleepId: String, at: Instant) = prefs.edit(commit = true) {
        putString("handled", sleepId)
        putLong("handled_at", at.toEpochMilli())
    }
}

/** Keeps exactly one alarm set for the next nap alert, and shows the alert when it fires. */
class NapAlerts(private val context: Context, private val clock: Clock, val store: AlertStore = AlertStore(context)) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val phone = AlertPhone(context, NapAlertReceiver::class.java, ALERT_ID)

    val exact: Boolean get() = phone.exact

    /**
     * Replaces the alarm to match [outlook]. After an import ([silently]) a missed alert is passed
     * over, so old records never set one off.
     */
    @Synchronized
    fun update(outlook: Outlook?, settings: AlertSettings, words: TimeText, silently: Boolean) {
        val nap = outlook as? Outlook.Nap
        val alerted = nap != null && store.handled?.first == nap.after.id
        if (!alerted) clear()
        val plan = AlertPlanner.plan(outlook, settings, clock.instant(), words.zone, alerted)
        val due = nap?.let { DueAlert(it.after.id, it.woke, it.at.minus(settings.lead), it.at, words.time(it.at), words.time(it.woke)) }
        when {
            due == null || plan == AlertPlan.None -> cancel()
            plan is AlertPlan.At -> arm(due)
            silently -> {
                cancel()
                store.markHandled(due.sleepId, clock.instant())
            }
            else -> {
                store.due = due
                fire()
            }
        }
    }

    /** Sets the alarm again after a restart, which clears alarms. One that is overdue fires at once. */
    @Synchronized
    fun rearm() {
        store.due?.let(::arm)
    }

    /** Runs when the alarm goes off. */
    @Synchronized
    fun fire() {
        val due = store.due ?: return
        val now = clock.instant()
        // The phone's clock was moved back since the alarm was set.
        if (now < due.alertAt) return arm(due)
        cancel()
        // Too late to be useful, for example after the phone was off. Home still shows the time.
        if (now >= due.at) return
        store.markHandled(due.sleepId, now)
        val awake = TimeText.length(context.resources, clockLength(due.woke, now))
        phone.show(
            context.getString(R.string.alert_title, due.atText),
            context.getString(R.string.alert_text, awake),
            context.getString(R.string.start_nap),
            StartNapReceiver::class.java,
        )
    }

    /** Takes the alert off the screen. */
    fun clear() = phone.clear()

    fun sendTest() = phone.show(context.getString(R.string.test_title), context.getString(R.string.test_text), id = TEST_ID)

    /** Redraws the timer notification once [running] is long enough to ask about. */
    fun checkOnLongSleep(running: Sleep?) {
        val check = PendingIntent.getBroadcast(context, CHECK, Intent(context, LongSleepReceiver::class.java), Flags)
        val time = running?.start?.plus(Sleep.askAfter(running.type))
        if (time == null || time <= clock.instant()) {
            alarms.cancel(check)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toEpochMilli(), check)
        }
    }

    private fun arm(due: DueAlert) {
        store.due = due
        phone.arm(due.alertAt)
    }

    private fun cancel() {
        store.due = null
        phone.cancel()
    }

    private companion object {
        const val ALERT_ID = 2
        const val TEST_ID = 3
        const val CHECK = 3
        const val Flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
