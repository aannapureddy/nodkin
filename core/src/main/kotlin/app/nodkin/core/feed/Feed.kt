package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class FeedKind { BREAST, BOTTLE }

enum class Side {
    LEFT,
    RIGHT;

    val other: Side get() = if (this == LEFT) RIGHT else LEFT
}

enum class Contents { BREAST_MILK, FORMULA, BOTH }

enum class FeedSource { TIMED, TYPED, IMPORTED }

/**
 * An unbroken run of the timer on one side. [to] is null while it is counting. [resumed] means it
 * carries on the same stretch after a pause, rather than starting a new one.
 */
data class Span(val side: Side, val from: Instant, val to: Instant? = null, val resumed: Boolean = false) {
    fun length(now: Instant): Duration = Duration.between(from, to ?: now).coerceAtLeast(Duration.ZERO)
}

/**
 * One feed. A breast feed holds the time on each side; a bottle holds an amount.
 *
 * While the timer is running or paused, the time is in [spans] and [end], [left] and [right] are not
 * set yet. Finishing it adds the spans up, because only the totals matter afterwards.
 */
data class Feed(
    val id: String,
    val kind: FeedKind,
    val start: Instant,
    /** Where the feed was logged. Its times are always shown in this zone. */
    val zone: ZoneId,
    /** Null for bottles, for running feeds, and for imported feeds without one. */
    val end: Instant? = null,
    val left: Duration = Duration.ZERO,
    val right: Duration = Duration.ZERO,
    /** Null when it isn't known. */
    val lastSide: Side? = null,
    val amount: Amount? = null,
    val contents: Contents? = null,
    val notes: String = "",
    val source: FeedSource = FeedSource.TIMED,
    val createdAt: Instant = start,
    val updatedAt: Instant = createdAt,
    val importId: String? = null,
    val spans: List<Span> = emptyList(),
    /** When the parent last said this feed is still going. */
    val confirmedAt: Instant? = null,
    /** False when only the side is remembered. [left] and [right] are then zero, but nobody measured that. */
    val timeRecorded: Boolean = true,
) {
    val isRunning: Boolean get() = spans.isNotEmpty()

    /** Running, but not counting. */
    val isPaused: Boolean get() = isRunning && spans.last().to != null

    /** The side being timed now, or the one it was paused on. */
    val currentSide: Side? get() = spans.lastOrNull()?.side

    /** The day a feed counts on is the day it started. */
    val day: LocalDate get() = start.atZone(zone).toLocalDate()

    fun time(side: Side, now: Instant): Duration = when {
        isRunning -> spans.filter { it.side == side }.fold(Duration.ZERO) { sum, span -> sum + span.length(now) }
        side == Side.LEFT -> left
        else -> right
    }

    /** A finished breast feed whose length nobody knows, such as an old import with no side either. */
    val hasNoMinutes: Boolean
        get() = kind == FeedKind.BREAST && !isRunning && left.isZero && right.isZero && (!timeRecorded || lastSide == null)

    /** Only a point in time: a bottle, or a feed with a side but no minutes. */
    val isMoment: Boolean get() = kind == FeedKind.BOTTLE || (!timeRecorded && !isRunning && (end == null || end == start))

    fun total(now: Instant): Duration = time(Side.LEFT, now) + time(Side.RIGHT, now)
}
