package app.nodkin.core.alert

import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.Predictor
import app.nodkin.core.sleep.Sleep
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertPlannerTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2030, 6, 20)

    private fun at(time: String): Instant = today.atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private fun outlook(woke: String, months: Long = 0) = Predictor(BabyFacts(today.minusWeeks(10).minusMonths(months)))
        .outlook(listOf(Sleep("a", at(woke).minus(Duration.ofHours(1)), zone, at(woke), zone)))

    private fun plan(
        now: String,
        outlook: Outlook = outlook("10:00"),
        settings: AlertSettings = AlertSettings(),
        alerted: Boolean = false,
    ) = AlertPlanner.plan(outlook, settings, at(now), zone, alerted)

    @Test
    fun `at 10 weeks, waking at 10 alerts at 11`() {
        assertEquals(AlertPlan.At(at("11:00")), plan("10:00"))
    }

    @Test
    fun `the lead time moves the alert`() {
        assertEquals(AlertPlan.At(at("10:45")), plan("10:00", settings = AlertSettings(lead = Duration.ofMinutes(30))))
        assertEquals(AlertPlan.At(at("11:15")), plan("10:00", settings = AlertSettings(lead = Duration.ZERO)))
    }

    @Test
    fun `a missed alert is given once, unless the nap time has passed too`() {
        assertEquals(AlertPlan.Now, plan("11:00"))
        assertEquals(AlertPlan.Now, plan("11:14"))
        assertEquals(AlertPlan.None, plan("11:05", alerted = true))
        assertEquals(AlertPlan.None, plan("11:15"))
        assertEquals(AlertPlan.None, plan("13:00"))
    }

    @Test
    fun `a later wake time still gets its alert after an earlier one went out`() {
        assertEquals(AlertPlan.At(at("11:20")), plan("11:05", outlook("10:20"), alerted = true))
    }

    @Test
    fun `no alert when off, asleep or at night`() {
        assertEquals(AlertPlan.None, plan("10:00", settings = AlertSettings(on = false)))
        assertEquals(AlertPlan.None, plan("10:00", Outlook.Asleep))
        assertEquals(AlertPlan.None, plan("05:00", outlook("05:00")))
        assertEquals(AlertPlan.None, AlertPlanner.plan(null, AlertSettings(), at("10:00"), zone, false))
    }

    @Test
    fun `alerts in quiet hours are dropped`() {
        val quiet = AlertSettings(quiet = QuietHours(LocalTime.of(10, 30), LocalTime.of(11, 0)))
        assertEquals(AlertPlan.None, plan("09:50", outlook("09:50"), quiet)) // would ring at 10:50
        assertEquals(AlertPlan.At(at("11:00")), plan("10:00", settings = quiet))
    }

    @Test
    fun `quiet hours can cross midnight`() {
        val night = QuietHours(LocalTime.of(20, 0), LocalTime.of(6, 0))
        for (time in listOf("20:00", "23:59", "00:00", "05:59")) assertTrue(time, LocalTime.parse(time) in night)
        for (time in listOf("06:00", "12:00", "19:59")) assertFalse(time, LocalTime.parse(time) in night)
    }
}
