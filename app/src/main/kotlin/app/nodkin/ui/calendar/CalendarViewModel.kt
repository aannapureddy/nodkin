package app.nodkin.ui.calendar

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import app.nodkin.core.feed.Feed
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.Sleep
import app.nodkin.nodkin
import kotlinx.coroutines.flow.Flow

class CalendarViewModel(app: Application) : AndroidViewModel(app) {
    private val sleeps = app.nodkin.sleeps
    private val feeds = app.nodkin.feeds

    /** Every sleep touching the days from [first] to [last]. */
    fun sleeps(first: Day, last: Day): Flow<List<Sleep>> = sleeps.between(first.start, last.end)

    fun feeds(day: Day): Flow<List<Feed>> = feeds.between(day.start, day.end)
}
