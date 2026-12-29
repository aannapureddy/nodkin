package app.nodkin.core.huckleberry

import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** A Huckleberry export, read but not yet tied to a time zone. */
class HuckleberryFile private constructor(
    val rowCount: Int,
    val sleeps: List<FileSleep>,
    val feeds: List<FileFeed>,
    /** How many rows of each other type were left out. */
    val skipped: Map<String, Int>,
) {
    data class FileSleep(
        val row: Int,
        val startText: String,
        val endText: String,
        val start: LocalDateTime?,
        val end: LocalDateTime?,
        val duration: Duration?,
        val place: String,
        val endCondition: String,
        val extras: List<String>,
        val notes: String,
    )

    data class FileFeed(
        val row: Int,
        val kind: FeedKind,
        val startText: String,
        val endText: String,
        val start: LocalDateTime?,
        /** The file gives bottles no end. */
        val end: LocalDateTime?,
        val duration: Duration?,
        /** Null when the side isn't mentioned, which differs from being there with no minutes. */
        val left: Duration?,
        val right: Duration?,
        val amount: Amount?,
        val contents: Contents?,
        /** What Nodkin has no field for. */
        val extras: List<String>,
        val notes: String,
    )

    companion object {
        private val Time = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

        /** Null when [text] is not a Huckleberry export. */
        fun read(text: String): HuckleberryFile? {
            val rows = Csv.rows(text)
            val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
            if (!header.containsAll(listOf("type", "start", "end", "duration"))) return null
            val sleeps = mutableListOf<FileSleep>()
            val feeds = mutableListOf<FileFeed>()
            val skipped = sortedMapOf<String, Int>()
            rows.drop(1).forEachIndexed { index, cells ->
                fun cell(name: String) = cells.getOrNull(header.indexOf(name))?.trim().orEmpty()
                val type = cell("type")
                val kind = when (cell("start location").lowercase()) {
                    "breast" -> FeedKind.BREAST
                    "bottle" -> FeedKind.BOTTLE
                    else -> null
                }
                if (type.equals("Sleep", ignoreCase = true)) {
                    sleeps += FileSleep(
                        row = index,
                        startText = cell("start"),
                        endText = cell("end"),
                        start = time(cell("start")),
                        end = time(cell("end")),
                        duration = duration(cell("duration")),
                        place = cell("start location"),
                        endCondition = cell("end condition"),
                        extras = listOf(cell("start condition")).filter { it.isNotEmpty() },
                        notes = cell("notes"),
                    )
                } else if (type.equals("Feed", ignoreCase = true) && kind != null) {
                    feeds += feed(index, kind, ::cell)
                } else {
                    skipped.merge(type, 1, Int::plus)
                }
            }
            return HuckleberryFile(rows.size - 1, sleeps, feeds, skipped)
        }

        /** A breast feed has "00:08R" in one or both conditions. A bottle has what was in it, then "3oz". */
        private fun feed(row: Int, kind: FeedKind, cell: (String) -> String): FileFeed {
            val conditions = listOf(cell("start condition"), cell("end condition")).filter { it.isNotEmpty() }
            val sides = conditions.associateWith(::side)
            val amounts = conditions.associateWith(::amount)
            fun total(side: Side) = sides.values.filterNotNull().filter { it.first == side }.map { it.second }
                .takeIf { it.isNotEmpty() }?.fold(Duration.ZERO, Duration::plus)
            val breast = kind == FeedKind.BREAST
            return FileFeed(
                row = row,
                kind = kind,
                startText = cell("start"),
                endText = cell("end"),
                start = time(cell("start")),
                end = time(cell("end")),
                duration = duration(cell("duration")),
                left = if (breast) total(Side.LEFT) else null,
                right = if (breast) total(Side.RIGHT) else null,
                amount = if (breast) null else amounts.values.firstNotNullOfOrNull { it }?.takeIf { it.value > 0 },
                contents = if (breast) null else conditions.firstNotNullOfOrNull { ContentNames[it.lowercase()] },
                extras = conditions.filter { if (breast) sides[it] == null else amounts[it] == null && it.lowercase() !in ContentNames },
                notes = cell("notes"),
            )
        }

        private val ContentNames = mapOf("breast milk" to Contents.BREAST_MILK, "formula" to Contents.FORMULA)

        private fun side(text: String): Pair<Side, Duration>? {
            val (hours, minutes, side) = Regex("""(\d{1,3}):(\d{2})([LR])""").matchEntire(text)?.destructured ?: return null
            return (if (side == "L") Side.LEFT else Side.RIGHT) to Duration.ofMinutes(hours.toLong() * 60 + minutes.toLong())
        }

        private fun amount(text: String): Amount? {
            val (value, unit) = Regex("""(\d{1,5}(?:\.\d+)?) ?(ml|oz)""", RegexOption.IGNORE_CASE).matchEntire(text)?.destructured ?: return null
            return Amount(value.toDouble(), if (unit.equals("ml", ignoreCase = true)) VolumeUnit.ML else VolumeUnit.OZ)
        }

        private fun time(text: String): LocalDateTime? = try {
            LocalDateTime.parse(text, Time)
        } catch (_: DateTimeParseException) {
            null
        }

        private fun duration(text: String): Duration? {
            val (hours, minutes) = Regex("""(\d{1,3}):(\d{2})""").matchEntire(text)?.destructured ?: return null
            return Duration.ofMinutes(hours.toLong() * 60 + minutes.toLong())
        }
    }
}
