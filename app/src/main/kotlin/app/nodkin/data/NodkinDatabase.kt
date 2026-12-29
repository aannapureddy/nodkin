package app.nodkin.data

import android.content.Context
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

    @Query("SELECT * FROM sleep WHERE id = :id")
    suspend fun byId(id: String): SleepEntity?

    @Query("SELECT * FROM sleep ORDER BY startMs")
    suspend fun all(): List<SleepEntity>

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

@Database(entities = [SleepEntity::class, BabyEntity::class], version = 1)
abstract class NodkinDatabase : RoomDatabase() {
    abstract fun sleeps(): SleepDao
    abstract fun baby(): BabyDao

    companion object {
        // No destructive fallback: a missing migration must crash in testing, never erase naps.
        fun open(context: Context): NodkinDatabase =
            Room.databaseBuilder(context, NodkinDatabase::class.java, "nodkin.db").build()
    }
}
