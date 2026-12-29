package app.nodkin.core.huckleberry

import app.nodkin.core.huckleberry.HuckleberryFile.FileSleep
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepRules
import app.nodkin.core.sleep.SleepType
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A sleep in the file that can't be imported. */
sealed interface ImportProblem {
    /** The time is missing, unreadable, or skipped by a clock change. */
    data class BadTime(val startText: String, val endText: String) : ImportProblem
    data class EndNotAfterStart(val startText: String, val endText: String) : ImportProblem
    data class InTheFuture(val sleep: Sleep) : ImportProblem

    /** [inner] lies inside [outer], so only [outer] is imported. */
    data class Inside(val inner: Sleep, val outer: Sleep) : ImportProblem
}

/** Two sleeps in the file partly overlap. Only one can be kept. */
data class FileOverlap(val key: Int, val first: Sleep, val second: Sleep, val keepsSecond: Boolean)

/** A sleep in the file overlaps ones already in Nodkin. */
data class Clash(val key: Int, val fromFile: Sleep, val existing: List<Sleep>, val usesFile: Boolean) {
    /** A running sleep is never replaced. */
    val canUseFile: Boolean get() = existing.none { it.isRunning }
}

/** The parent's answers, by the key of each overlap or clash. */
data class ImportChoices(
    /** Overlap key to whether the second sleep is kept. */
    val overlaps: Map<Int, Boolean> = emptyMap(),
    /** Clashes where the file's sleep replaces what is in Nodkin. */
    val useFile: Set<Int> = emptySet(),
)

/** Everything the parent should see before anything is saved. */
data class ImportPreview(
    val zone: ZoneId,
    val rowCount: Int,
    /** What will be saved, oldest first. */
    val sleeps: List<Sleep>,
    /** Existing sleeps that will be replaced. */
    val replaces: List<Sleep>,
    val skipped: Map<String, Int>,
    val duplicates: Int,
    val problems: List<ImportProblem>,
    val overlaps: List<FileOverlap>,
    val clashes: List<Clash>,
) {
    val naps: Int get() = sleeps.count { it.type == SleepType.NAP }
    val nights: Int get() = sleeps.count { it.type == SleepType.NIGHT }
}

object ImportPlanner {
    fun preview(
        file: HuckleberryFile,
        zone: ZoneId,
        existing: List<Sleep>,
        now: Instant,
        choices: ImportChoices = ImportChoices(),
    ): ImportPreview {
        val problems = mutableListOf<ImportProblem>()
        val valid = file.sleeps.mapNotNull { row ->
            val times = row.times(zone)
            when {
                times == null -> null.also { problems += ImportProblem.BadTime(row.startText, row.endText) }
                times.second <= times.first ->
                    null.also { problems += ImportProblem.EndNotAfterStart(row.startText, row.endText) }
                else -> row.row to row.toSleep(times.first, times.second, zone, now)
            }
        }.filter { (_, sleep) ->
            val ended = sleep.end ?: now
            (ended <= now).also { if (!it) problems += ImportProblem.InTheFuture(sleep) }
        }.sortedWith(compareBy({ it.second.start }, { it.second.end }))

        // The same sleep twice in the file, or already saved, is a duplicate.
        val saved = existing.map { it.span() }.toSet()
        val (repeats, fresh) = valid.distinctBy { it.second.span() }.partition { it.second.span() in saved }
        val duplicates = repeats.size + valid.size - valid.distinctBy { it.second.span() }.size

        val outer = fresh.filter { (row, sleep) ->
            val around = valid.firstOrNull { (otherRow, other) ->
                otherRow != row && other.span() != sleep.span() && other.contains(sleep)
            }
            if (around != null) problems += ImportProblem.Inside(sleep, around.second)
            around == null
        }

        val dropped = mutableSetOf<Int>()
        val overlaps = mutableListOf<FileOverlap>()
        for (i in outer.indices) {
            for (j in i + 1 until outer.size) {
                val (firstRow, first) = outer[i]
                val (secondRow, second) = outer[j]
                if (firstRow in dropped || secondRow in dropped || !SleepRules.overlap(first, second)) continue
                val keepsSecond = choices.overlaps[firstRow] ?: (second.clockLength(now) > first.clockLength(now))
                overlaps += FileOverlap(firstRow, first, second, keepsSecond)
                dropped += if (keepsSecond) firstRow else secondRow
            }
        }

        val clashes = mutableListOf<Clash>()
        val adding = mutableListOf<Sleep>()
        val replaces = mutableListOf<Sleep>()
        for ((row, sleep) in outer.filter { it.first !in dropped }) {
            // Nodkin's timer keeps seconds and the file doesn't, so touching sleeps may seem to overlap.
            val fitted = SleepRules.joinSameMinute(sleep, existing)
            val hits = existing.filter { SleepRules.overlap(it, fitted) }
            if (hits.isEmpty()) {
                adding += fitted
                continue
            }
            val clash = Clash(row, sleep, hits, usesFile = row in choices.useFile && hits.none { it.isRunning })
            clashes += clash
            if (clash.usesFile) {
                adding += fitted
                replaces += hits
            }
        }
        return ImportPreview(
            zone, file.rowCount, adding, replaces.distinctBy { it.id }, file.skipped, duplicates, problems, overlaps, clashes,
        )
    }

    /** Start and end to the minute, which is all the file records. */
    private fun Sleep.span() = start.truncatedTo(ChronoUnit.MINUTES) to end?.truncatedTo(ChronoUnit.MINUTES)

    private fun Sleep.contains(other: Sleep): Boolean {
        val myEnd = end ?: return false
        val otherEnd = other.end ?: return false
        return start <= other.start && otherEnd <= myEnd
    }

    private fun FileSleep.times(zone: ZoneId): Pair<Instant, Instant>? {
        val starts = start?.instants(zone).orEmpty()
        val ends = end?.instants(zone).orEmpty()
        val options = starts.flatMap { from -> ends.map { to -> from to to } }
        if (options.size <= 1) return options.firstOrNull()
        // A time that happened twice, as the clocks went back. The logged duration says which was meant.
        val logged = duration
        return options.filter { it.second > it.first }.minByOrNull { (from, to) ->
            if (logged == null) 0L else Duration.between(from, to).minus(logged).abs().toMinutes()
        } ?: options.first()
    }

    /** One moment normally, two when the clocks went back over it, none when they skipped it. */
    private fun LocalDateTime.instants(zone: ZoneId): List<Instant> =
        zone.rules.getValidOffsets(this).map { toInstant(it) }

    private fun FileSleep.toSleep(start: Instant, end: Instant, zone: ZoneId, now: Instant): Sleep {
        val knownPlace = Places[place.lowercase()]
        val knownMood = Moods[endCondition.lowercase()]
        // Anything Nodkin has no field for is kept as a note, so nothing is lost.
        val unknown = extras + listOfNotNull(
            place.takeIf { it.isNotEmpty() && knownPlace == null },
            endCondition.takeIf { it.isNotEmpty() && knownMood == null },
        )
        return Sleep(
            id = "row-$row",
            start = start,
            startZone = zone,
            end = end,
            endZone = zone,
            place = knownPlace,
            mood = knownMood,
            notes = (listOf(notes) + unknown).filter { it.isNotEmpty() }.joinToString("\n"),
            createdAt = now,
        )
    }

    private val Places = mapOf(
        "crib" to Place.CRIB,
        "stroller" to Place.STROLLER,
        "car" to Place.CAR,
        "in arms" to Place.IN_ARMS,
    )
    private val Moods = mapOf("happy" to Mood.HAPPY, "calm" to Mood.CALM, "fussy" to Mood.FUSSY)
}
