package cu.donghuahub.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SerieDao {
    @Query("SELECT * FROM series")
    fun all(): Flow<List<SerieEntity>>

    @Query("SELECT * FROM series WHERE `key` = :key")
    suspend fun byKey(key: String): SerieEntity?

    @Query("SELECT * FROM series WHERE norm = :norm")
    suspend fun byNorm(norm: String): List<SerieEntity>

    @Query("SELECT * FROM series WHERE norm = :norm")
    fun byNormFlow(norm: String): Flow<List<SerieEntity>>

    @Query("SELECT * FROM series WHERE title LIKE '%' || :q || '%' OR norm LIKE '%' || :nq || '%' ORDER BY title LIMIT 300")
    suspend fun search(q: String, nq: String): List<SerieEntity>

    @Upsert
    suspend fun upsert(list: List<SerieEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(list: List<SerieEntity>)

    @Query("SELECT COUNT(*) FROM series")
    suspend fun count(): Int

    @Query("SELECT `key` FROM series WHERE type = 'PELICULA'")
    suspend fun movieKeys(): List<String>

    @Query("UPDATE series SET type = 'PELICULA' WHERE `key` IN (:keys)")
    suspend fun markMoviesChunk(keys: List<String>)

    @androidx.room.Transaction
    suspend fun markMovies(keys: List<String>) = keys.chunked(500).forEach { markMoviesChunk(it) }
}

@Dao
interface DetailDao {
    @Upsert
    suspend fun upsert(d: DetailEntity)

    @Query("SELECT * FROM details WHERE norm = :norm")
    fun byNormFlow(norm: String): Flow<List<DetailEntity>>
}

@Dao
interface EpisodeDao {
    @Query("SELECT * FROM episodes WHERE norm = :norm")
    fun byNormFlow(norm: String): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE norm = :norm")
    suspend fun byNorm(norm: String): List<EpisodeEntity>

    @Upsert
    suspend fun upsert(list: List<EpisodeEntity>)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE norm = :norm")
    fun observeForNorm(norm: String): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE id = :id")
    fun observe(id: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE norm = :norm AND status = 'DONE' ORDER BY number")
    suspend fun doneForNorm(norm: String): List<DownloadEntity>

    @Upsert
    suspend fun upsert(d: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, error = :error WHERE id = :id")
    suspend fun setStatus(id: String, status: String, error: String? = null)

    @Query("UPDATE downloads SET progress = :progress, bytesDone = :done, bytesTotal = :total, speed = :speed WHERE id = :id")
    suspend fun setProgress(id: String, progress: Float, done: Long, total: Long, speed: Long)

    @Query("UPDATE downloads SET status = 'DONE', progress = 1, speed = 0, error = NULL, outputUri = :uri, bytesTotal = :size, bytesDone = :size WHERE id = :id")
    suspend fun setDone(id: String, uri: String, size: Long)

    @Query("UPDATE downloads SET positionMs = :pos WHERE id = :id")
    suspend fun setPosition(id: String, pos: Long)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status IN ('RESOLVING','DOWNLOADING','MERGING')")
    suspend fun resetInterrupted()

    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status = 'WAITING_WIFI'")
    suspend fun wakeWaiting()

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'WAITING_WIFI'")
    suspend fun waitingCount(): Int
}

@Dao
interface FollowDao {
    @Query("SELECT * FROM follows ORDER BY title")
    fun all(): Flow<List<FollowEntity>>

    @Query("SELECT * FROM follows")
    suspend fun allOnce(): List<FollowEntity>

    @Query("SELECT * FROM follows WHERE norm = :norm")
    suspend fun get(norm: String): FollowEntity?

    @Query("SELECT * FROM follows WHERE norm = :norm")
    fun observe(norm: String): Flow<FollowEntity?>

    @Upsert
    suspend fun upsert(f: FollowEntity)

    @Query("UPDATE follows SET lastKnown = :n WHERE norm = :norm")
    suspend fun setLastKnown(norm: String, n: Int)

    @Query("UPDATE follows SET lastCheck = :t WHERE norm = :norm")
    suspend fun setLastCheck(norm: String, t: Long)

    @Query("DELETE FROM follows WHERE norm = :norm")
    suspend fun delete(norm: String)
}

@Dao
interface WatchedDao {
    @Query("SELECT * FROM watched WHERE norm = :norm")
    fun observe(norm: String): Flow<List<WatchedEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mark(w: WatchedEntity)

    @Query("DELETE FROM watched WHERE norm = :norm AND number = :number")
    suspend fun unmark(norm: String, number: Int)
}

@Database(
    entities = [
        SerieEntity::class, DetailEntity::class, EpisodeEntity::class,
        DownloadEntity::class, FollowEntity::class, WatchedEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun serieDao(): SerieDao
    abstract fun detailDao(): DetailDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun downloadDao(): DownloadDao
    abstract fun followDao(): FollowDao
    abstract fun watchedDao(): WatchedDao
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE series ADD COLUMN type TEXT NOT NULL DEFAULT 'SERIE'")
    }
}
