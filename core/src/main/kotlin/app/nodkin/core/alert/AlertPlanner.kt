package app.nodkin.core.alert

import app.nodkin.core.predict.BedtimeEstimate
import app.nodkin.core.predict.Outlook
import app.nodkin.core.sleep.LongestBelievableAwakeTime
import app.nodkin.core.sleep.clockLength
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Hours without alerts. They may run past midnight. */
data class QuietHours(val from: LocalTime, val to: LocalTime) {
    operator fun contains(time: LocalTime): Boolean =
        if (from <= to) time >= from && time < to else time >= from || time < to
}

data class AlertSettings(
    val on: Boolean = true,
    val lead: Duration = Duration.ofMinutes(15),
    val quiet: QuietHours? = null,
    val bedtimeOn: Boolean = true,
    val bedtimeLead: Duration = Duration.ofMinutes(30),
)

/** What to do about an alert right now. There is only ever one of each kind. */
sealed interface AlertPlan {
    data object None : AlertPlan
    data class At(val time: Instant) : AlertPlan

    /** The alert time has passed but what it is about hasn't, so alert straight away. */
    data object Now : AlertPlan
}

object AlertPlanner {
    /** [alerted] says whether the parent has already been told about this waking. */
    fun plan(outlook: Outlook?, settings: AlertSettings, now: Instant, zone: ZoneId, alerted: Boolean): AlertPlan {
        if (outlook !is Outlook.Nap || !settings.on) return AlertPlan.None
        val time = outlook.at.minus(settings.lead)
        val rings = maxOf(time, now)
        // A late nap alert is no use, so one that falls in quiet hours is dropped, not delayed.
        if (settings.quiet?.contains(rings.atZone(zone).toLocalTime()) == true) return AlertPlan.None
        return when {
            time > now -> AlertPlan.At(time)
            outlook.at > now && !alerted -> AlertPlan.Now
            else -> AlertPlan.None
        }
    }

    /**
     * The same for tonight's [bedtime], while the baby is awake since [woke]. [sentAt] is when the last
     * bedtime alert went out: only a sleep that ended after it allows another. Quiet hours don't
     * count, because this alert has its own switch.
     */
    fun planBedtime(bedtime: BedtimeEstimate?, woke: Instant?, settings: AlertSettings, now: Instant, sentAt: Instant?): AlertPlan {
        if (bedtime == null || woke == null || !settings.bedtimeOn) return AlertPlan.None
        if (sentAt != null && woke <= sentAt) return AlertPlan.None
        val time = bedtime.at.minus(settings.bedtimeLead)
        if (nothingLoggedSince(woke, maxOf(time, now))) return AlertPlan.None
        return when {
            time > now -> AlertPlan.At(time)
            bedtime.at > now -> AlertPlan.Now
            else -> AlertPlan.None
        }
    }

    /** Whether a bedtime alert already on screen would still be right with a changed [bedtime] or wake-up. */
    fun stillWorthShowing(bedtime: BedtimeEstimate, woke: Instant, now: Instant): Boolean =
        bedtime.at > now && !nothingLoggedSince(woke, now)

    /** "Awake since" would be wrong if nothing has been logged all day. */
    private fun nothingLoggedSince(woke: Instant, at: Instant) = clockLength(woke, at) >= LongestBelievableAwakeTime
}
