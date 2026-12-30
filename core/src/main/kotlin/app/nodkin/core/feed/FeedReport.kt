package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** What was logged on one day. Nothing here is an average, a target or a judgment. */
data class FeedDay(
    val date: LocalDate,
    val feeds: Int,
    val left: Duration,
    val right: Duration,
    /** Null when no bottle that day has an amount. */
    val bottle: Amount?,
    val bottlesWithoutAmount: Int,
    /** Breast feeds that count as feeds but add no minutes. */
    val feedsWithoutMinutes: Int = 0,
)

object FeedReport {
    /** The [length] days up to [today], oldest first. A feed counts on the day it started, where it was logged. */
    fun days(feeds: List<Feed>, today: LocalDate, length: Int, unit: VolumeUnit, now: Instant): List<FeedDay> {
        val byDay = feeds.groupBy { it.day }
        return (length - 1L downTo 0L).map { today.minusDays(it) }.map { date ->
            val logged = byDay[date].orEmpty()
            val bottles = logged.filter { it.kind == FeedKind.BOTTLE }
            val amounts = bottles.mapNotNull { it.amount }
            fun time(side: Side) = logged.filter { it.kind == FeedKind.BREAST }.fold(Duration.ZERO) { sum, feed -> sum + feed.time(side, now) }
            FeedDay(
                date = date,
                feeds = logged.size,
                left = time(Side.LEFT),
                right = time(Side.RIGHT),
                bottle = if (amounts.isEmpty()) null else Amount.total(amounts, unit),
                bottlesWithoutAmount = bottles.size - amounts.size,
                feedsWithoutMinutes = logged.count { it.hasNoMinutes },
            )
        }
    }
}
