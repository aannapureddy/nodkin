package app.nodkin.core.report

import app.nodkin.core.sleep.Sleep
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Sleeps as a spreadsheet. For moving everything to another phone, use the backup instead. */
object SleepCsv {
    private val Time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val Columns = listOf("Type", "Start", "End", "Minutes", "Start zone", "End zone", "Place", "Mood", "Notes")

    /** Oldest first. Each time is in the zone it was recorded in. A running sleep has no end. */
    fun write(sleeps: List<Sleep>, now: Instant): String = buildString {
        row(Columns)
        for (sleep in sleeps.sortedBy { it.start }) {
            val end = sleep.end
            row(
                listOf(
                    sleep.type.name.words(),
                    local(sleep.start, sleep.startZone),
                    end?.let { local(it, sleep.endZone ?: sleep.startZone) }.orEmpty(),
                    if (end == null) "" else sleep.clockLength(now).toMinutes().toString(),
                    sleep.startZone.id,
                    if (end == null) "" else (sleep.endZone ?: sleep.startZone).id,
                    sleep.place?.name?.words().orEmpty(),
                    sleep.mood?.name?.words().orEmpty(),
                    sleep.notes,
                ),
            )
        }
    }

    private fun local(at: Instant, zone: ZoneId) = Time.format(at.atZone(zone))

    /** IN_ARMS becomes "In arms". */
    private fun String.words() = lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)

    private fun StringBuilder.row(cells: List<String>) {
        cells.joinTo(this, ",") { "\"${it.replace("\"", "\"\"")}\"" }
        append("\r\n")
    }
}
