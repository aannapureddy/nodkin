package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.alert.QuietHours
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.SleepRules
import app.nodkin.core.sleep.SleepType
import java.io.File
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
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
    val manualWindow: Int? = null,
    val alerts: BackupAlerts? = null,
    val imports: List<BackupImport> = emptyList(),
    val predictions: List<BackupPrediction> = emptyList(),
    val feeds: List<BackupFeed> = emptyList(),
    val feedSettings: BackupFeedSettings? = null,
) {
    companion object {
        const val APP = "nodkin"

        /** The newest format this version reads. */
        const val FORMAT = 5

        /** A feed can have no minutes. Before a waking could be marked as added by hand. */
        const val WITHOUT_MINUTES = 4

        /** A sleep can count as something else in estimates. Before feeds could have no minutes. */
        const val TWO_LABELS = 3

        /** Feeds, all with minutes. Before a sleep could count as something else in estimates. */
        const val WITH_FEEDS = 2

        /** Before feeds. Still written when there are none, so older versions can open the file. */
        const val WITHOUT_FEEDS = 1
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
    val upForDay: Boolean = false,
    val importId: String? = null,
    val clockType: String? = null,
    val wakingAdded: Boolean = false,
)

@Serializable
data class BackupAlerts(
    val on: Boolean = true,
    val leadMinutes: Int = 15,
    val quietFrom: String? = null,
    val quietTo: String? = null,
    val bedtimeOn: Boolean = true,
    val bedtimeLeadMinutes: Int = 30,
)

@Serializable
data class BackupImport(val id: String, val at: String, val count: Int, val replaced: List<BackupSleep> = emptyList(), val feeds: Int = 0)

@Serializable
data class BackupPrediction(
    val sleepId: String,
    val woke: String,
    val made: String,
    val predicted: String,
    val ageOnly: String? = null,
    val actual: String? = null,
    val periods: Int = 0,
    val medianMinutes: Double? = null,
    val afterShortNap: Boolean = false,
    val manual: Boolean = false,
    val alerted: String? = null,
    val marginMinutes: Long? = null,
    val morning: String? = null,
)

@Serializable
data class BackupFeed(
    val id: String,
    val kind: String,
    val start: String,
    val zone: String,
    val end: String? = null,
    val leftSeconds: Long = 0,
    val rightSeconds: Long = 0,
    val lastSide: String? = null,
    val amount: Double? = null,
    val unit: String? = null,
    val contents: String? = null,
    val notes: String = "",
    val source: String,
    val created: String,
    val updated: String,
    val importId: String? = null,
    val running: List<SavedSpan> = emptyList(),
    val confirmed: String? = null,
    /** False when only the side is known. The minutes stay 0, not null, or older versions couldn't even read the format number. */
    val timeRecorded: Boolean = true,
)

@Serializable
data class BackupFeedSettings(val onHome: Boolean = true, val unit: String? = null, val ask: Boolean = true)

/** A backup that has been fully checked and is safe to restore. */
data class CheckedBackup(
    val exportedAt: Instant,
    val baby: Baby?,
    val clockFormat: ClockFormat?,
    val manualWindow: Int?,
    val alerts: AlertSettings?,
    val sleeps: List<SleepEntity>,
    val imports: List<ImportEntity>,
    val predictions: List<PredictionEntity>,
    val feeds: List<FeedEntity>,
    val feedSettings: FeedSettings?,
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
        val manualWindow = settings.manualWindow.first()
        val clockFormat = settings.clockFormat.first()
        val alerts = settings.alerts.first()
        val feedSettings = settings.feeds.first()
        return db.withTransaction {
            json.encodeToString(BackupFile.serializer(), snapshot(clockFormat, manualWindow, alerts, feedSettings))
        }
    }

    private suspend fun snapshot(
        clockFormat: ClockFormat,
        manualWindow: Int?,
        alerts: AlertSettings,
        feedSettings: FeedSettings,
    ): BackupFile {
        val baby = db.baby().get()
        val feeds = db.feeds().all().map { it.toModel().toBackup() }
        val sleeps = db.sleeps().all().map { it.toBackup() }
        val imports = db.imports().all().map { it.toBackup() }
        return BackupFile(
            app = BackupFile.APP,
            format = when {
                (sleeps + imports.flatMap { it.replaced }).any { it.wakingAdded } -> BackupFile.FORMAT
                feeds.any { !it.timeRecorded } -> BackupFile.WITHOUT_MINUTES
                (sleeps + imports.flatMap { it.replaced }).any { it.clockType != null } -> BackupFile.TWO_LABELS
                feeds.isEmpty() -> BackupFile.WITHOUT_FEEDS
                else -> BackupFile.WITH_FEEDS
            },
            exportedAt = clock.instant().toString(),
            baby = baby?.let {
                BackupBaby(it.name, it.birthDate, it.dueDate, it.bornBefore37Weeks, it.usualWake, it.usualBedtime)
            },
            clockFormat = clockFormat.name,
            sleeps = sleeps,
            manualWindow = manualWindow,
            alerts = BackupAlerts(
                alerts.on, alerts.lead.toMinutes().toInt(), alerts.quiet?.from?.toString(), alerts.quiet?.to?.toString(),
                alerts.bedtimeOn, alerts.bedtimeLead.toMinutes().toInt(),
            ),
            imports = imports,
            predictions = db.predictions().all().map { it.toBackup() },
            feeds = feeds,
            feedSettings = BackupFeedSettings(feedSettings.onHome, feedSettings.unit?.name, feedSettings.ask),
        )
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
            val feeds = file.feeds.map { it.toModel() }
            if (!consistent(sleeps) || !consistentFeeds(feeds)) return BackupCheck.Damaged
            BackupCheck.Good(
                CheckedBackup(
                    exportedAt = Instant.parse(file.exportedAt),
                    baby = file.baby?.let {
                        BabyEntity(1, it.name, it.birthDate, it.dueDate, it.bornBefore37Weeks, it.usualWake, it.usualBedtime, 0).toModel()
                    },
                    clockFormat = ClockFormat.entries.firstOrNull { it.name == file.clockFormat },
                    manualWindow = file.manualWindow?.also { require(it in ManualWindowMinutes) },
                    alerts = file.alerts?.toModel(),
                    sleeps = sleeps,
                    imports = file.imports.map { it.toEntity() },
                    predictions = file.predictions.map { it.toEntity() }.distinctBy { it.sleepId },
                    feeds = feeds.map { it.toEntity() },
                    feedSettings = file.feedSettings?.let { FeedSettings(it.onHome, it.unit?.let(VolumeUnit::valueOf), it.ask) },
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
        if (db.baby().get() == null && db.sleeps().all().isEmpty() && db.feeds().all().isEmpty()) {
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
            clearTables()
        }
        undoFile.delete()
        settings.clear()
        onChanged()
    }

    private suspend fun replaceAll(backup: CheckedBackup) {
        db.withTransaction {
            clearTables()
            backup.baby?.let { db.baby().put(it.toEntity(clock.instant())) }
            db.sleeps().putAll(backup.sleeps)
            db.imports().putAll(backup.imports)
            db.predictions().putAll(backup.predictions)
            db.feeds().putAll(backup.feeds)
        }
        settings.setManualWindow(backup.manualWindow)
        backup.alerts?.let { settings.setAlerts(it) }
        backup.feedSettings?.let { settings.setFeeds(it) }
        backup.clockFormat?.let { settings.setClockFormat(it) }
        onChanged()
    }

    private suspend fun clearTables() {
        db.sleeps().deleteAll()
        db.baby().delete()
        db.imports().deleteAll()
        db.predictions().deleteAll()
        db.feeds().deleteAll()
    }

    private fun consistent(rows: List<SleepEntity>): Boolean {
        if (rows.distinctBy { it.id }.size != rows.size) return false
        if (rows.any { it.endMs != null && it.endMs <= it.startMs }) return false
        // Sorted by start, so any overlap shows up between neighbors. This also allows only one
        // running sleep, and only as the latest.
        return rows.sortedBy { it.startMs }.map { it.toModel() }.zipWithNext().none { (a, b) -> SleepRules.overlap(a, b) }
    }
}

/** Overlaps are allowed, because imported feeds may overlap. */
private fun consistentFeeds(feeds: List<Feed>): Boolean =
    feeds.distinctBy { it.id }.size == feeds.size && feeds.count { it.isRunning } <= 1 && feeds.all(::consistent)

private fun consistent(feed: Feed): Boolean {
    val end = feed.end
    val amount = feed.amount
    return !feed.left.isNegative && !feed.right.isNegative &&
        (end == null || end >= feed.start) &&
        (amount == null || (amount.value > 0 && amount.value.isFinite())) &&
        // Only the span being timed may be open.
        feed.spans.dropLast(1).none { it.to == null } &&
        feed.spans.none { span -> span.to?.let { it < span.from } ?: false }
}

private fun text(ms: Long): String = Instant.ofEpochMilli(ms).toString()

private fun ms(text: String): Long = Instant.parse(text).toEpochMilli()

internal fun SleepEntity.toBackup() = BackupSleep(
    id = id,
    start = text(startMs),
    startZone = startZone,
    end = endMs?.let { text(it) },
    endZone = endZone,
    type = type.name,
    place = place?.name,
    mood = mood?.name,
    notes = notes,
    created = text(createdMs),
    updated = text(updatedMs),
    upForDay = upForDay,
    importId = importId,
    clockType = clockType?.name,
    wakingAdded = wakingAdded,
)

/** Throws if any value makes no sense, which [BackupRepository.check] reports as damage. */
internal fun BackupSleep.toEntity() = SleepEntity(
    id = id.also { require(it.isNotBlank()) },
    startMs = ms(start),
    startZone = ZoneId.of(startZone).id,
    endMs = end?.let { ms(it) },
    endZone = endZone?.let { ZoneId.of(it).id },
    type = SleepType.valueOf(type),
    place = place?.let(Place::valueOf),
    mood = mood?.let(Mood::valueOf),
    notes = notes,
    createdMs = ms(created),
    updatedMs = ms(updated),
    upForDay = upForDay,
    importId = importId,
    clockType = clockType?.let(SleepType::valueOf),
    wakingAdded = wakingAdded,
)

/** Writes and reads the sleeps an import replaced. */
internal object ReplacedSleeps {
    private val list = ListSerializer(BackupSleep.serializer())

    fun write(sleeps: List<SleepEntity>): String = Json.encodeToString(list, sleeps.map { it.toBackup() })

    fun read(text: String): List<SleepEntity> = Json.decodeFromString(list, text).map { it.toEntity() }
}

private fun BackupAlerts.toModel(): AlertSettings {
    require(leadMinutes in 0..120 && bedtimeLeadMinutes in 0..120)
    val quiet = if (quietFrom != null && quietTo != null) QuietHours(LocalTime.parse(quietFrom), LocalTime.parse(quietTo)) else null
    return AlertSettings(on, Duration.ofMinutes(leadMinutes.toLong()), quiet, bedtimeOn, Duration.ofMinutes(bedtimeLeadMinutes.toLong()))
}

private fun Feed.toBackup() = BackupFeed(
    id = id,
    kind = kind.name,
    start = start.toString(),
    zone = zone.id,
    end = end?.toString(),
    leftSeconds = left.seconds,
    rightSeconds = right.seconds,
    lastSide = lastSide?.name,
    amount = amount?.value,
    unit = amount?.unit?.name,
    contents = contents?.name,
    notes = notes,
    source = source.name,
    created = createdAt.toString(),
    updated = updatedAt.toString(),
    importId = importId,
    running = spans.map { it.toSaved() },
    confirmed = confirmedAt?.toString(),
    timeRecorded = timeRecorded,
)

/** Throws if any value makes no sense, which [BackupRepository.check] reports as damage. */
private fun BackupFeed.toModel(): Feed {
    require(id.isNotBlank() && (amount == null) == (unit == null))
    return Feed(
        id = id,
        kind = FeedKind.valueOf(kind),
        start = Instant.parse(start),
        zone = ZoneId.of(zone),
        end = end?.let(Instant::parse),
        left = Duration.ofSeconds(leftSeconds),
        right = Duration.ofSeconds(rightSeconds),
        lastSide = lastSide?.let(Side::valueOf),
        amount = if (amount != null && unit != null) Amount(amount, VolumeUnit.valueOf(unit)) else null,
        contents = contents?.let(Contents::valueOf),
        notes = notes,
        source = FeedSource.valueOf(source),
        createdAt = Instant.parse(created),
        updatedAt = Instant.parse(updated),
        importId = importId,
        spans = running.map { it.toModel() },
        confirmedAt = confirmed?.let(Instant::parse),
        timeRecorded = timeRecorded || leftSeconds > 0 || rightSeconds > 0 || running.isNotEmpty(),
    )
}

private fun ImportEntity.toBackup() =
    BackupImport(id, text(atMs), count, ReplacedSleeps.read(replaced).map { it.toBackup() }, feedCount)

private fun BackupImport.toEntity() =
    ImportEntity(id, ms(at), count, ReplacedSleeps.write(replaced.map { it.toEntity() }), feeds)

private fun PredictionEntity.toBackup() = BackupPrediction(
    sleepId = sleepId,
    woke = text(wokeMs),
    made = text(madeMs),
    predicted = text(predictedMs),
    ageOnly = ageOnlyMs?.let(::text),
    actual = actualMs?.let(::text),
    periods = periods,
    medianMinutes = medianMinutes,
    afterShortNap = afterShortNap,
    manual = manual,
    alerted = alertedMs?.let(::text),
    marginMinutes = marginMinutes,
    morning = morning,
)

private fun BackupPrediction.toEntity() = PredictionEntity(
    sleepId = sleepId,
    wokeMs = ms(woke),
    madeMs = ms(made),
    predictedMs = ms(predicted),
    ageOnlyMs = ageOnly?.let(::ms),
    actualMs = actual?.let(::ms),
    periods = periods,
    medianMinutes = medianMinutes,
    afterShortNap = afterShortNap,
    manual = manual,
    alertedMs = alerted?.let(::ms),
    marginMinutes = marginMinutes?.also { require(it in ShownMarginMinutes) },
    morning = morning?.let { LocalDate.parse(it).toString() },
)
