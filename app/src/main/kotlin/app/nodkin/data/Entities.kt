package app.nodkin.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.io.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Times are UTC milliseconds, each with the time zone it was recorded in. */
@Entity(tableName = "sleep", indices = [Index("startMs"), Index("endMs")])
data class SleepEntity(
    @PrimaryKey val id: String,
    val startMs: Long,
    val startZone: String,
    val endMs: Long?,
    val endZone: String?,
    val type: SleepType,
    val place: Place?,
    val mood: Mood?,
    val notes: String,
    val createdMs: Long,
    val updatedMs: Long,
    @ColumnInfo(defaultValue = "0") val upForDay: Boolean = false,
    @ColumnInfo(index = true) val importId: String? = null,
    /** What estimates count this as, when that differs from [type]. */
    val clockType: SleepType? = null,
    @ColumnInfo(defaultValue = "0") val wakingAdded: Boolean = false,
)

/** One finished import, kept so it can be undone. */
@Entity(tableName = "import")
data class ImportEntity(
    @PrimaryKey val id: String,
    val atMs: Long,
    val count: Int,
    /** Sleeps the parent chose to replace, as JSON, to put back on undo. */
    val replaced: String,
    /** [count] is only the sleeps. */
    @ColumnInfo(defaultValue = "0") val feedCount: Int = 0,
)

/**
 * The last estimate made after each waking, for Reports. Written while the baby is awake, so it
 * stays as the parent saw it once the next sleep starts.
 */
@Entity(tableName = "prediction")
data class PredictionEntity(
    /** The sleep the baby woke from. */
    @PrimaryKey val sleepId: String,
    val wokeMs: Long,
    val madeMs: Long,
    val predictedMs: Long,
    /** Null when there is no typical window for the age. */
    val ageOnlyMs: Long?,
    val actualMs: Long?,
    val periods: Int,
    val medianMinutes: Double?,
    val afterShortNap: Boolean,
    val manual: Boolean,
    /** When the parent was alerted about this waking, if they were. */
    val alertedMs: Long?,
    /** How far either side the range went. Null before 0.13.0, when it was always 15 minutes. */
    val marginMinutes: Long? = null,
    /** The date of the morning wake-up that range was settled at. */
    val morning: String? = null,
)

/** There is one baby, so there is one row. */
@Entity(tableName = "baby")
data class BabyEntity(
    @PrimaryKey val id: Int = 1,
    val name: String,
    val birthDate: String,
    val dueDate: String?,
    val bornBefore37Weeks: Boolean,
    val usualWake: String?,
    val usualBedtime: String?,
    val updatedMs: Long,
)

data class Baby(
    val name: String,
    val birthDate: LocalDate,
    val dueDate: LocalDate? = null,
    val bornBefore37Weeks: Boolean = false,
    val usualWake: LocalTime? = null,
    val usualBedtime: LocalTime? = null,
) : Serializable

fun SleepEntity.toModel() = Sleep(
    id = id,
    start = Instant.ofEpochMilli(startMs),
    startZone = ZoneId.of(startZone),
    end = endMs?.let(Instant::ofEpochMilli),
    endZone = endZone?.let(ZoneId::of),
    type = type,
    place = place,
    mood = mood,
    notes = notes,
    createdAt = Instant.ofEpochMilli(createdMs),
    updatedAt = Instant.ofEpochMilli(updatedMs),
    upForDay = upForDay,
    importId = importId,
    clockType = clockType,
    wakingAdded = wakingAdded,
)

fun Sleep.toEntity() = SleepEntity(
    id = id,
    startMs = start.toEpochMilli(),
    startZone = startZone.id,
    endMs = end?.toEpochMilli(),
    endZone = endZone?.id,
    type = type,
    place = place,
    mood = mood,
    notes = notes,
    createdMs = createdAt.toEpochMilli(),
    updatedMs = updatedAt.toEpochMilli(),
    upForDay = upForDay,
    importId = importId,
    clockType = clockType,
    wakingAdded = wakingAdded,
)

fun Baby.facts() = BabyFacts(birthDate, dueDate, bornBefore37Weeks, usualBedtime)

fun BabyEntity.toModel() = Baby(
    name = name,
    birthDate = LocalDate.parse(birthDate),
    dueDate = dueDate?.let(LocalDate::parse),
    bornBefore37Weeks = bornBefore37Weeks,
    usualWake = usualWake?.let(LocalTime::parse),
    usualBedtime = usualBedtime?.let(LocalTime::parse),
)

fun Baby.toEntity(now: Instant) = BabyEntity(
    name = name,
    birthDate = birthDate.toString(),
    dueDate = dueDate?.toString(),
    bornBefore37Weeks = bornBefore37Weeks,
    usualWake = usualWake?.toString(),
    usualBedtime = usualBedtime?.toString(),
    updatedMs = now.toEpochMilli(),
)
