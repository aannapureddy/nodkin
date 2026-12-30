package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.feed.Feed
import app.nodkin.core.huckleberry.FeedImport
import app.nodkin.core.huckleberry.FeedPreview
import app.nodkin.core.huckleberry.HuckleberryFile
import app.nodkin.core.huckleberry.ImportChoices
import app.nodkin.core.huckleberry.ImportPlanner
import app.nodkin.core.huckleberry.ImportPreview
import app.nodkin.core.sleep.SleepRules
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/** What importing a file would do. Sleeps and feeds can be imported separately. */
data class FilePreview(
    val sleeps: ImportPreview,
    val feeds: FeedPreview,
    /** The feeds in Nodkin when this was made, to notice changes before saving. */
    val loggedFeeds: Set<Pair<String, Instant>>,
)

class ImportRepository(
    private val db: NodkinDatabase,
    private val clock: Clock,
    private val onChanged: suspend () -> Unit,
) {
    /** The latest import that can still be undone. */
    val latest: Flow<ImportEntity?> = db.imports().watchLatest()

    /** During setup the [baby] isn't saved yet, so their bedtime comes from the form. */
    suspend fun preview(file: HuckleberryFile, zone: ZoneId, choices: ImportChoices, baby: Baby? = null): FilePreview = db.withTransaction {
        val now = clock.instant()
        val feeds = db.feeds().all().map { it.toModel() }
        FilePreview(
            sleeps = ImportPlanner.preview(file, zone, db.sleeps().all().map { it.toModel() }, now, choices, (baby ?: db.baby().get()?.toModel())?.usualBedtime),
            feeds = FeedImport.preview(file, zone, feeds, now),
            loggedFeeds = feeds.versions(),
        )
    }

    /**
     * Saves everything chosen in [preview], or nothing. Returns false if the records changed since the
     * preview was made, so it no longer fits. During setup the [baby] is saved with it.
     */
    suspend fun save(preview: FilePreview, withSleeps: Boolean, withFeeds: Boolean, baby: Baby? = null): Boolean {
        val sleeps = if (withSleeps) preview.sleeps.sleeps else emptyList()
        val replaces = if (withSleeps) preview.sleeps.replaces else emptyList()
        val feeds = if (withFeeds) preview.feeds.feeds else emptyList()
        val saved = db.withTransaction {
            val existing = db.sleeps().all()
            val replacing = replaces.map { it.id }.toSet()
            val replaced = existing.filter { it.id in replacing }
            val staying = existing.filter { it.id !in replacing }.map { it.toModel() }
            val sleepsFit = replaced.map { it.toModel() } == replaces.sortedBy { it.start } &&
                sleeps.none { new -> staying.any { SleepRules.overlap(it, new) } }
            val feedsFit = feeds.isEmpty() || db.feeds().all().map { it.toModel() }.versions() == preview.loggedFeeds
            if (!sleepsFit || !feedsFit || (sleeps.isEmpty() && feeds.isEmpty())) return@withTransaction false

            val import = ImportEntity(newId(), clock.millis(), sleeps.size, ReplacedSleeps.write(replaced), feeds.size)
            replaced.forEach { db.sleeps().delete(it.id) }
            db.sleeps().putAll(sleeps.map { it.copy(id = newId(), importId = import.id).toEntity() })
            db.feeds().putAll(feeds.map { it.copy(id = newId(), importId = import.id).toEntity() })
            db.imports().putAll(listOf(import))
            baby?.let { db.baby().put(it.toEntity(clock.instant())) }
            true
        }
        if (saved) onChanged()
        return saved
    }

    private fun newId() = UUID.randomUUID().toString()

    /** Changes whenever a feed is added, edited or deleted. */
    private fun List<Feed>.versions() = map { it.id to it.updatedAt }.toSet()

    /** Removes what an import added and puts back what it replaced. */
    suspend fun undo(id: String) {
        db.withTransaction {
            val import = db.imports().byId(id) ?: return@withTransaction
            db.sleeps().deleteImported(id)
            db.feeds().deleteImported(id)
            val staying = db.sleeps().all().map { it.toModel() }
            // Something logged since may now be in the way. It wins, because it is newer.
            val back = ReplacedSleeps.read(import.replaced).filter { old -> staying.none { SleepRules.overlap(it, old.toModel()) } }
            db.sleeps().putAll(back)
            db.imports().delete(id)
        }
        onChanged()
    }
}
