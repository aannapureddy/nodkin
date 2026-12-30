package app.nodkin.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserManager
import app.nodkin.MainActivity
import app.nodkin.R
import java.time.Instant

/** What nap and bedtime alerts ask of Android: one alarm each for [receiver], and a notification with the same sound. */
internal class AlertPhone(private val context: Context, private val receiver: Class<out BroadcastReceiver>, private val id: Int) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** False if Android would only allow a rough time. The parent is told in Settings. */
    val exact: Boolean get() = alarms.canScheduleExactAlarms()

    /** Lint only knows the permission the user grants. This app has USE_EXACT_ALARM, checked by [exact]. */
    @SuppressLint("MissingPermission")
    fun arm(at: Instant) {
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarm())
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarm())
        }
    }

    fun cancel() = alarms.cancel(alarm())

    /** Always the same intent, so setting it again replaces the last one instead of adding another. */
    private fun alarm() = PendingIntent.getBroadcast(context, ALARM, Intent(context, receiver), Flags)

    fun clear() = notifications.cancel(id)

    /** The title and text of the alert, while it is on screen. */
    fun shown(): Pair<String?, String?>? = notifications.activeNotifications.firstOrNull { it.id == id }?.notification?.extras
        ?.let { it.getString(Notification.EXTRA_TITLE) to it.getString(Notification.EXTRA_TEXT) }

    /** [start] handles the button named [button]. [silently] changes an alert on screen without a sound. */
    fun show(title: String, text: String, button: String? = null, start: Class<out BroadcastReceiver>? = null, id: Int = this.id, silently: Boolean = false) {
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
            .setOnlyAlertOnce(silently)
        // Starting a sleep needs the saved ones, which can't be read before the first unlock.
        if (start != null && context.getSystemService(UserManager::class.java).isUserUnlocked) {
            val tapped = PendingIntent.getBroadcast(context, START, Intent(context, start), Flags)
            builder.addAction(Notification.Action.Builder(null, button, tapped).build())
        }
        notifications.notify(id, builder.build())
    }

    private fun createChannel() = notifications.createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH)
            .apply { enableVibration(true) },
    )

    companion object {
        /** Named after naps, which came first. A new one would lose the sound the parent picked. */
        const val CHANNEL = "nap_alerts"
        private const val ALARM = 1
        private const val START = 2
        private const val Flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
