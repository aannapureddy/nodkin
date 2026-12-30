package app.nodkin.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SleepDao {
    @Query("SELECT * FROM sleep WHERE endMs IS NULL LIMIT 1")
    fun watchRunning(): Flow<SleepEntity?>

    @Query("SELECT * FROM sleep WHERE endMs IS NULL LIMIT 1")
    suspend fun running(): SleepEntity?

    @Query("SELECT * FROM sleep WHERE endMs IS NOT NULL ORDER BY endMs DESC LIMIT 1")
    fun watchLastEnded(): Flow<SleepEntity?>

    @Query("SELECT * FROM sleep WHERE startMs < :toMs AND (endMs IS NULL OR endMs > :fromMs) ORDER BY startMs DESC")
    fun watchBetween(fromMs: Long, toMs: Long): Flow<List<SleepEntity>>

    /** Every sleep that could clash with one covering this span. */
    @Query("SELECT * FROM sleep WHERE endMs IS NULL OR (startMs < :toMs AND endMs > :fromMs)")
    suspend fun near(fromMs: Long, toMs: Long): List<SleepEntity>

    @Query("SELECT * FROM sleep WHERE startMs > :startMs ORDER BY startMs LIMIT 1")
    suspend fun nextAfter(startMs: Long): SleepEntity?

    @Query("SELECT * FROM sleep WHERE id = :id")
    suspend fun byId(id: String): SleepEntity?

    @Query("SELECT * FROM sleep ORDER BY startMs")
    fun watchAll(): Flow<List<SleepEntity>>

    @Query("SELECT * FROM sleep ORDER BY startMs")
    suspend fun all(): List<SleepEntity>

    /** More than four weeks of sleeps: two that are scored, and the two before each of them. */
    @Query("SELECT * FROM sleep ORDER BY startMs DESC LIMIT 400")
    fun watchRecent(): Flow<List<SleepEntity>>

    @Query("SELECT * FROM sleep ORDER BY startMs DESC LIMIT 400")
    suspend fun recent(): List<SleepEntity>

    @Query("DELETE FROM sleep WHERE importId = :importId")
    suspend fun deleteImported(importId: String)

    @Insert
    suspend fun putAll(sleeps: List<SleepEntity>)

    @Query("DELETE FROM sleep")
    suspend fun deleteAll()

    @Upsert
    suspend fun put(sleep: SleepEntity)

    @Query("DELETE FROM sleep WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface BabyDao {
    @Query("SELECT * FROM baby WHERE id = 1")
    fun watch(): Flow<BabyEntity?>

    @Query("SELECT * FROM baby WHERE id = 1")
    suspend fun get(): BabyEntity?

    @Query("DELETE FROM baby")
    suspend fun delete()

    @Upsert
    suspend fun put(baby: BabyEntity)
}

@Dao
interface ImportDao {
    @Query("SELECT * FROM import ORDER BY atMs DESC LIMIT 1")
    fun watchLatest(): Flow<ImportEntity?>

    @Query("SELECT * FROM import WHERE id = :id")
    suspend fun byId(id: String): ImportEntity?

    @Query("SELECT * FROM import ORDER BY atMs")
    suspend fun all(): List<ImportEntity>

    @Insert
    suspend fun putAll(imports: List<ImportEntity>)

    @Query("DELETE FROM import WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM import")
    suspend fun deleteAll()
}

@Dao
interface PredictionDao {
    @Query("SELECT * FROM prediction WHERE sleepId = :sleepId")
    suspend fun bySleep(sleepId: String): PredictionEntity?

    @Query("SELECT * FROM prediction ORDER BY wokeMs")
    fun watchAll(): Flow<List<PredictionEntity>>

    @Query("SELECT * FROM prediction ORDER BY wokeMs")
    suspend fun all(): List<PredictionEntity>

    @Upsert
    suspend fun put(prediction: PredictionEntity)

    @Insert
    suspend fun putAll(predictions: List<PredictionEntity>)

    /** Fills in when the next sleep really started. Runs after every change, so edits count too. */
    @Query("UPDATE prediction SET actualMs = (SELECT MIN(startMs) FROM sleep WHERE startMs >= prediction.wokeMs)")
    suspend fun fillActualStarts()

    @Query("UPDATE prediction SET alertedMs = :atMs WHERE sleepId = :sleepId")
    suspend fun markAlerted(sleepId: String, atMs: Long)

    @Query("DELETE FROM prediction WHERE sleepId NOT IN (SELECT id FROM sleep)")
    suspend fun deleteOrphans()

    @Query("DELETE FROM prediction")
    suspend fun deleteAll()
}

@Database(
    entities = [SleepEntity::class, BabyEntity::class, ImportEntity::class, PredictionEntity::class, FeedEntity::class],
    version = 8,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)],
)
abstract class NodkinDatabase : RoomDatabase() {
    abstract fun sleeps(): SleepDao
    abstract fun baby(): BabyDao
    abstract fun imports(): ImportDao
    abstract fun predictions(): PredictionDao
    abstract fun feeds(): FeedDao

    companion object {
        // No destructive fallback: a missing migration must crash in testing, never erase naps.
        fun open(context: Context): NodkinDatabase =
            Room.databaseBuilder(context, NodkinDatabase::class.java, "nodkin.db").build()
    }
}
