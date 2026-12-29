package app.nodkin.ui.feed

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.data.FeedChange
import app.nodkin.data.FeedSettings
import app.nodkin.data.StartChange
import app.nodkin.nodkin
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.launch

/** What the feed buttons do. */
class FeedViewModel(app: Application) : AndroidViewModel(app) {
    private val nodkin = app.nodkin
    private val feeds = app.nodkin.feeds

    fun start(side: Side, onStarted: () -> Unit) {
        viewModelScope.launch {
            feeds.start(side)
            onStarted()
        }
    }

    fun time(id: String, side: Side) {
        viewModelScope.launch { feeds.time(id, side) }
    }

    fun pause(id: String) {
        viewModelScope.launch { feeds.pause(id) }
    }

    fun wrongSide(id: String, onMoved: (FeedChange) -> Unit) {
        viewModelScope.launch { feeds.wrongSide(id)?.let(onMoved) }
    }

    fun changeStart(id: String, start: Instant, onResult: (StartChange) -> Unit) {
        viewModelScope.launch { onResult(feeds.changeStart(id, start)) }
    }

    fun stillFeeding(id: String) {
        viewModelScope.launch { feeds.stillFeeding(id) }
    }

    /** Ends the feed, or calls [onAsk] first if it has probably been forgotten. */
    fun finish(feed: Feed, onAsk: () -> Unit, onSaved: (FeedChange) -> Unit) {
        if (FeedTimer.isForgotten(feed, Instant.now())) return onAsk()
        finishAnyway(feed.id, onSaved)
    }

    fun finishAnyway(id: String, onSaved: (FeedChange) -> Unit) {
        viewModelScope.launch { feeds.finish(id)?.let(onSaved) }
    }

    fun finishAfter(id: String, length: Duration, onSaved: (FeedChange) -> Unit) {
        viewModelScope.launch { feeds.finishAfter(id, length)?.let(onSaved) }
    }

    fun discard(id: String) {
        viewModelScope.launch { feeds.delete(id) }
    }

    fun putBack(feed: Feed, onTooLate: () -> Unit) {
        viewModelScope.launch { if (!feeds.putBack(feed)) onTooLate() }
    }

    fun setSettings(settings: FeedSettings) {
        viewModelScope.launch {
            nodkin.settings.setFeeds(settings)
            nodkin.refreshFeeds()
        }
    }
}
