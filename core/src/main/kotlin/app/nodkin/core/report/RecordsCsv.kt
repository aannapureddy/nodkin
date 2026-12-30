package app.nodkin.core.report

import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.Side
import app.nodkin.core.sleep.Sleep
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Sleeps and feeds as a spreadsheet. For moving everything to another phone, use the backup instead. */
object RecordsCsv {
    private val Time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    // New columns go at the end, so a spreadsheet built on an older export still works.
    private val Columns = listOf(
        "Type", "Start", "End", "Minutes", "Start zone", "End zone", "Place", "Mood", "Notes",
        "Left minutes", "Right minutes", "Last side", "Amount", "Unit", "Contents",
    )

    /** Oldest first. Each time is in the zone it was recorded in. What is still running has no end. */
    fun write(sleeps: List<Sleep>, feeds: List<Feed>, now: Instant): String = buildString {
        row(Columns)
        val rows = sleeps.map { it.start to it.cells(now) } + feeds.map { it.start to it.cells() }
        rows.sortedBy { it.first }.forEach { row(it.second) }
    }

    private fun Sleep.cells(now: Instant): List<String> {
        val end = end
        return listOf(
            type.name.words(),
            local(start, startZone),
            end?.let { local(it, endZone ?: startZone) }.orEmpty(),
            if (end == null) "" else clockLength(now).toMinutes().toString(),
            startZone.id,
            if (end == null) "" else (endZone ?: startZone).id,
            place?.name?.words().orEmpty(),
            mood?.name?.words().orEmpty(),
            notes,
        ) + List(6) { "" }
    }

    /** Minutes are only filled in for a side that was used, so an unknown side never looks like zero. */
    private fun Feed.cells(): List<String> {
        val breast = kind == FeedKind.BREAST
        fun minutes(side: Side, length: Duration) =
            if (!isRunning && breast && !hasNoMinutes && (!length.isZero || lastSide == side)) length.toMinutes().toString() else ""
        val left = minutes(Side.LEFT, left)
        val right = minutes(Side.RIGHT, right)
        // When only the start is known, the end is left empty too.
        val known = end?.takeUnless { hasNoMinutes && isMoment }
        return listOf(
            if (breast) "Breast feed" else "Bottle",
            local(start, zone),
            known?.let { local(it, zone) }.orEmpty(),
            if (left.isEmpty() && right.isEmpty()) "" else (this.left + this.right).toMinutes().toString(),
            zone.id,
            if (known == null) "" else zone.id,
            "",
            "",
            notes,
            left,
            right,
            lastSide?.name?.words().orEmpty(),
            amount?.let { BigDecimal.valueOf(it.value).stripTrailingZeros().toPlainString() }.orEmpty(),
            amount?.unit?.name?.lowercase().orEmpty(),
            contents?.name?.words().orEmpty(),
        )
    }

    private fun local(at: Instant, zone: ZoneId) = Time.format(at.atZone(zone))

    /** IN_ARMS becomes "In arms". */
    private fun String.words() = lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)

    private fun StringBuilder.row(cells: List<String>) {
        cells.joinTo(this, ",") { "\"${it.replace("\"", "\"\"")}\"" }
        append("\r\n")
    }
}
