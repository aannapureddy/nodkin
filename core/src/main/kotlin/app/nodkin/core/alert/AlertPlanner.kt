package app.nodkin.core.alert

import app.nodkin.core.predict.Outlook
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
)

/** What to do about the nap alert right now. There is only ever one. */
sealed interface AlertPlan {
    data object None : AlertPlan
    data class At(val time: Instant) : AlertPlan

    /** The alert time has passed but the nap hasn't, so alert straight away. */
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
}
