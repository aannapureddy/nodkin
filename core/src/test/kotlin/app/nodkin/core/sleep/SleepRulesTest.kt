package app.nodkin.core.sleep

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepRulesTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = at("18:00")

    private fun at(time: String): Instant = LocalDateTime.parse("2030-05-01T$time").atZone(zone).toInstant()

    private fun sleep(id: String, start: String, end: String?) =
        Sleep(id, at(start), zone, end?.let(::at), end?.let { zone }, createdAt = at("00:00"))

    @Test
    fun `a sleep on its own is fine`() {
        assertNull(SleepRules.check(sleep("a", "10:00", "11:00"), emptyList(), now))
    }

    @Test
    fun `the end must be after the start`() {
        assertEquals(SleepProblem.EndNotAfterStart, SleepRules.check(sleep("a", "11:00", "10:00"), emptyList(), now))
        assertEquals(SleepProblem.EndNotAfterStart, SleepRules.check(sleep("a", "10:00", "10:00"), emptyList(), now))
    }

    @Test
    fun `times can't be in the future`() {
        assertEquals(SleepProblem.InTheFuture, SleepRules.check(sleep("a", "18:01", null), emptyList(), now))
        assertEquals(SleepProblem.InTheFuture, SleepRules.check(sleep("a", "17:00", "18:01"), emptyList(), now))
    }

    @Test
    fun `only one sleep can run`() {
        val running = sleep("a", "17:00", null)
        assertEquals(
            SleepProblem.AnotherIsRunning(running),
            SleepRules.check(sleep("b", "17:30", null), listOf(running), now),
        )
    }

    @Test
    fun `sleeps that touch do not overlap`() {
        val others = listOf(sleep("a", "10:00", "11:00"), sleep("c", "12:00", "13:00"))
        assertNull(SleepRules.check(sleep("b", "11:00", "12:00"), others, now))
    }

    @Test
    fun `times in the same clock minute are joined, not rejected`() {
        val others = listOf(sleep("a", "10:00", "11:00:12"), sleep("c", "12:00:00", "13:00"))
        val joined = SleepRules.joinSameMinute(sleep("b", "11:00", "12:00:40"), others)
        assertEquals(at("11:00:12"), joined.start)
        assertEquals(at("12:00"), joined.end)
        assertNull(SleepRules.check(joined, others, now))
    }

    @Test
    fun `a real overlap is not hidden by joining`() {
        val others = listOf(sleep("a", "10:00", "11:01"))
        val candidate = sleep("b", "11:00", "12:00")
        assertEquals(candidate, SleepRules.joinSameMinute(candidate, others))
    }

    @Test
    fun `editing a sleep does not clash with its old version`() {
        assertNull(SleepRules.check(sleep("a", "10:05", "11:00"), listOf(sleep("a", "10:00", "11:00")), now))
    }

    @Test
    fun `an overlapping start suggests starting when the other ends`() {
        val other = sleep("a", "10:00", "11:00")
        assertEquals(
            SleepProblem.Overlaps(other, sleep("b", "11:00", "12:00")),
            SleepRules.check(sleep("b", "10:30", "12:00"), listOf(other), now),
        )
    }

    @Test
    fun `an overlapping end suggests ending when the other starts`() {
        val other = sleep("a", "10:00", "11:00")
        assertEquals(
            SleepProblem.Overlaps(other, sleep("b", "09:00", "10:00")),
            SleepRules.check(sleep("b", "09:00", "10:30"), listOf(other), now),
        )
    }

    @Test
    fun `one sleep inside another has no automatic fix`() {
        val outer = sleep("a", "10:00", "12:00")
        val inner = sleep("b", "10:30", "11:00")
        assertEquals(SleepProblem.Overlaps(outer, null), SleepRules.check(inner, listOf(outer), now))
        assertEquals(SleepProblem.Overlaps(inner, null), SleepRules.check(outer, listOf(inner), now))
    }

    @Test
    fun `no fix is offered if it would hit a third sleep`() {
        val others = listOf(sleep("a", "10:00", "11:00"), sleep("c", "11:30", "12:30"))
        assertEquals(
            SleepProblem.Overlaps(others[0], null),
            SleepRules.check(sleep("b", "10:30", "12:00"), others, now),
        )
    }

    @Test
    fun `a past nap can't run into the one happening now`() {
        val running = sleep("a", "17:00", null)
        assertEquals(
            SleepProblem.Overlaps(running, sleep("b", "16:00", "17:00")),
            SleepRules.check(sleep("b", "16:00", "17:30"), listOf(running), now),
        )
    }

    @Test
    fun `moving a running nap's start back into an earlier nap is caught`() {
        val other = sleep("a", "10:00", "11:00")
        assertEquals(
            SleepProblem.Overlaps(other, sleep("b", "11:00", null)),
            SleepRules.check(sleep("b", "10:50", null), listOf(other), now),
        )
    }
}
