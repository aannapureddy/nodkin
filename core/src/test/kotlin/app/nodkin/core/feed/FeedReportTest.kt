package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedReportTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2026, 12, 8)
    private val now = at("2026-12-08T15:00")

    private fun at(text: String, zone: ZoneId = this.zone): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()
    private fun min(minutes: Long): Duration = Duration.ofMinutes(minutes)
    private fun breast(start: String, left: Long, right: Long, zone: ZoneId = this.zone) =
        FeedRules.typed(start, at(start, zone), zone, min(left), min(right), Side.LEFT, now)

    private fun bottle(start: String, amount: Amount?) = Feed(start, FeedKind.BOTTLE, at(start), zone, amount = amount)
    private fun days(vararg feeds: Feed, unit: VolumeUnit = VolumeUnit.ML) = FeedReport.days(feeds.toList(), today, 7, unit, now)

    @Test
    fun `seven days, oldest first, with nothing on days without feeds`() {
        val days = days(breast("2026-12-07T09:00", 12, 8), breast("2026-12-07T13:00", 5, 0), breast("2026-12-01T13:00", 5, 0))
        assertEquals((2..8).map { LocalDate.of(2026, 12, it) }, days.map { it.date })
        assertEquals(FeedDay(LocalDate.of(2026, 12, 7), 2, min(17), min(8), null, 0), days[5])
        assertEquals(0, days.sumOf { it.feeds } - 2)
    }

    @Test
    fun `17 - mixed units are added up in the chosen one`() {
        val feeds = arrayOf(bottle("2026-12-07T09:00", Amount(3.0, VolumeUnit.OZ)), bottle("2026-12-07T12:00", Amount(60.0, VolumeUnit.ML)))
        assertEquals(Amount(149.0, VolumeUnit.ML), days(*feeds)[5].bottle)
        assertEquals(Amount(5.0, VolumeUnit.OZ), days(*feeds, unit = VolumeUnit.OZ)[5].bottle)
    }

    @Test
    fun `18 - a feed across midnight counts on the day it started`() {
        val days = days(breast("2026-12-07T23:50", 25, 0))
        assertEquals(listOf(1, 0), days.takeLast(2).map { it.feeds })
        assertEquals(min(25), days[5].left)
    }

    @Test
    fun `a feed logged in another time zone keeps its own day`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals("still December 6 in California", listOf(0, 1), days(breast("2026-12-07T09:00", 5, 0, tokyo)).slice(4..5).map { it.feeds })
    }

    @Test
    fun `a missing amount is counted, never taken as zero`() {
        val blank = bottle("2026-12-07T09:00", null)
        assertEquals(null to 1, days(blank)[5].let { it.bottle to it.bottlesWithoutAmount })
        val both = days(blank, bottle("2026-12-07T12:00", Amount(60.0, VolumeUnit.ML)))[5]
        assertEquals(Triple(2, Amount(60.0, VolumeUnit.ML), 1), Triple(both.feeds, both.bottle, both.bottlesWithoutAmount))
    }

    @Test
    fun `a feed with only a side counts as a feed and adds no minutes`() {
        val sideOnly = FeedRules.typed("s", at("2026-12-07T09:00"), zone, min(0), min(0), Side.RIGHT, now)
        val day = days(sideOnly, breast("2026-12-07T12:00", 5, 0))[5]
        assertEquals(listOf<Any?>(2, min(5), min(0), 1), listOf(day.feeds, day.left, day.right, day.feedsWithoutMinutes))
        val running = FeedTimer.start("r", Side.RIGHT, now, zone)
        assertEquals(0, days(running).last().feedsWithoutMinutes)
    }

    @Test
    fun `a running feed counts so far`() {
        val running = FeedTimer.start("r", Side.RIGHT, at("2026-12-08T14:50"), zone)
        assertEquals(1 to min(10), days(running).last().let { it.feeds to it.right })
    }
}
