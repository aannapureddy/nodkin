package app.nodkin.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.nodkin.MainActivity
import app.nodkin.R
import app.nodkin.core.sleep.Sleep
import java.time.Instant

/**
 * The notification shown while a sleep is running. Android draws the counter from the start time,
 * so nothing of ours has to keep running.
 */
class TimerNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show(running: Sleep?, now: Instant) {
        if (running == null) {
            manager.cancel(ID)
            return
        }
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return

        manager.createNotificationChannel(
            // Default importance keeps it out of the "Silent" group, where Stop would be hidden. It makes no sound.
            NotificationChannel(CHANNEL, context.getString(R.string.channel_timer), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                },
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getBroadcast(
            context,
            0,
            StopTimerReceiver.intent(context, running.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val asking = running.isUnusuallyLong(now)
        manager.notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(if (asking) R.string.still_asleep_title else R.string.timer_notification_title))
                .setContentText(context.getString(if (asking) R.string.still_asleep_notification else R.string.timer_notification_text))
                .setWhen(running.start.toEpochMilli())
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STOPWATCH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setColor(context.getColor(R.color.sleep))
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, context.getString(R.string.stop), stop).build())
                .build(),
        )
    }

    private companion object {
        const val CHANNEL = "timer"
        const val ID = 1
    }
}
