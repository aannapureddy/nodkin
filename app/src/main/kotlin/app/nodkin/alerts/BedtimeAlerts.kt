package app.nodkin.alerts

import android.content.Context
import app.nodkin.R
import app.nodkin.core.alert.AlertPlan
import app.nodkin.core.alert.AlertPlanner
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.predict.BedtimeEstimate
import app.nodkin.core.predict.Outlook
import app.nodkin.ui.TimeText
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Keeps at most one alarm set, for the alert before tonight's bedtime, and shows the alert when it fires. */
class BedtimeAlerts(
    private val context: Context,
    private val clock: Clock,
    private val naps: NapAlerts,
    val store: AlertStore = AlertStore(context, "next_bedtime_alert"),
) {
    private val phone = AlertPhone(context, BedtimeAlertReceiver::class.java, ALERT_ID)

    /** Replaces the alarm to match [bedtime]. [silently] is for imports, as for naps. */
    @Synchronized
    fun update(outlook: Outlook?, bedtime: BedtimeEstimate?, settings: AlertSettings, words: TimeText, silently: Boolean) {
        // Nothing while the baby sleeps. It is worked out again after the wake-up.
        val (after, woke) = when (outlook) {
            is Outlook.Nap -> outlook.after to outlook.woke
            is Outlook.Bedtime -> outlook.after to outlook.woke
            else -> null to null
        }
        // One "sent" well in the future went out while the phone's clock was wrong, so it doesn't count.
        val sentAt = store.handled?.second?.takeIf { it <= clock.instant().plus(ClockSlack) }
        // An alert stays on screen until the baby has slept.
        if (bedtime == null || woke == null || sentAt == null || woke > sentAt) phone.clear() else correct(bedtime, woke, words)
        val plan = AlertPlanner.planBedtime(bedtime, woke, settings, clock.instant(), sentAt)
        if (plan == AlertPlan.None || bedtime == null || after == null || woke == null) return cancel()
        val due = DueAlert(after.id, woke, bedtime.at.minus(settings.bedtimeLead), bedtime.at, words.time(bedtime.at), words.time(woke))
        when {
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

    /** Brings an alert that is still on screen in line with a corrected wake-up or bedtime, without a sound. */
    private fun correct(bedtime: BedtimeEstimate, woke: Instant, words: TimeText) {
        val title = title(words.time(bedtime.at))
        val text = text(words.time(woke))
        val shown = phone.shown() ?: return
        if (shown == title to text) return
        if (AlertPlanner.stillWorthShowing(bedtime, woke, clock.instant())) show(title, text, silently = true) else phone.clear()
    }

    private fun title(at: String) = context.getString(R.string.bedtime_alert_title, at)
    private fun text(woke: String) = context.getString(R.string.bedtime_alert_text, woke)

    private fun show(title: String, text: String, silently: Boolean = false) =
        phone.show(title, text, context.getString(R.string.start_night), StartNightReceiver::class.java, silently = silently)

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
        // Too late to be useful, for example after the phone was off.
        if (now >= due.at) return
        store.markHandled(due.sleepId, now)
        // Android hides the buttons when an app shows two loose alerts, and the nap one is out of date.
        naps.clear()
        show(title(due.atText), text(due.wokeText))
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
        const val ALERT_ID = 6

        /** Phones correct their clocks by seconds all the time. That must not send an alert twice. */
        val ClockSlack: Duration = Duration.ofMinutes(5)
    }
}
