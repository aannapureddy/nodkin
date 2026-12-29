package app.nodkin.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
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
)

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
)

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
