package app.nodkin.core.huckleberry

import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** A Huckleberry export, read but not yet tied to a time zone. */
class HuckleberryFile private constructor(
    val rowCount: Int,
    val sleeps: List<FileSleep>,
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

    companion object {
        private val Time = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

        /** Null when [text] is not a Huckleberry export. */
        fun read(text: String): HuckleberryFile? {
            val rows = Csv.rows(text)
            val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
            if (!header.containsAll(listOf("type", "start", "end", "duration"))) return null
            val sleeps = mutableListOf<FileSleep>()
            val skipped = sortedMapOf<String, Int>()
            rows.drop(1).forEachIndexed { index, cells ->
                fun cell(name: String) = cells.getOrNull(header.indexOf(name))?.trim().orEmpty()
                val type = cell("type")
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
                } else {
                    skipped.merge(type, 1, Int::plus)
                }
            }
            return HuckleberryFile(rows.size - 1, sleeps, skipped)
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
