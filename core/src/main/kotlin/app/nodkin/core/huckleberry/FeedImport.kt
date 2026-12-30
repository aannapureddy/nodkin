package app.nodkin.core.huckleberry

import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.feed.LastSides
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.SideRow
import app.nodkin.core.huckleberry.HuckleberryFile.FileFeed
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A feed in the file that can't be imported. */
sealed interface FeedImportProblem {
    data class BadTime(val startText: String, val endText: String) : FeedImportProblem
    data class EndBeforeStart(val startText: String, val endText: String) : FeedImportProblem
    data class InTheFuture(val feed: Feed) : FeedImportProblem
}

/** What importing the file's feeds would do. */
data class FeedPreview(
    /** What will be saved, oldest first. */
    val feeds: List<Feed>,
    val duplicates: Int,
    /** In the file, but the parent already logged the same feed in Nodkin, which is kept. */
    val alreadyLogged: List<Feed>,
    /** Will be saved, though they overlap another feed in the file. */
    val overlapping: List<Feed>,
    val problems: List<FeedImportProblem>,
) {
    /** Used both sides, and the file doesn't say which was last. */
    val orderNotRecorded: Int = feeds.count { feed -> LastSides.sides(feed, feed.start).any { it is SideRow.OrderNotRecorded } }
    val noSide: Int = feeds.count { it.kind == FeedKind.BREAST && LastSides.sides(it, it.start).isEmpty() }
    val noAmount: Int = feeds.count { it.kind == FeedKind.BOTTLE && it.amount == null }
}

object FeedImport {
    /** The same bottle logged in both apps is rarely logged at the very same minute. */
    private val SAME_BOTTLE: Duration = Duration.ofMinutes(5)

    fun preview(file: HuckleberryFile, zone: ZoneId, existing: List<Feed>, now: Instant): FeedPreview {
        val problems = mutableListOf<FeedImportProblem>()
        val valid = file.feeds.mapNotNull { row -> row.toFeed(zone, now, problems::add) }.sortedWith(compareBy({ it.start }, { it.end }))
        val once = valid.distinctBy { it.copy(id = "") }

        // What was imported before is matched one to one: exact copies first, then any the parent has edited since.
        val before = existing.filter { it.source == FeedSource.IMPORTED }.toMutableList()
        fun matched(feed: Feed, same: (Feed, Feed) -> Boolean) =
            before.indexOfFirst { same(it, feed) }.takeIf { it >= 0 }?.also { before.removeAt(it) } != null
        val changed = once.filterNot { feed -> matched(feed, ::isCopy) }
        val fresh = changed.filterNot { feed -> matched(feed) { old, new -> old.kind == new.kind && minute(old.start) == minute(new.start) } }

        val logged = existing.filter { it.source != FeedSource.IMPORTED }
        val (alreadyLogged, adding) = fresh.partition { feed -> logged.any { isSame(it, feed) } }
        return FeedPreview(
            feeds = adding,
            duplicates = valid.size - fresh.size,
            alreadyLogged = alreadyLogged,
            overlapping = adding.filter { feed -> adding.any { it.id != feed.id && FeedRules.overlap(it, feed) } },
            problems = problems,
        )
    }

    private fun isCopy(old: Feed, new: Feed) = old.kind == new.kind && minute(old.start) == minute(new.start) &&
        old.left == new.left && old.right == new.right && old.amount == new.amount

    /** A baby can't have two breast feeds at once, so one that overlaps is the same feed. */
    private fun isSame(logged: Feed, fromFile: Feed): Boolean = when {
        logged.kind != fromFile.kind -> false
        logged.kind == FeedKind.BOTTLE -> Duration.between(logged.start, fromFile.start).abs() <= SAME_BOTTLE
        else -> FeedRules.sharesTime(logged, fromFile) || minute(logged.start) == minute(fromFile.start)
    }

    private fun minute(at: Instant) = at.truncatedTo(ChronoUnit.MINUTES)

    private fun FileFeed.toFeed(zone: ZoneId, now: Instant, onProblem: (FeedImportProblem) -> Unit): Feed? {
        val hasEnd = kind == FeedKind.BREAST && endText.isNotEmpty()
        val times = if (hasEnd) FileTimes.of(start, end, duration, zone) else null
        val starts = times?.first ?: start?.takeUnless { hasEnd }?.let { FileTimes.instants(it, zone).firstOrNull() }
        if (starts == null) return null.also { onProblem(FeedImportProblem.BadTime(startText, endText)) }
        val ends = times?.second
        if (ends != null && ends < starts) return null.also { onProblem(FeedImportProblem.EndBeforeStart(startText, endText)) }
        val feed = Feed(
            id = "row-$row",
            kind = kind,
            start = starts,
            zone = zone,
            end = ends,
            left = left ?: Duration.ZERO,
            right = right ?: Duration.ZERO,
            lastSide = onlySide(),
            amount = amount,
            contents = contents,
            // Anything Nodkin has no field for is kept as a note, so nothing is lost.
            notes = (listOf(notes) + extras).filter { it.isNotEmpty() }.joinToString("\n"),
            source = FeedSource.IMPORTED,
            createdAt = now,
            timeRecorded = left != null || right != null,
        )
        if ((ends ?: starts) > now) return null.also { onProblem(FeedImportProblem.InTheFuture(feed)) }
        return feed
    }

    /** The last side, when only one was used. With both, the file's order isn't reliable, so it stays unknown. */
    private fun FileFeed.onlySide(): Side? {
        val used = listOf(Side.LEFT to left, Side.RIGHT to right).filter { it.second != null }
        val timed = used.filter { it.second != Duration.ZERO }
        return (timed.ifEmpty { used }).singleOrNull()?.first
    }
}
