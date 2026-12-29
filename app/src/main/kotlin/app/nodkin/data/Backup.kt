package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.SleepRules
import app.nodkin.core.sleep.SleepType
import java.io.File
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything the app knows, as readable JSON. Add fields with defaults so old backups still open,
 * and raise [FORMAT] only when an older app could no longer read the file safely.
 */
@Serializable
data class BackupFile(
    val app: String,
    val format: Int,
    val exportedAt: String,
    val baby: BackupBaby? = null,
    val clockFormat: String? = null,
    val sleeps: List<BackupSleep>,
) {
    companion object {
        const val APP = "nodkin"
        const val FORMAT = 1
    }
}

@Serializable
data class BackupBaby(
    val name: String,
    val birthDate: String,
    val dueDate: String? = null,
    val bornBefore37Weeks: Boolean = false,
    val usualWake: String? = null,
    val usualBedtime: String? = null,
)

@Serializable
data class BackupSleep(
    val id: String,
    val start: String,
    val startZone: String,
    val end: String? = null,
    val endZone: String? = null,
    val type: String,
    val place: String? = null,
    val mood: String? = null,
    val notes: String = "",
    val created: String,
    val updated: String,
)

/** A backup that has been fully checked and is safe to restore. */
data class CheckedBackup(
    val exportedAt: Instant,
    val baby: Baby?,
    val clockFormat: ClockFormat?,
    val sleeps: List<SleepEntity>,
)

sealed interface BackupCheck {
    data class Good(val backup: CheckedBackup) : BackupCheck
    data object NotABackup : BackupCheck
    data object FromNewerVersion : BackupCheck
    data object Damaged : BackupCheck
}

class BackupRepository(
    private val db: NodkinDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
    /** Holds what was here before the last restore, so a restore can be undone. */
    private val undoFile: File,
    private val onChanged: suspend () -> Unit,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun export(): String {
        val (baby, sleeps) = db.withTransaction { db.baby().get() to db.sleeps().all() }
        val file = BackupFile(
            app = BackupFile.APP,
            format = BackupFile.FORMAT,
            exportedAt = clock.instant().toString(),
            baby = baby?.let {
                BackupBaby(it.name, it.birthDate, it.dueDate, it.bornBefore37Weeks, it.usualWake, it.usualBedtime)
            },
            clockFormat = settings.clockFormat.first().name,
            sleeps = sleeps.map { it.toBackup() },
        )
        return json.encodeToString(BackupFile.serializer(), file)
    }

    /** Reads a backup without changing anything. */
    fun check(text: String): BackupCheck {
        val file = try {
            json.decodeFromString(BackupFile.serializer(), text.removePrefix("\uFEFF"))
        } catch (_: SerializationException) {
            return BackupCheck.NotABackup
        } catch (_: IllegalArgumentException) {
            return BackupCheck.NotABackup
        }
        if (file.app != BackupFile.APP) return BackupCheck.NotABackup
        if (file.format > BackupFile.FORMAT) return BackupCheck.FromNewerVersion
        return try {
            val sleeps = file.sleeps.map { it.toEntity() }
            if (!consistent(sleeps)) return BackupCheck.Damaged
            BackupCheck.Good(
                CheckedBackup(
                    exportedAt = Instant.parse(file.exportedAt),
                    baby = file.baby?.let {
                        BabyEntity(1, it.name, it.birthDate, it.dueDate, it.bornBefore37Weeks, it.usualWake, it.usualBedtime, 0).toModel()
                    },
                    clockFormat = ClockFormat.entries.firstOrNull { it.name == file.clockFormat },
                    sleeps = sleeps,
                ),
            )
        } catch (_: DateTimeException) {
            BackupCheck.Damaged
        } catch (_: IllegalArgumentException) {
            BackupCheck.Damaged
        }
    }

    /** Replaces everything with [backup], after saving what is here now so it can be undone. */
    suspend fun restore(backup: CheckedBackup) {
        if (db.baby().get() == null && db.sleeps().all().isEmpty()) {
            undoFile.delete()
        } else {
            val temporary = File(undoFile.path + ".new")
            temporary.writeText(export())
            check(temporary.renameTo(undoFile)) { "Could not save the undo copy" }
        }
        replaceAll(backup)
    }

    fun canUndoRestore(): Boolean = undoFile.exists()

    suspend fun undoRestore(): Boolean {
        val before = (check(undoFile.readText()) as? BackupCheck.Good)?.backup ?: return false
        replaceAll(before)
        undoFile.delete()
        return true
    }

    suspend fun deleteEverything() {
        db.withTransaction {
            db.sleeps().deleteAll()
            db.baby().delete()
        }
        undoFile.delete()
        settings.clear()
        onChanged()
    }

    private suspend fun replaceAll(backup: CheckedBackup) {
        db.withTransaction {
            db.sleeps().deleteAll()
            db.baby().delete()
            backup.baby?.let { db.baby().put(it.toEntity(clock.instant())) }
            db.sleeps().putAll(backup.sleeps)
        }
        backup.clockFormat?.let { settings.setClockFormat(it) }
        onChanged()
    }

    private fun consistent(rows: List<SleepEntity>): Boolean {
        if (rows.distinctBy { it.id }.size != rows.size) return false
        if (rows.any { it.endMs != null && it.endMs <= it.startMs }) return false
        // Sorted by start, so any overlap shows up between neighbors. This also allows only one
        // running sleep, and only as the latest.
        return rows.sortedBy { it.startMs }.map { it.toModel() }.zipWithNext().none { (a, b) -> SleepRules.overlap(a, b) }
    }
}

private fun SleepEntity.toBackup() = BackupSleep(
    id = id,
    start = Instant.ofEpochMilli(startMs).toString(),
    startZone = startZone,
    end = endMs?.let { Instant.ofEpochMilli(it).toString() },
    endZone = endZone,
    type = type.name,
    place = place?.name,
    mood = mood?.name,
    notes = notes,
    created = Instant.ofEpochMilli(createdMs).toString(),
    updated = Instant.ofEpochMilli(updatedMs).toString(),
)

/** Throws if any value makes no sense, which [BackupRepository.check] reports as damage. */
private fun BackupSleep.toEntity() = SleepEntity(
    id = id.also { require(it.isNotBlank()) },
    startMs = Instant.parse(start).toEpochMilli(),
    startZone = ZoneId.of(startZone).id,
    endMs = end?.let { Instant.parse(it).toEpochMilli() },
    endZone = endZone?.let { ZoneId.of(it).id },
    type = SleepType.valueOf(type),
    place = place?.let(Place::valueOf),
    mood = mood?.let(Mood::valueOf),
    notes = notes,
    createdMs = Instant.parse(created).toEpochMilli(),
    updatedMs = Instant.parse(updated).toEpochMilli(),
)
