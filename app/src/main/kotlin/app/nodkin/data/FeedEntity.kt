package app.nodkin.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.Span
import app.nodkin.core.feed.VolumeUnit
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Entity(tableName = "feed", indices = [Index("startMs")])
data class FeedEntity(
    @PrimaryKey val id: String,
    val kind: FeedKind,
    val startMs: Long,
    val zone: String,
    val endMs: Long?,
    /** Both null when only the side is known. */
    val leftSeconds: Long?,
    val rightSeconds: Long?,
    val lastSide: Side?,
    /** In [unit], as the parent entered it. */
    val amount: Double?,
    val unit: VolumeUnit?,
    val contents: Contents?,
    val notes: String,
    val source: FeedSource,
    val createdMs: Long,
    val updatedMs: Long,
    @ColumnInfo(index = true) val importId: String?,
    /** What a running feed has timed so far, as JSON. Null once it has ended. */
    val spans: String?,
    val confirmedMs: Long?,
)

@Dao
interface FeedDao {
    @Query("SELECT * FROM feed WHERE spans IS NOT NULL LIMIT 1")
    fun watchRunning(): Flow<FeedEntity?>

    @Query("SELECT * FROM feed WHERE spans IS NOT NULL LIMIT 1")
    suspend fun running(): FeedEntity?

    /** Enough for the last three known sides, even among imported feeds that lack one. */
    @Query("SELECT * FROM feed WHERE kind = 'BREAST' ORDER BY startMs DESC LIMIT 30")
    fun watchRecentBreast(): Flow<List<FeedEntity>>

    @Query("SELECT * FROM feed WHERE kind = 'BOTTLE' ORDER BY startMs DESC LIMIT 1")
    fun watchLastBottle(): Flow<FeedEntity?>

    @Query("SELECT * FROM feed WHERE kind = 'BOTTLE' AND amount IS NOT NULL ORDER BY startMs DESC LIMIT 1")
    suspend fun lastBottleWithAmount(): FeedEntity?

    @Query("SELECT * FROM feed WHERE id = :id")
    suspend fun byId(id: String): FeedEntity?

    @Query("SELECT * FROM feed ORDER BY startMs")
    suspend fun all(): List<FeedEntity>

    /** A feed belongs to the day it started. */
    @Query("SELECT * FROM feed WHERE startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    fun watchBetween(fromMs: Long, toMs: Long): Flow<List<FeedEntity>>

    @Query("DELETE FROM feed WHERE importId = :importId")
    suspend fun deleteImported(importId: String)

    @Insert
    suspend fun putAll(feeds: List<FeedEntity>)

    @Upsert
    suspend fun put(feed: FeedEntity)

    @Query("DELETE FROM feed WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM feed")
    suspend fun deleteAll()
}

/** A [Span] as it is saved, both in the database and in backups. */
@Serializable
data class SavedSpan(val side: String, val from: String, val to: String? = null, val resumed: Boolean = false)

internal fun Span.toSaved() = SavedSpan(side.name, from.toString(), to?.toString(), resumed)

/** Throws if a value makes no sense, which the backup check reports as damage. */
internal fun SavedSpan.toModel() = Span(Side.valueOf(side), Instant.parse(from), to?.let(Instant::parse), resumed)

private val spanList = ListSerializer(SavedSpan.serializer())

fun FeedEntity.toModel() = Feed(
    id = id,
    kind = kind,
    start = Instant.ofEpochMilli(startMs),
    zone = ZoneId.of(zone),
    end = endMs?.let(Instant::ofEpochMilli),
    left = Duration.ofSeconds(leftSeconds ?: 0),
    right = Duration.ofSeconds(rightSeconds ?: 0),
    lastSide = lastSide,
    amount = if (amount != null && unit != null) Amount(amount, unit) else null,
    contents = contents,
    notes = notes,
    source = source,
    createdAt = Instant.ofEpochMilli(createdMs),
    updatedAt = Instant.ofEpochMilli(updatedMs),
    importId = importId,
    spans = spans?.let { text -> Json.decodeFromString(spanList, text).map { it.toModel() } }.orEmpty(),
    confirmedAt = confirmedMs?.let(Instant::ofEpochMilli),
    timeRecorded = leftSeconds != null || rightSeconds != null,
)

fun Feed.toEntity() = FeedEntity(
    id = id,
    kind = kind,
    startMs = start.toEpochMilli(),
    zone = zone.id,
    endMs = end?.toEpochMilli(),
    leftSeconds = left.seconds.takeIf { timeRecorded },
    rightSeconds = right.seconds.takeIf { timeRecorded },
    lastSide = lastSide,
    amount = amount?.value,
    unit = amount?.unit,
    contents = contents,
    notes = notes,
    source = source,
    createdMs = createdAt.toEpochMilli(),
    updatedMs = updatedAt.toEpochMilli(),
    importId = importId,
    spans = if (isRunning) Json.encodeToString(spanList, spans.map { it.toSaved() }) else null,
    confirmedMs = confirmedAt?.toEpochMilli(),
)
