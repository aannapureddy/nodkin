package app.nodkin.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.sleep.Sleep
import app.nodkin.ui.timer.latestBefore
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TimeTextTest {
    private val res = ApplicationProvider.getApplicationContext<Application>().resources
    private val la = ZoneId.of("America/Los_Angeles")
    private val hours12 = TimeText(res, false, Locale.US, la)
    private val hours24 = TimeText(res, true, Locale.US, la)
    private val tenPastTwelve = Instant.parse("2030-05-01T19:10:00Z")

    // Some versions of the time zone data put a narrow space before AM and PM.
    private fun String.plainSpaces() = replace(' ', ' ')

    private fun range(words: TimeText, minutesBefore: Long) =
        words.range(tenPastTwelve.minusSeconds(minutesBefore * 60), tenPastTwelve).plainSpaces()

    @Test
    fun `ranges say AM or PM once unless they differ`() {
        assertEquals("12:05 to 12:10 PM", range(hours12, 5))
        assertEquals("11:40 AM to 12:10 PM", range(hours12, 30))
        assertEquals("11:40 to 12:10", range(hours24, 30))
    }

    @Test
    fun `a sleep recorded elsewhere is shown in the phone's zone`() {
        val sleep = Sleep("a", tenPastTwelve.minusSeconds(1800), la, tenPastTwelve, la, createdAt = tenPastTwelve)
        val newYork = TimeText(res, false, Locale.US, ZoneId.of("America/New_York"))
        assertEquals("2:40 to 3:10 PM", newYork.span(sleep).plainSpaces())
    }

    @Test
    fun `picking a time means the last time the clock showed it`() {
        val now = Instant.parse("2030-05-01T07:10:00Z") // 12:10 AM in Los Angeles
        assertEquals(Instant.parse("2030-05-01T07:05:00Z"), latestBefore(now, LocalTime.of(0, 5), la))
        assertEquals(Instant.parse("2030-05-01T06:50:00Z"), latestBefore(now, LocalTime.of(23, 50), la))
    }

    @Test
    fun `lengths are short on screen and full for screen readers`() {
        assertEquals("0 min", hours12.length(Duration.ofSeconds(59)))
        assertEquals("42 min", hours12.length(Duration.ofMinutes(42)))
        assertEquals("1 h", hours12.length(Duration.ofMinutes(60)))
        assertEquals("1 h 15 min", hours12.length(Duration.ofMinutes(75)))
        assertEquals("1 hour 15 minutes", hours12.spokenLength(Duration.ofMinutes(75)))
        assertEquals("1 minute", hours12.spokenLength(Duration.ofMinutes(1)))
        assertEquals("2 hours", hours12.spokenLength(Duration.ofMinutes(120)))
    }

    @Test
    fun `the stopwatch adds hours when needed`() {
        assertEquals("0:05", hours12.stopwatch(Duration.ofSeconds(5)))
        assertEquals("34:12", hours12.stopwatch(Duration.ofSeconds(34 * 60 + 12)))
        assertEquals("1:04:12", hours12.stopwatch(Duration.ofSeconds(64 * 60 + 12)))
        assertEquals("25:00:00", hours12.stopwatch(Duration.ofHours(25)))
    }
}
