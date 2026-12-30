package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Why a feed can't be saved. */
sealed interface FeedProblem {
    data object NoSideOrMinutes : FeedProblem

    data object InTheFuture : FeedProblem

    data object NoAmount : FeedProblem

    data class Overlaps(val other: Feed) : FeedProblem
}

object FeedRules {
    /**
     * Returns the first problem with saving [candidate] beside [others], or null if it is fine.
     * [old] is the saved version, if there is one. What it already lacks or overlaps is not held
     * against it, so a note can be added to any imported feed.
     */
    fun check(candidate: Feed, old: Feed?, others: List<Feed>, now: Instant): FeedProblem? {
        if (candidate.kind == FeedKind.BOTTLE) {
            return when {
                candidate.start > now -> FeedProblem.InTheFuture
                candidate.amount != null && candidate.amount.value <= 0 -> FeedProblem.NoAmount
                else -> null
            }
        }
        // Minutes are optional once the side is known, because the side matters most.
        fun isEmpty(feed: Feed) = feed.total(now).isZero && feed.lastSide == null
        if (!candidate.isRunning && isEmpty(candidate) && !(old != null && old.kind == candidate.kind && isEmpty(old))) return FeedProblem.NoSideOrMinutes
        val sameTimes = old != null && old.kind == candidate.kind && old.start == candidate.start &&
            old.left == candidate.left && old.right == candidate.right
        if (candidate.isRunning || sameTimes) return null
        if (candidate.start > now || (candidate.end ?: candidate.start) > now) return FeedProblem.InTheFuture
        return others.filter { it.id != candidate.id }.sortedBy { it.start }.firstOrNull { overlap(candidate, it) }?.let(FeedProblem::Overlaps)
    }

    /**
     * True if two breast feeds share time. Compared by clock minute, because typed feeds have no
     * seconds, so feeds that only touch are fine. A moment never overlaps.
     */
    fun overlap(a: Feed, b: Feed): Boolean = !a.isMoment && !b.isMoment && sharesTime(a, b)

    /** The same, except that a breast feed with no minutes can fall inside another. */
    fun sharesTime(a: Feed, b: Feed): Boolean =
        a.kind == FeedKind.BREAST && b.kind == FeedKind.BREAST && minute(a.start) < endMinute(b) && minute(b.start) < endMinute(a)

    private fun minute(at: Instant) = at.truncatedTo(ChronoUnit.MINUTES)

    private fun endMinute(feed: Feed) = if (feed.isRunning) Instant.MAX else minute(feed.end ?: feed.start)

    /** Makes a breast feed from typed minutes. Without any, only the side is known. */
    fun typed(id: String, start: Instant, zone: ZoneId, left: Duration, right: Duration, lastSide: Side?, now: Instant) = Feed(
        id = id,
        kind = FeedKind.BREAST,
        start = start,
        zone = zone,
        end = start + left + right,
        left = left,
        right = right,
        lastSide = lastSide(left, right, lastSide),
        source = FeedSource.TYPED,
        createdAt = now,
        timeRecorded = !(left + right).isZero,
    )

    /** Changes a finished feed's times. The end moves by the same amount, which keeps any pauses. */
    fun retimed(feed: Feed, start: Instant, left: Duration, right: Duration, lastSide: Side?): Feed {
        val before = feed.left + feed.right
        val after = left + right
        val paused = feed.end?.let { Duration.between(feed.start, it) - before }?.coerceAtLeast(Duration.ZERO) ?: Duration.ZERO
        val unchanged = start == feed.start && after == before
        return feed.copy(
            start = start,
            end = when {
                unchanged -> feed.end
                // The minutes were taken out, so only the start is known.
                after.isZero && !before.isZero -> start
                else -> start + after + paused
            },
            left = left,
            right = right,
            lastSide = lastSide(left, right, lastSide),
            // An old import with no side has zeros that nobody measured, so giving it a side can't make them real.
            timeRecorded = if (after.isZero && before.isZero) !feed.hasNoMinutes else !after.isZero,
        )
    }

    /** With minutes on one side only, that side was last, whatever else was chosen. */
    fun lastSide(left: Duration, right: Duration, chosen: Side?): Side? = when {
        !left.isZero && right.isZero -> Side.LEFT
        left.isZero && !right.isZero -> Side.RIGHT
        else -> chosen
    }
}

/** Groups feeds that start less than [apart] after the first of their group, oldest first. */
fun List<Feed>.startingTogether(apart: Duration): List<List<Feed>> {
    val groups = mutableListOf<MutableList<Feed>>()
    for (feed in sortedBy { it.start }) {
        val group = groups.lastOrNull()
        if (group != null && Duration.between(group.first().start, feed.start) < apart) group += feed else groups += mutableListOf(feed)
    }
    return groups
}

/** One line of the last sides on Home. */
sealed interface SideRow {
    val feed: Feed

    /** [length] is null when only the side was recorded. */
    data class Known(override val feed: Feed, val side: Side, val length: Duration?) : SideRow

    /** Both sides were used, but not in a known order. */
    data class OrderNotRecorded(override val feed: Feed) : SideRow

    data class SideNotRecorded(override val feed: Feed) : SideRow
}

object LastSides {
    /** The last [count] sides, the one that ended last first. A running feed hasn't ended, so it leads. Each side appears once per feed, however often it was switched. */
    fun of(feeds: List<Feed>, count: Int, now: Instant): List<SideRow> {
        val newest = feeds.filter { it.kind == FeedKind.BREAST }.sortedWith(compareByDescending<Feed> { ended(it, now) }.thenByDescending { it.start })
        val rows = mutableListOf<SideRow>()
        if (newest.isNotEmpty() && sides(newest.first(), now).isEmpty()) rows += SideRow.SideNotRecorded(newest.first())
        var found = 0
        for (feed in newest) {
            for (row in sides(feed, now)) {
                if (found >= count) return rows
                rows += row
                found += if (row is SideRow.OrderNotRecorded) 2 else 1
            }
        }
        return rows
    }

    /** Some imported feeds have minutes but no end, and one with only a side is over as it starts. */
    private fun ended(feed: Feed, now: Instant): Instant = if (feed.isRunning) Instant.MAX else feed.end ?: feed.start.plus(feed.total(now))

    /** The sides of one feed, last used first. Empty when no side was recorded. */
    fun sides(feed: Feed, now: Instant): List<SideRow> {
        fun row(side: Side) = SideRow.Known(feed, side, feed.time(side, now).takeUnless { feed.hasNoMinutes })
        val used = Side.entries.filter { !feed.time(it, now).isZero }
        val last = feed.currentSide ?: feed.lastSide
        return when {
            last != null -> listOf(row(last)) + used.filter { it != last }.map(::row)
            used.size == 2 -> listOf(SideRow.OrderNotRecorded(feed))
            else -> used.map(::row)
        }
    }
}
