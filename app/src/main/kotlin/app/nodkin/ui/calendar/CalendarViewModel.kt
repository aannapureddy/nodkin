package app.nodkin.ui.calendar

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import app.nodkin.core.feed.Feed
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.DayPage
import app.nodkin.core.sleep.Sleep
import app.nodkin.nodkin
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

class CalendarViewModel(app: Application) : AndroidViewModel(app) {
    private val sleeps = app.nodkin.sleeps
    private val feeds = app.nodkin.feeds

    /** Every sleep from [first] to [last], with two days more at each end to find where the pages start and stop. */
    fun sleeps(first: LocalDate, last: LocalDate, zone: ZoneId): Flow<List<Sleep>> =
        sleeps.between(Day(first.minusDays(2), zone).start, Day(last.plusDays(2), zone).end)

    fun feeds(page: DayPage): Flow<List<Feed>> = feeds.between(page.start, page.end)
}
