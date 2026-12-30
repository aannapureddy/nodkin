package app.nodkin.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserManager
import androidx.core.content.edit
import app.nodkin.MainActivity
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

/** The one alert that is due next. Holds times only, never anything about the baby. */
data class DueAlert(val sleepId: String, val woke: Instant, val alertAt: Instant, val napAt: Instant, val napText: String)

/**
 * Remembers the next alert where it can be read before the phone is first unlocked after a restart.
 * Everything else the app stores stays encrypted until then.
 */
class AlertStore(context: Context) {
    private val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("next_alert", Context.MODE_PRIVATE)

    /** Written at once, because the phone may be switched off straight after. */
    var due: DueAlert?
        get() {
            val sleepId = prefs.getString("sleep", null) ?: return null
            fun time(key: String) = Instant.ofEpochMilli(prefs.getLong(key, 0))
            return DueAlert(sleepId, time("woke"), time("alert"), time("nap"), prefs.getString("text", null).orEmpty())
        }
        set(alert) = prefs.edit(commit = true) {
            if (alert == null) {
                listOf("sleep", "woke", "alert", "nap", "text").forEach(::remove)
            } else {
                putString("sleep", alert.sleepId)
                putLong("woke", alert.woke.toEpochMilli())
                putLong("alert", alert.alertAt.toEpochMilli())
                putLong("nap", alert.napAt.toEpochMilli())
                putString("text", alert.napText)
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
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** False if Android would only allow a rough time. The parent is told in Settings. */
    val exact: Boolean get() = alarms.canScheduleExactAlarms()

    /**
     * Replaces the alarm to match [outlook]. After an import ([silently]) a missed alert is passed
     * over, so old records never set one off.
     */
    @Synchronized
    fun update(outlook: Outlook?, settings: AlertSettings, words: TimeText, silently: Boolean) {
        val nap = outlook as? Outlook.Nap
        val alerted = nap != null && store.handled?.first == nap.after.id
        if (!alerted) notifications.cancel(ALERT_ID)
        val plan = AlertPlanner.plan(outlook, settings, clock.instant(), words.zone, alerted)
        val due = nap?.let { DueAlert(it.after.id, it.woke, it.at.minus(settings.lead), it.at, words.time(it.at)) }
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
        if (now >= due.napAt) return
        store.markHandled(due.sleepId, now)
        val awake = TimeText.length(context.resources, clockLength(due.woke, now))
        show(
            ALERT_ID,
            context.getString(R.string.alert_title, due.napText),
            context.getString(R.string.alert_text, awake),
            canStart = true,
        )
    }

    fun sendTest() = show(TEST_ID, context.getString(R.string.test_title), context.getString(R.string.test_text), canStart = false)

    /** Redraws the timer notification once [running] is long enough to ask about. */
    fun checkOnLongSleep(running: Sleep?) {
        val check = PendingIntent.getBroadcast(context, CHECK, Intent(context, LongSleepReceiver::class.java), Flags)
        val time = running?.start?.plus(Sleep.askAfter(running.typeForEstimates))
        if (time == null || time <= clock.instant()) {
            alarms.cancel(check)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toEpochMilli(), check)
        }
    }

    /** Lint only knows the permission the user grants. This app has USE_EXACT_ALARM, checked by [exact]. */
    @SuppressLint("MissingPermission")
    private fun arm(due: DueAlert) {
        store.due = due
        val time = due.alertAt.toEpochMilli()
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarmIntent())
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarmIntent())
        }
    }

    private fun cancel() {
        store.due = null
        alarms.cancel(alarmIntent())
    }

    /** Always the same intent, so setting it again replaces the last one instead of adding another. */
    private fun alarmIntent() =
        PendingIntent.getBroadcast(context, ALARM, Intent(context, NapAlertReceiver::class.java), Flags)

    private fun show(id: Int, title: String, text: String, canStart: Boolean) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        createChannel()
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), Flags)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(context.getColor(R.color.awake))
            .setContentIntent(open)
            .setAutoCancel(true)
        // Starting a nap needs the saved sleeps, which can't be read before the first unlock.
        if (canStart && context.getSystemService(UserManager::class.java).isUserUnlocked) {
            val start = PendingIntent.getBroadcast(context, START, Intent(context, StartNapReceiver::class.java), Flags)
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.start_nap), start).build())
        }
        notifications.notify(id, builder.build())
    }

    /** Creates the channel early too, so its sound can be changed in Android's settings before the first alert. */
    fun createChannel() = notifications.createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH)
            .apply { enableVibration(true) },
    )

    companion object {
        const val CHANNEL = "nap_alerts"
        private const val ALERT_ID = 2
        private const val TEST_ID = 3
        private const val ALARM = 1
        private const val START = 2
        private const val CHECK = 3
        private const val Flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
