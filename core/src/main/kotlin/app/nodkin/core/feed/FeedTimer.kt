package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Everything the feed timer can do. Each step takes a feed and returns the changed one, so the screen,
 * the notification and undo all follow the same rules.
 */
object FeedTimer {
    /** Time in one stretch before asking whether the feed is still going. */
    val ASK_AFTER: Duration = Duration.ofMinutes(60)

    /** Shorter than this beside a longer side is taken as an accidental tap. */
    val ACCIDENT: Duration = Duration.ofSeconds(10)

    fun start(id: String, side: Side, now: Instant, zone: ZoneId) =
        Feed(id, FeedKind.BREAST, start = now, zone = zone, spans = listOf(Span(side, now)))

    /** Times [side] from now: a switch, or a resume when it was paused on that side. Repeating it changes nothing. */
    fun time(feed: Feed, side: Side, now: Instant): Feed {
        val last = feed.spans.lastOrNull() ?: return feed
        if (last.side == side && last.to == null) return feed
        val stopped = pause(feed, now)
        val from = maxOf(now, stopped.spans.last().to ?: now)
        return stopped.copy(spans = stopped.spans + Span(side, from, resumed = last.side == side))
    }

    fun pause(feed: Feed, now: Instant): Feed {
        val last = feed.spans.lastOrNull() ?: return feed
        if (last.to != null) return feed
        // Guards against the phone's clock having been moved back.
        return feed.copy(spans = feed.spans.dropLast(1) + last.copy(to = maxOf(now, last.from)))
    }

    /** The spans since the last start or switch. Pausing does not begin a new stretch. */
    fun stretch(feed: Feed): List<Span> = feed.spans.drop(feed.spans.indexOfLast { !it.resumed }.coerceAtLeast(0))

    fun stretchLength(feed: Feed, now: Instant): Duration = stretch(feed).fold(Duration.ZERO) { sum, span -> sum + span.length(now) }

    /** Moves the current stretch to the other side, and keeps timing there. */
    fun wrongSide(feed: Feed): Feed {
        val moving = stretch(feed)
        return feed.copy(spans = feed.spans.dropLast(moving.size) + moving.map { it.copy(side = it.side.other) })
    }

    /**
     * Moves the start. Earlier adds time to the first side. Later takes it away, and is refused with
     * null from the first switch on.
     */
    fun changeStart(feed: Feed, start: Instant): Feed? {
        val spans = feed.spans
        val firstSwitch = spans.drop(1).firstOrNull { !it.resumed }?.from
        if (spans.isEmpty() || (firstSwitch != null && start >= firstSwitch)) return null
        // What was timed and paused before the new start is gone.
        val kept = spans.dropWhile { it.to != null && it.to <= start }
        val first = kept.firstOrNull() ?: return null
        val from = if (kept.size == spans.size || first.from < start) start else first.from
        return feed.copy(start = start, spans = listOf(first.copy(from = from, resumed = false)) + kept.drop(1))
    }

    /** Time in this stretch since the parent last said it was still going. */
    private fun unconfirmed(feed: Feed, now: Instant): Duration {
        val since = feed.confirmedAt ?: Instant.MIN
        return stretch(feed).fold(Duration.ZERO) { sum, span ->
            sum + if (span.from >= since) span.length(now) else Duration.between(since, span.to ?: now).coerceAtLeast(Duration.ZERO)
        }
    }

    fun isForgotten(feed: Feed, now: Instant): Boolean = feed.isRunning && unconfirmed(feed, now) >= ASK_AFTER

    /** When to ask, or null while nothing is counting. */
    fun askAt(feed: Feed, now: Instant): Instant? =
        if (!feed.isRunning || feed.isPaused) null else now + (ASK_AFTER - unconfirmed(feed, now))

    fun stillFeeding(feed: Feed, now: Instant): Feed = feed.copy(confirmedAt = now)

    /** Ends the feed now, or when it was paused. */
    fun finish(feed: Feed, now: Instant): Feed {
        val done = pause(feed, now)
        val last = done.spans.lastOrNull() ?: return feed
        val left = done.time(Side.LEFT, now)
        val right = done.time(Side.RIGHT, now)
        val dropLeft = left < ACCIDENT && left < right
        val dropRight = right < ACCIDENT && right < left
        return done.copy(
            end = last.to,
            left = if (dropLeft) Duration.ZERO else left.wholeSeconds(),
            right = if (dropRight) Duration.ZERO else right.wholeSeconds(),
            lastSide = when {
                dropLeft -> Side.RIGHT
                dropRight -> Side.LEFT
                else -> last.side
            },
            spans = emptyList(),
            confirmedAt = null,
            timeRecorded = true,
        )
    }

    /** Ends the feed with the current stretch cut to [length]. */
    fun finishAfter(feed: Feed, length: Duration, now: Instant): Feed {
        val current = stretch(feed)
        var remaining = length
        val kept = buildList {
            for (span in current) {
                if (remaining <= Duration.ZERO) break
                val used = minOf(remaining, span.length(now))
                add(span.copy(to = span.from + used))
                remaining -= used
            }
        }
        return finish(feed.copy(spans = feed.spans.dropLast(current.size) + kept), now)
    }
}

internal fun Duration.wholeSeconds(): Duration = Duration.ofSeconds(seconds)
