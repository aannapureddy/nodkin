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
import app.nodkin.MainActivity
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.nodkin
import app.nodkin.ui.TimeText
import java.time.Duration
import java.time.Instant

/**
 * The notification for a running feed. After an hour on one side it silently asks "Still feeding?"
 * instead, until that is answered. It has its own channel, so the parent can turn off feeds without
 * touching naps, or the other way round.
 *
 * Android bundles an app's loose notifications as soon as there are two, which hides their buttons.
 * Naps have one, so feeds also keep to one, in a group with a [SUMMARY]. Android never shows the
 * summary of a group of one.
 */
class FeedNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /**
     * Brings the notification and the alarm in line with [feed]. [ask] is the parent's setting.
     * [askNow] asks even when that is off, because Done was tapped after an hour.
     */
    fun update(feed: Feed?, ask: Boolean, now: Instant, words: TimeText, askNow: Boolean = false) {
        scheduleQuestion(if (feed == null || !ask) null else FeedTimer.askAt(feed, now)?.takeIf { it > now })
        if (feed == null) {
            manager.cancel(ID)
            manager.cancel(SUMMARY)
            return
        }
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(
            // Default importance keeps it out of the "Silent" group, where the buttons can be hidden. It makes no sound.
            NotificationChannel(CHANNEL, context.getString(R.string.channel_feed), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                },
        )
        val asking = (ask || askNow) && FeedTimer.isForgotten(feed, now)
        val shown = if (asking) question(feed, now, words) else timer(feed, now, words)
        manager.notify(ID, shown)
        manager.notify(SUMMARY, base().setGroupSummary(true).setContentTitle(context.getString(R.string.feed_locked_title)).build())
    }

    private fun timer(feed: Feed, now: Instant, words: TimeText): Notification {
        val side = feed.currentSide ?: Side.LEFT
        val length = feed.time(side, now)
        val other = feed.time(side.other, now)
        val builder = base().setCategory(Notification.CATEGORY_STOPWATCH)
        // Once it has run for an hour, Done has to ask how long it really was, which needs the app.
        val done = if (FeedTimer.isForgotten(feed, now)) open(MainActivity.END_FEED) else send(DONE, feed)
        if (feed.isPaused) {
            builder
                .setContentTitle(context.getString(R.string.feed_paused_title))
                .setContentText(context.getString(R.string.feed_last_on, words.side(side), words.feedLength(length)))
                .addAction(action(R.string.feed_resume, words.side(side), send(TIME, feed, side)))
        } else {
            builder
                .setContentTitle(context.getString(R.string.feeding_side, words.side(side)))
                .counting(now, length)
                .addAction(action(R.string.feed_switch, words.side(side.other), send(TIME, feed, side.other)))
            if (!other.isZero) {
                builder.setContentText(context.getString(R.string.feed_earlier, words.sideName(side.other), words.feedLength(other)))
            }
        }
        return builder
            .addAction(action(R.string.done, null, done))
            .setPublicVersion(
                base().setContentTitle(context.getString(R.string.feed_locked_title))
                    .setContentText(context.getString(R.string.feed_locked_text))
                    .apply { if (!feed.isPaused) counting(now, length) }
                    .build(),
            )
            .build()
    }

    private fun question(feed: Feed, now: Instant, words: TimeText): Notification {
        val side = words.sideName(feed.currentSide ?: Side.LEFT)
        val length = words.length(FeedTimer.stretchLength(feed, now))
        return base()
            .setContentTitle(context.getString(R.string.still_feeding))
            .setContentText(context.getString(R.string.feed_timing_for, side, length))
            .setContentIntent(open(MainActivity.END_FEED))
            .addAction(action(R.string.still_feeding_yes, null, send(STILL, feed)))
            .addAction(action(R.string.not_feeding, null, open(MainActivity.END_FEED)))
            .setPublicVersion(
                base().setContentTitle(context.getString(R.string.feed_locked_title))
                    .setContentText(context.getString(R.string.feed_locked_text))
                    .build(),
            )
            .build()
    }

    private fun base() = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(context.getColor(R.color.feed))
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setGroup(CHANNEL)
        // Follows the phone's own setting for private notifications on the lock screen.
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentIntent(open(MainActivity.OPEN_FEED))

    /** Android draws the counter, so nothing of ours has to keep running. */
    private fun Notification.Builder.counting(now: Instant, length: Duration) =
        setWhen((now - length).toEpochMilli()).setShowWhen(true).setUsesChronometer(true)

    private fun action(text: Int, side: String?, intent: PendingIntent): Notification.Action {
        val label = if (side == null) context.getString(text) else context.getString(text, side)
        return Notification.Action.Builder(null, label, intent).build()
    }

    private fun open(action: String): PendingIntent =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(action), Flags)

    private fun send(what: String, feed: Feed, side: Side? = null): PendingIntent {
        val intent = Intent(context, FeedReceiver::class.java).setAction(what).putExtra(FEED_ID, feed.id).putExtra(SIDE, side?.name)
        return PendingIntent.getBroadcast(context, 0, intent, Flags)
    }

    /** Lint only knows the permission the user grants. This app has USE_EXACT_ALARM. */
    @SuppressLint("MissingPermission")
    private fun scheduleQuestion(at: Instant?) {
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, FeedReceiver::class.java).setAction(ASK), Flags)
        when {
            at == null -> alarms.cancel(intent)
            alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        }
    }

    companion object {
        const val CHANNEL = "feed"
        const val ID = 4
        const val SUMMARY = 5
        internal const val TIME = "time"
        internal const val DONE = "done"
        internal const val STILL = "still"
        internal const val ASK = "ask"
        internal const val FEED_ID = "feed_id"
        internal const val SIDE = "side"
        private const val Flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

/** Handles the feed notification's buttons and its hourly alarm. Taps carry the feed's id, so an old one can't change a newer feed. */
class FeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync {
        val app = context.nodkin
        if (intent.action == FeedNotification.ASK) return@runAsync app.refreshFeeds()
        val id = intent.getStringExtra(FeedNotification.FEED_ID) ?: return@runAsync
        when (intent.action) {
            FeedNotification.TIME -> intent.getStringExtra(FeedNotification.SIDE)?.let { app.feeds.time(id, Side.valueOf(it)) }
            FeedNotification.STILL -> app.feeds.stillFeeding(id)
            FeedNotification.DONE -> {
                val feed = app.feeds.byId(id)
                // The button was drawn before the hour was up. A receiver can't open the app, so ask here.
                if (feed != null && FeedTimer.isForgotten(feed, Instant.now())) app.refreshFeeds(askNow = true) else app.feeds.finish(id)
            }
        }
    }
}
