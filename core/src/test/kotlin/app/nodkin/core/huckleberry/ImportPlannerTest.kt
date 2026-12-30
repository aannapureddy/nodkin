package app.nodkin.core.huckleberry

import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPlannerTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = at("2030-05-04T08:00")
    private val text = checkNotNull(javaClass.getResource("/invented-huckleberry.csv")).readText()
    private val header = text.lines().first()

    private fun at(time: String): Instant = LocalDateTime.parse(time).atZone(zone).toInstant()

    private fun file(vararg rows: String) = checkNotNull(HuckleberryFile.read((listOf(header) + rows).joinToString("\n")))

    private fun preview(file: HuckleberryFile, existing: List<Sleep> = emptyList(), choices: ImportChoices = ImportChoices()) =
        ImportPlanner.preview(file, zone, existing, now, choices)

    private fun saved(start: String, end: String?) = Sleep("mine-$start", at(start), zone, end?.let(::at), end?.let { zone })

    @Test
    fun `the invented file previews as expected`() {
        val preview = preview(checkNotNull(HuckleberryFile.read(text)))
        assertEquals(13, preview.rowCount)
        assertEquals(mapOf("Diaper" to 1, "Feed" to 1, "Potty" to 1, "Pump" to 1), preview.skipped)
        assertEquals(listOf("2030-05-02T15:30", "2030-05-02T22:30", "2030-05-03T10:00", "2030-05-03T13:00").map(::at), preview.sleeps.map { it.start })
        assertEquals(3 to 1, preview.naps to preview.nights)
        assertEquals(
            listOf("BadTime", "EndNotAfterStart", "Inside"),
            preview.problems.map { it::class.simpleName },
        )
        assertEquals(1, preview.overlaps.size)
        assertEquals(0, preview.duplicates)
    }

    @Test
    fun `imported sleeps are labelled by the usual bedtime`() {
        val file = file("Sleep,2030-05-01 19:05,2030-05-01 23:05,04:00,,,,", "Sleep,2030-05-01 18:00,2030-05-01 18:50,00:50,,,,")
        val sleeps = ImportPlanner.preview(file, zone, emptyList(), now, usualBedtime = LocalTime.of(19, 30)).sleeps
        assertEquals(listOf(SleepType.NAP, SleepType.NIGHT), sleeps.sortedBy { it.start }.map { it.type })
        assertEquals(listOf(SleepType.NAP, SleepType.NAP), preview(file).sleeps.map { it.type })
    }

    @Test
    fun `places, moods and notes are kept`() {
        val sleeps = preview(checkNotNull(HuckleberryFile.read(text))).sleeps
        val last = sleeps.last()
        assertEquals(Place.CRIB to Mood.HAPPY, last.place to last.mood)
        assertEquals("Invented, with a \"quote\"\nand a second line", last.notes)
        assertEquals("Upset\nBassinet", sleeps[1].notes)
        assertEquals(SleepType.NIGHT, sleeps[1].type)
    }

    @Test
    fun `columns are matched by name, with a byte order mark and Windows line ends`() {
        val moved = "﻿Duration,End,Type,Start\r\n01:00,2030-05-01 10:00,Sleep,2030-05-01 09:00\r\n"
        val sleep = preview(checkNotNull(HuckleberryFile.read(moved))).sleeps.single()
        assertEquals(at("2030-05-01T09:00") to at("2030-05-01T10:00"), sleep.start to sleep.end)
    }

    @Test
    fun `other files are refused`() {
        for (other in listOf("", "hello", "Date,Amount\n1,2", "{\"app\":\"nodkin\"}", "\"unclosed", ",,,\n,,,")) {
            assertNull(other, HuckleberryFile.read(other))
        }
        assertNotNull(HuckleberryFile.read(header))
    }

    @Test
    fun `importing again finds only duplicates`() {
        val file = checkNotNull(HuckleberryFile.read(text))
        val first = preview(file)
        val again = preview(file, existing = first.sleeps)
        assertTrue(again.sleeps.isEmpty())
        // The shorter half of the partial overlap was left out the first time, so it is listed again.
        assertEquals(first.sleeps.size, again.duplicates)
        assertEquals(1, again.clashes.size)
    }

    @Test
    fun `the parent chooses between partly overlapping sleeps`() {
        val file = file("Sleep,2030-05-01 09:00,2030-05-01 10:00,01:00", "Sleep,2030-05-01 09:30,2030-05-01 11:00,01:30")
        val usual = preview(file)
        assertEquals(at("2030-05-01T09:30"), usual.sleeps.single().start)
        val key = usual.overlaps.single().key
        val other = preview(file, choices = ImportChoices(overlaps = mapOf(key to false)))
        assertEquals(at("2030-05-01T09:00"), other.sleeps.single().start)
    }

    @Test
    fun `sleeps already in Nodkin win unless the parent says otherwise`() {
        val mine = saved("2030-05-01T09:05", "2030-05-01T10:10")
        val file = file("Sleep,2030-05-01 09:00,2030-05-01 10:00,01:00", "Sleep,2030-05-01 12:00,2030-05-01 13:00,01:00")
        val usual = preview(file, listOf(mine))
        assertEquals(listOf(at("2030-05-01T12:00")), usual.sleeps.map { it.start })
        assertTrue(usual.replaces.isEmpty())
        val key = usual.clashes.single().key
        val replaced = preview(file, listOf(mine), ImportChoices(useFile = setOf(key)))
        assertEquals(2, replaced.sleeps.size)
        assertEquals(listOf(mine), replaced.replaces)
    }

    @Test
    fun `a running sleep is never replaced`() {
        val running = saved("2030-05-03T16:00", null)
        val file = file("Sleep,2030-05-03 16:05,2030-05-03 17:00,00:55")
        val clash = preview(file, listOf(running)).clashes.single()
        val forced = preview(file, listOf(running), ImportChoices(useFile = setOf(clash.key)))
        assertTrue(forced.sleeps.isEmpty() && forced.replaces.isEmpty())
    }

    @Test
    fun `a timer's seconds don't make touching or equal sleeps clash`() {
        val mine = Sleep("mine", at("2030-05-01T08:00").plusSeconds(20), zone, at("2030-05-01T09:00").plusSeconds(40), zone)
        val file = file("Sleep,2030-05-01 08:00,2030-05-01 09:00,01:00", "Sleep,2030-05-01 09:00,2030-05-01 10:00,01:00")
        val preview = preview(file, listOf(mine))
        assertEquals(1, preview.duplicates)
        assertTrue(preview.clashes.isEmpty())
        assertEquals(mine.end, preview.sleeps.single().start)
    }

    @Test
    fun `impossible and future times are listed, not imported`() {
        val preview = preview(
            file(
                "Sleep,2030-02-30 09:00,2030-03-01 10:00,01:00",
                "Sleep,yesterday,2030-03-01 10:00,",
                "Sleep,2030-05-01 10:00,2030-05-01 10:00,00:00",
                "Sleep,2030-05-04 07:30,2030-05-04 09:30,02:00",
                // Clocks jumped from 2 to 3 AM.
                "Sleep,2030-03-10 02:30,2030-03-10 04:00,01:30",
            ),
        )
        assertTrue(preview.sleeps.isEmpty())
        assertEquals(
            listOf("BadTime", "BadTime", "EndNotAfterStart", "BadTime", "InTheFuture"),
            preview.problems.map { it::class.simpleName },
        )
    }

    @Test
    fun `duration settles times repeated when the clocks go back`() {
        // 1:30 AM happened twice on November 3.
        val night = Instant.parse("2030-11-05T00:00:00Z")
        fun length(duration: String): Duration {
            val sleep = ImportPlanner.preview(file("Sleep,2030-11-03 00:30,2030-11-03 01:30,$duration"), zone, emptyList(), night).sleeps.single()
            return sleep.length(night)
        }
        assertEquals(Duration.ofHours(1), length("01:00"))
        assertEquals(Duration.ofHours(2), length("02:00"))
        assertEquals(Duration.ofHours(2), length("02:01"))
    }

    @Test
    fun `another time zone moves every sleep`() {
        val file = file("Sleep,2030-05-01 09:00,2030-05-01 10:00,01:00")
        val eastern = ImportPlanner.preview(file, ZoneId.of("America/New_York"), emptyList(), now).sleeps.single()
        assertEquals(at("2030-05-01T06:00"), eastern.start)
        assertEquals(SleepType.NAP, eastern.type)
    }
}
