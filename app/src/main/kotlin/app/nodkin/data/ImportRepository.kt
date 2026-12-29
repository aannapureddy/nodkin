package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.huckleberry.HuckleberryFile
import app.nodkin.core.huckleberry.ImportChoices
import app.nodkin.core.huckleberry.ImportPlanner
import app.nodkin.core.huckleberry.ImportPreview
import app.nodkin.core.sleep.SleepRules
import java.time.Clock
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class ImportRepository(
    private val db: NodkinDatabase,
    private val clock: Clock,
    private val onChanged: suspend () -> Unit,
) {
    /** The latest import that can still be undone. */
    val latest: Flow<ImportEntity?> = db.imports().watchLatest()

    suspend fun preview(file: HuckleberryFile, zone: ZoneId, choices: ImportChoices): ImportPreview =
        ImportPlanner.preview(file, zone, db.sleeps().all().map { it.toModel() }, clock.instant(), choices)

    /**
     * Saves everything in [preview], or nothing. Returns false if sleeps changed since the preview
     * was made, so it no longer fits.
     */
    suspend fun save(preview: ImportPreview): Boolean {
        val saved = db.withTransaction {
            val existing = db.sleeps().all()
            val replacing = preview.replaces.map { it.id }.toSet()
            val replaced = existing.filter { it.id in replacing }
            val staying = existing.filter { it.id !in replacing }.map { it.toModel() }
            val fits = replaced.map { it.toModel() } == preview.replaces.sortedBy { it.start } &&
                preview.sleeps.none { new -> staying.any { SleepRules.overlap(it, new) } }
            if (!fits || preview.sleeps.isEmpty()) return@withTransaction false

            val import = ImportEntity(UUID.randomUUID().toString(), clock.millis(), preview.sleeps.size, ReplacedSleeps.write(replaced))
            replaced.forEach { db.sleeps().delete(it.id) }
            db.sleeps().putAll(preview.sleeps.map { it.copy(id = UUID.randomUUID().toString(), importId = import.id).toEntity() })
            db.imports().putAll(listOf(import))
            true
        }
        if (saved) onChanged()
        return saved
    }

    /** Removes what an import added and puts back what it replaced. */
    suspend fun undo(id: String) {
        db.withTransaction {
            val import = db.imports().byId(id) ?: return@withTransaction
            db.sleeps().deleteImported(id)
            val staying = db.sleeps().all().map { it.toModel() }
            // Something logged since may now be in the way. It wins, because it is newer.
            val back = ReplacedSleeps.read(import.replaced).filter { old -> staying.none { SleepRules.overlap(it, old.toModel()) } }
            db.sleeps().putAll(back)
            db.imports().delete(id)
        }
        onChanged()
    }
}
