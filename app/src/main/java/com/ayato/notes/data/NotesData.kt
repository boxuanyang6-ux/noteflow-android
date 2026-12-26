package com.ayato.notes.data

import android.content.Context
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class NoteColor(val key: Int, val label: String) {
    DEFAULT(0, "默认"),
    PRIMARY(1, "主色"),
    SECONDARY(2, "辅色"),
    TERTIARY(3, "强调色"),
    WARM(4, "暖色");

    companion object {
        fun fromKey(key: Int): NoteColor = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val body: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "is_pinned", defaultValue = "0")
    val isPinned: Boolean = false,
    @ColumnInfo(name = "is_deleted", defaultValue = "0")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "color_key", defaultValue = "0")
    val colorKey: Int = NoteColor.DEFAULT.key
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE is_deleted = 0 ORDER BY is_pinned DESC, updated_at DESC, id DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE is_deleted = 0 AND (
            title LIKE '%' || :term || '%' ESCAPE '\'
            OR body LIKE '%' || :term || '%' ESCAPE '\'
        )
        ORDER BY is_pinned DESC, updated_at DESC, id DESC
        """
    )
    fun search(term: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE is_deleted = 1 ORDER BY updated_at DESC, id DESC")
    fun observeDeleted(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id AND is_deleted = 0 LIMIT 1")
    suspend fun getById(id: Long): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: NoteEntity): Long

    @Query(
        """
        UPDATE notes
        SET title = :title, body = :body, updated_at = :updatedAt, color_key = :colorKey
        WHERE id = :id AND is_deleted = 0
        """
    )
    suspend fun updateActiveContent(id: Long, title: String, body: String, updatedAt: Long, colorKey: Int): Int

    @Query("UPDATE notes SET is_pinned = :isPinned WHERE id = :id AND is_deleted = 0")
    suspend fun setPinned(id: Long, isPinned: Boolean): Int

    @Query(
        "UPDATE notes SET is_pinned = :restoreTo WHERE id = :id AND is_pinned = :expected AND is_deleted = 0"
    )
    suspend fun restorePinned(id: Long, expected: Boolean, restoreTo: Boolean): Int

    @Query("UPDATE notes SET is_deleted = 1 WHERE id = :id AND is_deleted = 0")
    suspend fun softDelete(id: Long): Int

    @Query("UPDATE notes SET is_deleted = 0 WHERE id = :id AND is_deleted = 1")
    suspend fun restoreDeleted(id: Long): Int

    @Query("DELETE FROM notes WHERE id = :id AND is_deleted = 1")
    suspend fun permanentlyDelete(id: Long): Int

    @Query("DELETE FROM notes WHERE is_deleted = 1")
    suspend fun emptyRecycleBin(): Int
}

@Database(entities = [NoteEntity::class], version = 4, exportSchema = true)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "ALTER TABLE notes ADD COLUMN is_pinned INTEGER NOT NULL DEFAULT 0"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "ALTER TABLE notes ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0"
        )
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "ALTER TABLE notes ADD COLUMN color_key INTEGER NOT NULL DEFAULT 0"
        )
    }
}

data class Note(
    val id: Long? = null,
    val title: String,
    val body: String,
    val updatedAt: Long,
    val createdAt: Long,
    val isPinned: Boolean = false,
    val colorKey: Int = NoteColor.DEFAULT.key
)

class NoteUnavailableException(id: Long) : IllegalStateException("Note $id is no longer active")

data class PinChange(
    val noteId: Long,
    val previousIsPinned: Boolean,
    val isPinned: Boolean,
    val revision: Long
)

sealed interface PinChangeResult {
    data class Changed(val change: PinChange) : PinChangeResult
    data class AlreadyInRequestedState(val isPinned: Boolean) : PinChangeResult
    data object Failed : PinChangeResult
}

interface NotesRepository {
    fun observeAll(): Flow<List<Note>>
    fun observeDeleted(): Flow<List<Note>>
    fun search(term: String): Flow<List<Note>>
    suspend fun getById(id: Long): Note?
    suspend fun upsert(note: Note): Note
    suspend fun setPinned(id: Long, isPinned: Boolean): Boolean
    suspend fun changePinned(id: Long, isPinned: Boolean): PinChangeResult
    suspend fun undoPinned(change: PinChange): Boolean
    suspend fun softDelete(id: Long): Boolean
    suspend fun restoreDeleted(id: Long): Boolean
    suspend fun permanentlyDelete(id: Long): Boolean
    suspend fun emptyRecycleBin(): Int
}

class RoomNotesRepository(private val dao: NoteDao) : NotesRepository {
    private val pinMutex = Mutex()
    private val pinRevisions = mutableMapOf<Long, Long>()

    override fun observeAll(): Flow<List<Note>> =
        dao.observeAll().map { rows -> rows.map(NoteEntity::toNote) }

    override fun observeDeleted(): Flow<List<Note>> =
        dao.observeDeleted().map { rows -> rows.map(NoteEntity::toNote) }

    override fun search(term: String): Flow<List<Note>> =
        if (term.isBlank()) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            dao.search(escapeSqlLikeTerm(term.trim())).map { rows -> rows.map(NoteEntity::toNote) }
        }

    override suspend fun getById(id: Long): Note? = dao.getById(id)?.toNote()

    override suspend fun upsert(note: Note): Note = pinMutex.withLock {
        val noteId = note.id
        if (noteId == null) {
            val id = dao.insert(note.toEntity())
            nextPinRevision(id)
            return@withLock checkNotNull(dao.getById(id)).toNote()
        }

        val existing = dao.getById(noteId) ?: throw NoteUnavailableException(noteId)
        if (dao.updateActiveContent(noteId, note.title, note.body, note.updatedAt, note.colorKey) == 0) {
            throw NoteUnavailableException(noteId)
        }
        existing.copy(
            title = note.title,
            body = note.body,
            updatedAt = note.updatedAt,
            colorKey = note.colorKey
        ).toNote()
    }

    override suspend fun setPinned(id: Long, isPinned: Boolean): Boolean = pinMutex.withLock {
        val existing = dao.getById(id) ?: return@withLock false
        val succeeded = existing.isPinned == isPinned || dao.setPinned(id, isPinned) > 0
        if (succeeded) nextPinRevision(id)
        succeeded
    }

    override suspend fun changePinned(id: Long, isPinned: Boolean): PinChangeResult = pinMutex.withLock {
        val existing = dao.getById(id) ?: return@withLock PinChangeResult.Failed
        if (existing.isPinned == isPinned) {
            nextPinRevision(id)
            return@withLock PinChangeResult.AlreadyInRequestedState(isPinned)
        }
        if (dao.setPinned(id, isPinned) <= 0) return@withLock PinChangeResult.Failed
        PinChangeResult.Changed(
            PinChange(
                noteId = id,
                previousIsPinned = existing.isPinned,
                isPinned = isPinned,
                revision = nextPinRevision(id)
            )
        )
    }

    override suspend fun undoPinned(change: PinChange): Boolean = pinMutex.withLock {
        if (pinRevisions[change.noteId] != change.revision) return@withLock false
        val restored = dao.restorePinned(
            id = change.noteId,
            expected = change.isPinned,
            restoreTo = change.previousIsPinned
        ) > 0
        if (restored) nextPinRevision(change.noteId)
        restored
    }

    override suspend fun softDelete(id: Long): Boolean = pinMutex.withLock {
        val deleted = dao.softDelete(id) > 0
        if (deleted) nextPinRevision(id)
        deleted
    }

    override suspend fun restoreDeleted(id: Long): Boolean = pinMutex.withLock {
        val restored = dao.restoreDeleted(id) > 0
        if (restored) nextPinRevision(id)
        restored
    }

    override suspend fun permanentlyDelete(id: Long): Boolean = pinMutex.withLock {
        val deleted = dao.permanentlyDelete(id) > 0
        if (deleted) nextPinRevision(id)
        deleted
    }

    override suspend fun emptyRecycleBin(): Int = pinMutex.withLock {
        dao.emptyRecycleBin()
    }

    private fun nextPinRevision(id: Long): Long =
        ((pinRevisions[id] ?: 0L) + 1L).also { pinRevisions[id] = it }
}

internal fun escapeSqlLikeTerm(term: String): String =
    term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

private fun NoteEntity.toNote() = Note(
    id = id,
    title = title,
    body = body,
    updatedAt = updatedAt,
    createdAt = createdAt,
    isPinned = isPinned,
    colorKey = colorKey
)

private fun Note.toEntity() = NoteEntity(
    id = id ?: 0,
    title = title,
    body = body,
    updatedAt = updatedAt,
    createdAt = createdAt,
    isPinned = isPinned,
    colorKey = colorKey
)

class NotesApplication : android.app.Application() {
    val repository: NotesRepository by lazy {
        val database = Room.databaseBuilder<NotesDatabase>(applicationContext, "ayato-notes.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .setDriver(AndroidSQLiteDriver())
            .build()
        RoomNotesRepository(database.noteDao())
    }
}
