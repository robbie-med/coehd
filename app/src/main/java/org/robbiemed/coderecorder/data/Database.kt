package org.robbiemed.coderecorder.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CodeDao {
    // Sessions
    @Insert
    suspend fun insertSession(s: SessionEntity)

    @Update
    suspend fun updateSession(s: SessionEntity)

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun session(id: String): SessionEntity?

    @Query("SELECT * FROM session WHERE id = :id")
    fun observeSession(id: String): Flow<SessionEntity?>

    /** The session the main screens work on: a running code, or handoff entered before START CODE. */
    @Query("SELECT * FROM session WHERE status IN ('PENDING','RUNNING') ORDER BY createdWallTime DESC LIMIT 1")
    fun observeActive(): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE status IN ('PENDING','RUNNING') ORDER BY createdWallTime DESC LIMIT 1")
    suspend fun active(): SessionEntity?

    @Query("SELECT * FROM session WHERE status != 'PENDING' ORDER BY startWallTime DESC")
    fun observePast(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session WHERE status = 'PENDING' AND createdWallTime < :before")
    suspend fun stalePending(before: Long): List<SessionEntity>

    @Query("DELETE FROM session WHERE id = :id")
    suspend fun deleteSessionRow(id: String)

    // Events
    @Insert
    suspend fun insertEvent(e: EventEntity)

    @Update
    suspend fun updateEventRow(e: EventEntity)

    @Query("SELECT * FROM event WHERE id = :id")
    suspend fun event(id: String): EventEntity?

    @Query("SELECT * FROM event WHERE id = :id")
    fun observeEvent(id: String): Flow<EventEntity?>

    @Query("SELECT * FROM event WHERE sessionId = :sessionId ORDER BY eventOffsetMs, enteredOffsetMs")
    fun observeEvents(sessionId: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM event WHERE sessionId = :sessionId ORDER BY eventOffsetMs, enteredOffsetMs")
    suspend fun events(sessionId: String): List<EventEntity>

    @Query("UPDATE event SET eventOffsetMs = eventOffsetMs - :delta, enteredOffsetMs = enteredOffsetMs - :delta WHERE sessionId = :sessionId")
    suspend fun shiftEvents(sessionId: String, delta: Long)

    @Query("DELETE FROM event WHERE sessionId = :sessionId")
    suspend fun deleteEvents(sessionId: String)

    // Revisions
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRevision(r: EventRevision)

    @Query("SELECT * FROM event_revision WHERE sessionId = :sessionId ORDER BY eventId, revision")
    suspend fun revisions(sessionId: String): List<EventRevision>

    @Query("DELETE FROM event_revision WHERE sessionId = :sessionId")
    suspend fun deleteRevisions(sessionId: String)

    // Catalog
    @Query("SELECT * FROM catalog_item ORDER BY sortOrder, name")
    fun observeCatalog(): Flow<List<CatalogItem>>

    @Query("SELECT * FROM catalog_item ORDER BY sortOrder, name")
    suspend fun catalog(): List<CatalogItem>

    @Query("SELECT COUNT(*) FROM catalog_item")
    suspend fun catalogCount(): Int

    @Upsert
    suspend fun upsertCatalog(items: List<CatalogItem>)

    @Query("DELETE FROM catalog_item WHERE id = :id")
    suspend fun deleteCatalogItem(id: String)

    // Audio
    @Insert
    suspend fun insertAudio(a: AudioFile)

    @Update
    suspend fun updateAudio(a: AudioFile)

    @Query("SELECT * FROM audio_file WHERE id = :id")
    suspend fun audio(id: String): AudioFile?

    @Query("SELECT * FROM audio_file WHERE sessionId = :sessionId ORDER BY startElapsed")
    fun observeAudio(sessionId: String): Flow<List<AudioFile>>

    @Query("SELECT * FROM audio_file WHERE sessionId = :sessionId ORDER BY startElapsed")
    suspend fun audioFor(sessionId: String): List<AudioFile>

    @Query("SELECT * FROM audio_file")
    suspend fun allAudio(): List<AudioFile>

    @Query("DELETE FROM audio_file WHERE id = :id")
    suspend fun deleteAudioRow(id: String)

    @Transaction
    suspend fun deleteSessionCascade(id: String) {
        deleteEvents(id)
        deleteRevisions(id)
        deleteSessionRow(id)
    }
}

@Database(
    entities = [SessionEntity::class, EventEntity::class, EventRevision::class, CatalogItem::class, AudioFile::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): CodeDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "code_recorder.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
