package com.ayato.notes.data

import android.content.Context
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.migration.Migration
import java.io.File
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.InputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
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

const val DEFAULT_TAG_COLOR_ARGB: Long = 0xFF607D8BL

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
    val colorKey: Int = NoteColor.DEFAULT.key,
    @ColumnInfo(name = "custom_color_argb")
    val customColorArgb: Long? = null,
    @ColumnInfo(name = "is_archived", defaultValue = "0")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "content_format", defaultValue = "'markdown'")
    val contentFormat: String = "markdown"
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "color_argb", defaultValue = "4284513675")
    val colorArgb: Long = DEFAULT_TAG_COLOR_ARGB
)

@Entity(
    tableName = "note_tags",
    primaryKeys = ["note_id", "tag_id"],
    indices = [Index(value = ["tag_id"])],
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["note_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class NoteTagCrossRef(
    @ColumnInfo(name = "note_id") val noteId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long
)

data class NoteTagAssignment(
    @ColumnInfo(name = "note_id") val noteId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "tag_name") val tagName: String,
    @ColumnInfo(name = "color_argb") val colorArgb: Long
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE is_deleted = 0 ORDER BY is_pinned DESC, updated_at DESC, id DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY id")
    fun observeGraphNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM note_links ORDER BY source_note_id, target_note_id")
    fun observeGraphLinks(): Flow<List<NoteLinkEntity>>

    @Query("SELECT * FROM notes WHERE is_deleted = 0 ORDER BY updated_at DESC, id DESC LIMIT :limit")
    fun observeRecentlyUpdated(limit: Int): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE is_deleted = 0 AND (body LIKE '%[ ]%' OR body LIKE '%[x]%' OR body LIKE '%[X]%') ORDER BY updated_at DESC, id DESC LIMIT :limit")
    fun observeChecklistNotes(limit: Int): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE is_deleted = 0 AND (
            title LIKE '%' || :term || '%' ESCAPE '\'
            OR body LIKE '%' || :term || '%' ESCAPE '\'
            OR EXISTS (
                SELECT 1 FROM note_tags
                INNER JOIN tags ON tags.id = note_tags.tag_id
                WHERE note_tags.note_id = notes.id
                AND tags.name LIKE '%' || :term || '%' ESCAPE '\'
            )
        )
        ORDER BY is_pinned DESC, updated_at DESC, id DESC
        """
    )
    fun search(term: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE is_deleted = 1 ORDER BY updated_at DESC, id DESC")
    fun observeDeleted(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE, id")
    fun observeTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getTagById(id: Long): TagEntity?

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findTagByName(name: String): TagEntity?

    @Query("SELECT * FROM tags WHERE id IN (:ids)")
    suspend fun getTagsByIds(ids: List<Long>): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTag(tag: TagEntity): Long

    @Query("UPDATE tags SET name = :name, color_argb = :colorArgb WHERE id = :id")
    suspend fun updateTag(id: Long, name: String, colorArgb: Long): Int

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteTag(id: Long): Int

    @Query("SELECT tags.* FROM tags INNER JOIN note_tags ON tags.id = note_tags.tag_id WHERE note_tags.note_id = :noteId ORDER BY tags.name COLLATE NOCASE, tags.id")
    suspend fun getTagsForNote(noteId: Long): List<TagEntity>

    @Query(
        """
        SELECT note_tags.note_id AS note_id, tags.id AS tag_id, tags.name AS tag_name, tags.color_argb AS color_argb
        FROM note_tags INNER JOIN tags ON tags.id = note_tags.tag_id
        ORDER BY tags.name COLLATE NOCASE, tags.id
        """
    )
    fun observeTagAssignments(): Flow<List<NoteTagAssignment>>

    @Query("SELECT * FROM notes ORDER BY id")
    suspend fun getAllNotesForBackup(): List<NoteEntity>

    @Query("SELECT * FROM tags ORDER BY id")
    suspend fun getAllTagsForBackup(): List<TagEntity>

    @Query("SELECT * FROM note_tags ORDER BY note_id, tag_id")
    suspend fun getAllNoteTagsForBackup(): List<NoteTagCrossRef>

    @Query("SELECT * FROM audio_attachments ORDER BY note_id, created_at, id")
    suspend fun getAllAudioAttachments(): List<AudioAttachmentEntity>

    @Query("SELECT * FROM audio_attachments WHERE note_id = :noteId ORDER BY created_at, id")
    suspend fun getAudioAttachmentsForNote(noteId: Long): List<AudioAttachmentEntity>

    @Query("SELECT * FROM audio_attachments WHERE note_id IN (:noteIds)")
    suspend fun getAudioAttachmentsForNotes(noteIds: List<Long>): List<AudioAttachmentEntity>

    @Query("SELECT * FROM audio_attachments WHERE id = :id LIMIT 1")
    suspend fun getAudioAttachment(id: String): AudioAttachmentEntity?

    @Query("SELECT * FROM image_attachments ORDER BY note_id, created_at, id")
    suspend fun getAllImageAttachments(): List<ImageAttachmentEntity>

    @Query("SELECT * FROM image_attachments WHERE note_id = :noteId ORDER BY created_at, id")
    suspend fun getImageAttachmentsForNote(noteId: Long): List<ImageAttachmentEntity>

    @Query("SELECT * FROM image_attachments WHERE id = :id LIMIT 1")
    suspend fun getImageAttachment(id: String): ImageAttachmentEntity?

    @Query(
        """
        SELECT link.source_note_id AS source_note_id, link.target_note_id AS target_note_id,
            link.target_title AS target_title_at_link, source.title AS source_title,
            target.title AS resolved_target_title, target.is_deleted AS target_is_deleted
        FROM note_links AS link
        LEFT JOIN notes AS source ON source.id = link.source_note_id
        LEFT JOIN notes AS target ON target.id = link.target_note_id
        WHERE link.source_note_id = :sourceNoteId
        ORDER BY COALESCE(target.title, link.target_title) COLLATE NOCASE, link.target_note_id
        """
    )
    fun observeOutgoingNoteLinks(sourceNoteId: Long): Flow<List<NoteLinkInfo>>

    @Query(
        """
        SELECT link.source_note_id AS source_note_id, link.target_note_id AS target_note_id,
            link.target_title AS target_title_at_link, source.title AS source_title,
            target.title AS resolved_target_title, target.is_deleted AS target_is_deleted
        FROM note_links AS link
        INNER JOIN notes AS source ON source.id = link.source_note_id
        LEFT JOIN notes AS target ON target.id = link.target_note_id
        WHERE link.target_note_id = :targetNoteId AND source.is_deleted = 0
            AND link.source_note_id != :targetNoteId
        ORDER BY source.title COLLATE NOCASE, link.source_note_id
        """
    )
    fun observeNoteBacklinks(targetNoteId: Long): Flow<List<NoteLinkInfo>>

    @Query("SELECT * FROM notes WHERE is_deleted = 0 ORDER BY id")
    suspend fun getActiveNotesForLinkCandidates(): List<NoteEntity>

    @Query("SELECT * FROM note_links WHERE source_note_id = :sourceNoteId")
    suspend fun getNoteLinksForSource(sourceNoteId: Long): List<NoteLinkEntity>

    @Query("DELETE FROM note_links WHERE source_note_id = :sourceNoteId")
    suspend fun clearNoteLinksForSource(sourceNoteId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNoteLinks(links: List<NoteLinkEntity>)

    @Transaction
    suspend fun replaceNoteLinks(sourceNoteId: Long, references: List<NoteLinkReference>) {
        val requested = references.distinctBy(NoteLinkReference::targetNoteId).map { reference ->
            NoteLinkEntity(sourceNoteId, reference.targetNoteId, reference.targetTitle)
        }
        if (getNoteLinksForSource(sourceNoteId).toSet() == requested.toSet()) return
        clearNoteLinksForSource(sourceNoteId)
        if (requested.isNotEmpty()) insertNoteLinks(requested)
    }

    @Query("UPDATE notes SET body = :body WHERE id = :noteId")
    suspend fun updateImportedNoteBody(noteId: Long, body: String)

    @Transaction
    suspend fun reserveMissingLinkTargetId(): Long {
        val reservedId = insert(
            NoteEntity(title = "", body = "", updatedAt = 0L, createdAt = 0L, isDeleted = true)
        )
        check(permanentlyDelete(reservedId) == 1) { "无法保留断链 ID" }
        return reservedId
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAudioAttachment(attachment: AudioAttachmentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAudioAttachments(attachments: List<AudioAttachmentEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertImageAttachment(attachment: ImageAttachmentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertImageAttachments(attachments: List<ImageAttachmentEntity>)

    @Query("DELETE FROM audio_attachments WHERE id = :id")
    suspend fun deleteAudioAttachment(id: String): Int

    @Query("DELETE FROM image_attachments WHERE id = :id")
    suspend fun deleteImageAttachment(id: String): Int

    @Query("SELECT relative_path FROM audio_attachments")
    suspend fun getAllAudioAttachmentPaths(): List<String>

    @Query("SELECT relative_path FROM image_attachments")
    suspend fun getAllImageAttachmentPaths(): List<String>

    @Query("DELETE FROM note_tags WHERE note_id = :noteId")
    suspend fun clearNoteTags(noteId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNoteTags(links: List<NoteTagCrossRef>)

    @Transaction
    suspend fun replaceNoteTags(noteId: Long, tagIds: List<Long>) {
        clearNoteTags(noteId)
        if (tagIds.isNotEmpty()) {
            insertNoteTags(tagIds.distinct().map { tagId -> NoteTagCrossRef(noteId, tagId) })
        }
    }

    @Transaction
    suspend fun createBackupSnapshot(): NotesBackupSnapshot {
        val tagRows = getAllTagsForBackup()
        val tagIdsByNote = getAllNoteTagsForBackup().groupBy(NoteTagCrossRef::noteId)
        val notes = getAllNotesForBackup().map { row ->
            NotesBackupNote(
                id = row.id,
                title = row.title,
                body = row.body,
                createdAt = row.createdAt,
                updatedAt = row.updatedAt,
                isPinned = row.isPinned,
                isDeleted = row.isDeleted,
                colorKey = row.colorKey,
                customColorArgb = row.customColorArgb,
                isArchived = row.isArchived,
                contentFormat = row.contentFormat,
                tagIds = tagIdsByNote[row.id].orEmpty().map(NoteTagCrossRef::tagId)
            )
        }
        return NotesBackupSnapshot(
            notes = notes,
            tags = tagRows.map { tag -> NotesBackupTag(tag.id, tag.name, tag.colorArgb) },
            attachments = getAllAudioAttachments().map { row ->
                NotesBackupAttachment(
                    id = row.id,
                    noteId = row.noteId,
                    fileName = row.fileName,
                    mimeType = row.mimeType,
                    byteCount = row.byteCount,
                    durationMs = row.durationMs,
                    createdAt = row.createdAt,
                    sha256 = row.sha256,
                    bytes = byteArrayOf()
                )
            },
            imageAttachments = getAllImageAttachments().map { row ->
                NotesBackupImageAttachment(
                    id = row.id,
                    noteId = row.noteId,
                    fileName = row.fileName,
                    mimeType = row.mimeType,
                    byteCount = row.byteCount,
                    createdAt = row.createdAt,
                    sha256 = row.sha256,
                    bytes = byteArrayOf()
                )
            }
        )
    }

    @Transaction
    suspend fun importBackup(
        snapshot: NotesBackupSnapshot,
        stagedAttachments: List<AudioAttachmentEntity>,
        stagedImageAttachments: List<ImageAttachmentEntity>
    ): NotesBackupImportOutcome {
        val tagIdMap = linkedMapOf<Long, Long>()
        var importedTags = 0
        var reusedTags = 0
        var renamedTags = 0

        suspend fun uniqueImportedTagName(original: String): String {
            var suffixIndex = 1
            while (true) {
                val suffix = if (suffixIndex == 1) " (导入)" else " (导入 $suffixIndex)"
                val candidate = original.take((40 - suffix.length).coerceAtLeast(1)) + suffix
                if (findTagByName(candidate) == null) return candidate
                suffixIndex++
            }
        }

        snapshot.tags.sortedBy(NotesBackupTag::id).forEach { sourceTag ->
            val localById = getTagById(sourceTag.id)
            if (
                localById != null &&
                localById.name.equals(sourceTag.name, ignoreCase = true) &&
                localById.colorArgb == sourceTag.colorArgb
            ) {
                tagIdMap[sourceTag.id] = localById.id
                reusedTags++
                return@forEach
            }

            val localByName = findTagByName(sourceTag.name)
            if (localByName != null && localByName.colorArgb == sourceTag.colorArgb) {
                tagIdMap[sourceTag.id] = localByName.id
                reusedTags++
                return@forEach
            }

            val targetName = if (localByName == null) sourceTag.name else uniqueImportedTagName(sourceTag.name)
            val targetId = insertTag(
                TagEntity(
                    id = if (localById == null) sourceTag.id else 0,
                    name = targetName,
                    colorArgb = sourceTag.colorArgb
                )
            )
            tagIdMap[sourceTag.id] = targetId
            importedTags++
            if (targetName != sourceTag.name) renamedTags++
        }

        val existingContent = linkedMapOf<NoteContentKey, Long>()
        getAllNotesForBackup().forEach { localNote ->
            existingContent.putIfAbsent(noteContentKey(localNote.title, localNote.body), localNote.id)
        }
        var importedNotes = 0
        var duplicateNotesSkipped = 0
        var reassignedNoteIds = 0
        val noteIdMappings = linkedMapOf<Long, Long>()
        val linkTargetIdMappings = linkedMapOf<Long, Long>()

        snapshot.notes.sortedBy(NotesBackupNote::id).forEach { sourceNote ->
            val contentKey = noteContentKey(sourceNote.title, sourceNote.body)
            val duplicateLocalId = existingContent[contentKey]
            if (duplicateLocalId != null) {
                duplicateNotesSkipped++
                linkTargetIdMappings[sourceNote.id] = duplicateLocalId
                return@forEach
            }

            val idConflict = getAnyNoteById(sourceNote.id) != null
            val insertedId = insert(
                NoteEntity(
                    id = if (idConflict) 0 else sourceNote.id,
                    title = sourceNote.title,
                    body = sourceNote.body,
                    createdAt = sourceNote.createdAt,
                    updatedAt = sourceNote.updatedAt,
                    isPinned = sourceNote.isPinned,
                    isDeleted = sourceNote.isDeleted,
                    colorKey = sourceNote.colorKey,
                    customColorArgb = sourceNote.customColorArgb,
                    isArchived = sourceNote.isArchived,
                    contentFormat = sourceNote.contentFormat
                )
            )
            if (idConflict) reassignedNoteIds++
            val mappedTagIds = sourceNote.tagIds.map { sourceTagId ->
                checkNotNull(tagIdMap[sourceTagId]) { "备份引用了不存在的标签 $sourceTagId" }
            }
            if (mappedTagIds.isNotEmpty()) {
                insertNoteTags(mappedTagIds.distinct().map { tagId -> NoteTagCrossRef(insertedId, tagId) })
            }
            noteIdMappings[sourceNote.id] = insertedId
            linkTargetIdMappings[sourceNote.id] = insertedId
            existingContent.putIfAbsent(contentKey, insertedId)
            importedNotes++
        }

        snapshot.notes.asSequence()
            .flatMap { note -> NoteLinkSyntax.extract(note.body).asSequence() }
            .map(NoteLinkReference::targetNoteId)
            .distinct()
            .filterNot(linkTargetIdMappings::containsKey)
            .forEach { missingTargetId ->
                linkTargetIdMappings[missingTargetId] = reserveMissingLinkTargetId()
            }

        snapshot.notes.sortedBy(NotesBackupNote::id).forEach { sourceNote ->
            val insertedId = noteIdMappings[sourceNote.id] ?: return@forEach
            val restoredBody = NoteLinkSyntax.remapTargetIds(sourceNote.body, linkTargetIdMappings)
            updateImportedNoteBody(insertedId, restoredBody)
            replaceNoteLinks(insertedId, NoteLinkSyntax.extract(restoredBody))
        }

        var skippedAttachments = 0
        val mappedAttachments = stagedAttachments.mapNotNull { staged ->
            val noteId = noteIdMappings[staged.noteId]
            if (noteId == null) {
                skippedAttachments++
                null
            } else {
                staged.copy(noteId = noteId)
            }
        }
        if (mappedAttachments.isNotEmpty()) insertAudioAttachments(mappedAttachments)

        var skippedImageAttachments = 0
        val mappedImageAttachments = stagedImageAttachments.mapNotNull { staged ->
            val noteId = noteIdMappings[staged.noteId]
            if (noteId == null) {
                skippedImageAttachments++
                null
            } else {
                staged.copy(noteId = noteId)
            }
        }
        if (mappedImageAttachments.isNotEmpty()) insertImageAttachments(mappedImageAttachments)

        return NotesBackupImportOutcome(
            summary = NotesBackupImportSummary(
                importedNotes = importedNotes,
                duplicateNotesSkipped = duplicateNotesSkipped,
                reassignedNoteIds = reassignedNoteIds,
                importedTags = importedTags,
                reusedTags = reusedTags,
                renamedTags = renamedTags,
                importedAttachments = mappedAttachments.size,
                skippedAttachments = skippedAttachments,
                importedImageAttachments = mappedImageAttachments.size,
                skippedImageAttachments = skippedImageAttachments
            ),
            noteIdMappings = noteIdMappings
        )
    }

    @Query("SELECT * FROM notes WHERE id = :id AND is_deleted = 0 LIMIT 1")
    suspend fun getById(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getAnyNoteById(id: Long): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: NoteEntity): Long

    @Query(
        """
        UPDATE notes
        SET title = :title, body = :body, updated_at = :updatedAt, color_key = :colorKey,
            custom_color_argb = :customColorArgb, is_archived = :isArchived, content_format = :contentFormat
        WHERE id = :id AND is_deleted = 0
        """
    )
    suspend fun updateActiveContent(
        id: Long,
        title: String,
        body: String,
        updatedAt: Long,
        colorKey: Int,
        customColorArgb: Long?,
        isArchived: Boolean,
        contentFormat: String
    ): Int

    @Transaction
    suspend fun insertNoteWithRelationships(
        note: NoteEntity,
        tagIds: List<Long>,
        linkReferences: List<NoteLinkReference>
    ): Long {
        val id = insert(note)
        if (tagIds.isNotEmpty()) replaceNoteTags(id, tagIds)
        replaceNoteLinks(id, linkReferences)
        return id
    }

    @Transaction
    suspend fun updateActiveNoteWithRelationships(
        note: NoteEntity,
        tagIds: List<Long>,
        linkReferences: List<NoteLinkReference>
    ): Boolean {
        if (updateActiveContent(
                note.id,
                note.title,
                note.body,
                note.updatedAt,
                note.colorKey,
                note.customColorArgb,
                note.isArchived,
                note.contentFormat
            ) == 0
        ) return false
        val currentTagIds = getTagsForNote(note.id).map(TagEntity::id)
        if (currentTagIds.toSet() != tagIds.toSet()) replaceNoteTags(note.id, tagIds)
        replaceNoteLinks(note.id, linkReferences)
        return true
    }

    @Query("UPDATE notes SET is_pinned = :isPinned WHERE id = :id AND is_deleted = 0")
    suspend fun setPinned(id: Long, isPinned: Boolean): Int

    @Query("UPDATE notes SET is_pinned = :isPinned WHERE is_deleted = 0 AND id IN (:ids)")
    suspend fun setPinnedForNotes(ids: List<Long>, isPinned: Boolean): Int

    @Query(
        "UPDATE notes SET is_pinned = :restoreTo WHERE id = :id AND is_pinned = :expected AND is_deleted = 0"
    )
    suspend fun restorePinned(id: Long, expected: Boolean, restoreTo: Boolean): Int

    @Query("UPDATE notes SET is_deleted = 1 WHERE id = :id AND is_deleted = 0")
    suspend fun softDelete(id: Long): Int

    @Query("UPDATE notes SET is_deleted = 1 WHERE is_deleted = 0 AND id IN (:ids)")
    suspend fun softDeleteNotes(ids: List<Long>): Int

    @Query("UPDATE notes SET is_deleted = 0 WHERE id = :id AND is_deleted = 1")
    suspend fun restoreDeleted(id: Long): Int

    @Query("DELETE FROM notes WHERE id = :id AND is_deleted = 1")
    suspend fun permanentlyDelete(id: Long): Int

    @Query("DELETE FROM notes WHERE is_deleted = 1")
    suspend fun emptyRecycleBin(): Int
}

@Database(entities = [NoteEntity::class, TagEntity::class, NoteTagCrossRef::class, AudioAttachmentEntity::class, NoteLinkEntity::class, ImageAttachmentEntity::class], version = 10, exportSchema = true)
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

val MIGRATION_4_5 = object : Migration(4, 5) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `color_argb` INTEGER NOT NULL DEFAULT 4284513675)"
        )
        connection.executeSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `note_tags` (`note_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, PRIMARY KEY(`note_id`, `tag_id`), FOREIGN KEY(`note_id`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        connection.executeSQL("CREATE INDEX IF NOT EXISTS `index_note_tags_tag_id` ON `note_tags` (`tag_id`)")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL("ALTER TABLE notes ADD COLUMN custom_color_argb INTEGER")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `audio_attachments` (`id` TEXT NOT NULL, `note_id` INTEGER NOT NULL, `relative_path` TEXT NOT NULL, `file_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `byte_count` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `sha256` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`note_id`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        connection.executeSQL("CREATE INDEX IF NOT EXISTS `index_audio_attachments_note_id` ON `audio_attachments` (`note_id`)")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `note_links` (`source_note_id` INTEGER NOT NULL, `target_note_id` INTEGER NOT NULL, `target_title` TEXT NOT NULL, PRIMARY KEY(`source_note_id`, `target_note_id`), FOREIGN KEY(`source_note_id`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        connection.executeSQL("CREATE INDEX IF NOT EXISTS `index_note_links_target_note_id` ON `note_links` (`target_note_id`)")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `image_attachments` (`id` TEXT NOT NULL, `note_id` INTEGER NOT NULL, `relative_path` TEXT NOT NULL, `file_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `byte_count` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `sha256` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`note_id`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        connection.executeSQL("CREATE INDEX IF NOT EXISTS `index_image_attachments_note_id` ON `image_attachments` (`note_id`)")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL("ALTER TABLE notes ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0")
        connection.executeSQL("ALTER TABLE notes ADD COLUMN content_format TEXT NOT NULL DEFAULT 'markdown'")
    }
}

data class Tag(
    val id: Long? = null,
    val name: String,
    val colorArgb: Long = DEFAULT_TAG_COLOR_ARGB
)

data class Note(
    val id: Long? = null,
    val title: String,
    val body: String,
    val updatedAt: Long,
    val createdAt: Long,
    val isPinned: Boolean = false,
    val colorKey: Int = NoteColor.DEFAULT.key,
    val tags: List<Tag> = emptyList(),
    val customColorArgb: Long? = null,
    val isArchived: Boolean = false,
    val contentFormat: String = "markdown"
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
    fun observeRecentlyUpdated(limit: Int): Flow<List<Note>> = observeAll().map { notes ->
        notes.sortedWith(
            compareByDescending<Note> { it.updatedAt }.thenByDescending { it.id ?: Long.MIN_VALUE }
        ).take(limit.coerceAtLeast(0))
    }
    fun observeChecklistNotes(limit: Int): Flow<List<Note>> = observeAll().map { notes ->
        notes.filter { note ->
            note.body.contains("[ ]") || note.body.contains("[x]", ignoreCase = true)
        }.sortedWith(
            compareByDescending<Note> { it.updatedAt }.thenByDescending { it.id ?: Long.MIN_VALUE }
        ).take(limit.coerceAtLeast(0))
    }
    fun observeDeleted(): Flow<List<Note>>
    fun observeTags(): Flow<List<Tag>>
    fun search(term: String): Flow<List<Note>>
    suspend fun getById(id: Long): Note?
    suspend fun upsert(note: Note): Note
    suspend fun createTag(name: String, colorArgb: Long): Tag
    suspend fun updateTag(tag: Tag): Tag
    suspend fun deleteTag(id: Long): Boolean
    suspend fun setPinned(id: Long, isPinned: Boolean): Boolean
    suspend fun setPinnedNotes(ids: List<Long>, isPinned: Boolean): Int {
        var changed = 0
        ids.distinct().forEach { id -> if (setPinned(id, isPinned)) changed++ }
        return changed
    }
    suspend fun changePinned(id: Long, isPinned: Boolean): PinChangeResult
    suspend fun undoPinned(change: PinChange): Boolean
    suspend fun softDelete(id: Long): Boolean
    suspend fun softDeleteNotes(ids: List<Long>): Int {
        var deleted = 0
        ids.distinct().forEach { id -> if (softDelete(id)) deleted++ }
        return deleted
    }
    suspend fun restoreDeleted(id: Long): Boolean
    suspend fun permanentlyDelete(id: Long): Boolean
    suspend fun emptyRecycleBin(): Int
    suspend fun createBackupSnapshot(): NotesBackupSnapshot
    suspend fun importBackup(snapshot: NotesBackupSnapshot): NotesBackupImportSummary
    suspend fun audioAttachments(noteId: Long): List<AudioAttachment> = emptyList()
    suspend fun imageAttachments(noteId: Long): List<ImageAttachment> = emptyList()
    fun observeOutgoingNoteLinks(sourceNoteId: Long): Flow<List<NoteLinkInfo>> = kotlinx.coroutines.flow.flowOf(emptyList())
    fun observeNoteBacklinks(targetNoteId: Long): Flow<List<NoteLinkInfo>> = kotlinx.coroutines.flow.flowOf(emptyList())
    fun observeNoteGraph(): Flow<NoteGraph> = kotlinx.coroutines.flow.flowOf(NoteGraph.EMPTY)
    suspend fun resolveNoteLinkTarget(targetNoteId: Long): NoteLinkTargetStatus? = null
    suspend fun saveAudioAttachment(noteId: Long, source: File, durationMs: Long, fileName: String): AudioAttachment =
        throw UnsupportedOperationException("语音附件存储不可用")
    suspend fun audioAttachmentFile(id: String): File? = null
    suspend fun deleteAudioAttachment(id: String): Boolean = false
    suspend fun saveImageAttachment(noteId: Long, source: InputStream, fileName: String, mimeType: String): ImageAttachment =
        throw UnsupportedOperationException("图片附件存储不可用")
    suspend fun imageAttachmentFile(id: String): File? = null
    suspend fun deleteImageAttachment(id: String): Boolean = false
}

class RoomNotesRepository(
    private val dao: NoteDao,
    attachmentDirectory: File? = null
) : NotesRepository {
    private val attachmentFiles = attachmentDirectory?.let(::AudioAttachmentFiles)
    private val imageAttachmentFiles = attachmentDirectory?.let { ImageAttachmentFiles(File(it, "image_attachments")) }
    private val pinMutex = Mutex()
    private val pinRevisions = mutableMapOf<Long, Long>()

    override fun observeAll(): Flow<List<Note>> =
        combine(dao.observeAll(), dao.observeTagAssignments()) { rows, assignments ->
            rows.withTags(assignments)
        }

    override fun observeRecentlyUpdated(limit: Int): Flow<List<Note>> =
        dao.observeRecentlyUpdated(limit.coerceAtLeast(0)).map { rows -> rows.map(NoteEntity::toNote) }

    override fun observeChecklistNotes(limit: Int): Flow<List<Note>> =
        dao.observeChecklistNotes(limit.coerceAtLeast(0)).map { rows -> rows.map(NoteEntity::toNote) }

    override fun observeDeleted(): Flow<List<Note>> =
        combine(dao.observeDeleted(), dao.observeTagAssignments()) { rows, assignments ->
            rows.withTags(assignments)
        }

    override fun observeTags(): Flow<List<Tag>> =
        dao.observeTags().map { rows -> rows.map(TagEntity::toTag) }

    override fun search(term: String): Flow<List<Note>> =
        if (term.isBlank()) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            combine(dao.search(escapeSqlLikeTerm(term.trim())), dao.observeTagAssignments()) { rows, assignments ->
                rows.withTags(assignments)
            }
        }

    override suspend fun getById(id: Long): Note? =
        dao.getById(id)?.toNote(dao.getTagsForNote(id).map(TagEntity::toTag))

    override fun observeOutgoingNoteLinks(sourceNoteId: Long): Flow<List<NoteLinkInfo>> =
        dao.observeOutgoingNoteLinks(sourceNoteId)

    override fun observeNoteBacklinks(targetNoteId: Long): Flow<List<NoteLinkInfo>> =
        dao.observeNoteBacklinks(targetNoteId)

    override fun observeNoteGraph(): Flow<NoteGraph> =
        combine(dao.observeGraphNotes(), dao.observeGraphLinks()) { notes, links ->
            NoteGraphBuilder.build(
                notes.map { NoteGraphSourceNote(it.id, it.title, it.isDeleted) },
                links
            )
        }.flowOn(Dispatchers.Default)

    override suspend fun resolveNoteLinkTarget(targetNoteId: Long): NoteLinkTargetStatus? =
        dao.getAnyNoteById(targetNoteId)?.let { NoteLinkTargetStatus(it.id, it.title, it.isDeleted) }

    override suspend fun createBackupSnapshot(): NotesBackupSnapshot {
        val snapshot = dao.createBackupSnapshot()
        if (snapshot.attachments.isEmpty() && snapshot.imageAttachments.isEmpty()) return snapshot
        val attachmentRows = dao.getAllAudioAttachments().associateBy(AudioAttachmentEntity::id)
        val imageRows = dao.getAllImageAttachments().associateBy(ImageAttachmentEntity::id)
        val totalCount = attachmentRows.size + imageRows.size
        require(totalCount <= AudioAttachmentFiles.MAX_BACKUP_ATTACHMENTS) {
            "音频与图片附件合计超过 ${AudioAttachmentFiles.MAX_BACKUP_ATTACHMENTS} 个，暂不支持 ZIP 备份"
        }
        val totalBytes = attachmentRows.values.sumOf(AudioAttachmentEntity::byteCount) +
            imageRows.values.sumOf(ImageAttachmentEntity::byteCount)
        require(totalBytes <= AudioAttachmentFiles.MAX_TOTAL_BACKUP_BYTES) {
            "音频与图片附件备份总大小超过 24 MB，暂不支持 ZIP 备份"
        }
        val audioFiles = checkNotNull(attachmentFiles) { "录音文件存储未配置" }
        val imageFiles = checkNotNull(imageAttachmentFiles) { "图片文件存储未配置" }
        return snapshot.copy(
            attachments = snapshot.attachments.map { metadata ->
                val row = checkNotNull(attachmentRows[metadata.id])
                metadata.copy(bytes = audioFiles.read(row))
            },
            imageAttachments = snapshot.imageAttachments.map { metadata ->
                val row = checkNotNull(imageRows[metadata.id])
                metadata.copy(bytes = imageFiles.read(row))
            }
        )
    }

    override suspend fun importBackup(snapshot: NotesBackupSnapshot): NotesBackupImportSummary = pinMutex.withLock {
        val files = if (snapshot.attachments.isEmpty()) null else checkNotNull(attachmentFiles) {
            "录音文件存储未配置"
        }
        val imageFiles = if (snapshot.imageAttachments.isEmpty()) null else checkNotNull(imageAttachmentFiles) {
            "图片文件存储未配置"
        }
        if (snapshot.attachments.isNotEmpty()) {
            require(snapshot.attachments.all { attachment -> snapshot.notes.any { it.id == attachment.noteId } }) {
                "备份附件引用了不存在的笔记"
            }
            snapshot.attachments.forEach { attachment ->
                require(attachment.bytes.size.toLong() == attachment.byteCount) { "备份录音大小校验失败" }
            }
        }
        if (snapshot.imageAttachments.isNotEmpty()) {
            require(snapshot.imageAttachments.all { attachment -> snapshot.notes.any { it.id == attachment.noteId } }) {
                "备份图片附件引用了不存在的笔记"
            }
            snapshot.imageAttachments.forEach { attachment ->
                require(attachment.bytes.size.toLong() == attachment.byteCount) { "备份图片大小校验失败" }
            }
        }
        val priorIds = dao.getAllNotesForBackup().mapTo(mutableSetOf(), NoteEntity::id)
        val stagedRows = mutableListOf<AudioAttachmentEntity>()
        val stagedImageRows = mutableListOf<ImageAttachmentEntity>()
        var databaseCommitted = false
        try {
            snapshot.attachments.forEach { attachment ->
                stagedRows += checkNotNull(files).storeBackup(attachment.noteId, attachment)
            }
            snapshot.imageAttachments.forEach { attachment ->
                stagedImageRows += checkNotNull(imageFiles).storeBackup(attachment.noteId, attachment)
            }
            val outcome = dao.importBackup(
                snapshot.copy(attachments = emptyList(), imageAttachments = emptyList()),
                stagedRows,
                stagedImageRows
            )
            databaseCommitted = true
            dao.getAllNotesForBackup().asSequence()
                .filterNot { it.id in priorIds }
                .forEach { nextPinRevision(it.id) }
            cleanupOrphanAudioFiles()
            cleanupOrphanImageFiles()
            outcome.summary
        } catch (error: Exception) {
            if (!databaseCommitted) {
                stagedRows.forEach { row -> runCatching { files?.delete(row) } }
                stagedImageRows.forEach { row -> runCatching { imageFiles?.delete(row) } }
            }
            throw error
        }
    }

    override suspend fun audioAttachments(noteId: Long): List<AudioAttachment> =
        dao.getAudioAttachmentsForNote(noteId).map(AudioAttachmentEntity::toAudioAttachment)

    override suspend fun saveAudioAttachment(
        noteId: Long,
        source: File,
        durationMs: Long,
        fileName: String
    ): AudioAttachment {
        checkNotNull(dao.getById(noteId)) { "笔记已删除或不存在" }
        val files = checkNotNull(attachmentFiles) { "录音文件存储未配置" }
        val row = files.storeRecording(noteId, source, durationMs, fileName)
        try {
            dao.insertAudioAttachment(row)
        } catch (error: Exception) {
            files.delete(row)
            throw error
        }
        return row.toAudioAttachment()
    }

    override suspend fun audioAttachmentFile(id: String): File? {
        val row = dao.getAudioAttachment(id) ?: return null
        val file = checkNotNull(attachmentFiles) { "录音文件存储未配置" }.resolve(row.relativePath)
        return file.takeIf(File::isFile)
    }

    override suspend fun deleteAudioAttachment(id: String): Boolean {
        val row = dao.getAudioAttachment(id) ?: return false
        if (dao.deleteAudioAttachment(id) == 0) return false
        val removed = checkNotNull(attachmentFiles) { "录音文件存储未配置" }.delete(row)
        cleanupOrphanAudioFiles()
        return removed
    }

    override suspend fun imageAttachments(noteId: Long): List<ImageAttachment> =
        dao.getImageAttachmentsForNote(noteId).map(ImageAttachmentEntity::toImageAttachment)

    override suspend fun saveImageAttachment(
        noteId: Long,
        source: InputStream,
        fileName: String,
        mimeType: String
    ): ImageAttachment {
        checkNotNull(dao.getById(noteId)) { "笔记已删除或不存在" }
        val files = checkNotNull(imageAttachmentFiles) { "图片文件存储未配置" }
        val row = files.store(noteId, source, fileName, mimeType)
        try {
            dao.insertImageAttachment(row)
        } catch (error: Exception) {
            files.delete(row)
            throw error
        }
        return row.toImageAttachment()
    }

    override suspend fun imageAttachmentFile(id: String): File? {
        val row = dao.getImageAttachment(id) ?: return null
        val file = checkNotNull(imageAttachmentFiles) { "图片文件存储未配置" }.resolve(row.relativePath)
        return file.takeIf(File::isFile)
    }

    override suspend fun deleteImageAttachment(id: String): Boolean {
        val row = dao.getImageAttachment(id) ?: return false
        if (dao.deleteImageAttachment(id) == 0) return false
        val removed = checkNotNull(imageAttachmentFiles) { "图片文件存储未配置" }.delete(row)
        cleanupOrphanImageFiles()
        return removed
    }

    override suspend fun upsert(note: Note): Note = pinMutex.withLock {
        require(note.customColorArgb == null || isOpaqueArgb(note.customColorArgb)) { "无效的笔记颜色" }
        val candidates = dao.getActiveNotesForLinkCandidates().map { NoteLinkCandidate(it.id, it.title) }
        val savedBody = NoteLinkSyntax.resolveUniqueTitleReferences(note.body, candidates)
        val savedNote = note.copy(body = savedBody)
        val tagIds = resolveTagIds(note.tags)
        val linkReferences = NoteLinkSyntax.extract(savedBody)
        val noteId = note.id
        if (noteId == null) {
            val id = dao.insertNoteWithRelationships(savedNote.toEntity(), tagIds, linkReferences)
            nextPinRevision(id)
            return@withLock checkNotNull(dao.getById(id)).toNote(dao.getTagsForNote(id).map(TagEntity::toTag))
        }

        val existing = dao.getById(noteId) ?: throw NoteUnavailableException(noteId)
        if (!dao.updateActiveNoteWithRelationships(savedNote.toEntity(), tagIds, linkReferences)) {
            throw NoteUnavailableException(noteId)
        }
        existing.copy(
            title = note.title,
            body = savedBody,
            updatedAt = note.updatedAt,
            colorKey = note.colorKey,
            customColorArgb = note.customColorArgb,
            isArchived = note.isArchived,
            contentFormat = note.contentFormat
        ).toNote(dao.getTagsForNote(noteId).map(TagEntity::toTag))
    }

    override suspend fun createTag(name: String, colorArgb: Long): Tag {
        val normalizedName = normalizeTagName(name)
        require(isOpaqueArgb(colorArgb)) { "无效的标签颜色" }
        check(dao.findTagByName(normalizedName) == null) { "已有同名标签" }
        val id = dao.insertTag(TagEntity(name = normalizedName, colorArgb = colorArgb))
        return checkNotNull(dao.getTagById(id)).toTag()
    }

    override suspend fun updateTag(tag: Tag): Tag {
        val id = requireNotNull(tag.id) { "标签尚未保存" }
        val normalizedName = normalizeTagName(tag.name)
        require(isOpaqueArgb(tag.colorArgb)) { "无效的标签颜色" }
        val sameNameTag = dao.findTagByName(normalizedName)
        check(sameNameTag == null || sameNameTag.id == id) { "已有同名标签" }
        check(dao.updateTag(id, normalizedName, tag.colorArgb) > 0) { "标签已不存在" }
        return checkNotNull(dao.getTagById(id)).toTag()
    }

    override suspend fun deleteTag(id: Long): Boolean = dao.deleteTag(id) > 0

    override suspend fun setPinned(id: Long, isPinned: Boolean): Boolean = pinMutex.withLock {
        val existing = dao.getById(id) ?: return@withLock false
        val succeeded = existing.isPinned == isPinned || dao.setPinned(id, isPinned) > 0
        if (succeeded) nextPinRevision(id)
        succeeded
    }

    override suspend fun setPinnedNotes(ids: List<Long>, isPinned: Boolean): Int = pinMutex.withLock {
        val distinctIds = ids.distinct()
        if (distinctIds.isEmpty()) return@withLock 0
        val activeIds = distinctIds.filter { dao.getById(it) != null }
        val updated = dao.setPinnedForNotes(activeIds, isPinned)
        activeIds.forEach(::nextPinRevision)
        updated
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

    override suspend fun softDeleteNotes(ids: List<Long>): Int = pinMutex.withLock {
        val distinctIds = ids.distinct()
        if (distinctIds.isEmpty()) return@withLock 0
        val activeIds = distinctIds.filter { dao.getById(it) != null }
        val deleted = dao.softDeleteNotes(activeIds)
        activeIds.forEach(::nextPinRevision)
        deleted
    }

    override suspend fun restoreDeleted(id: Long): Boolean = pinMutex.withLock {
        val restored = dao.restoreDeleted(id) > 0
        if (restored) nextPinRevision(id)
        restored
    }

    override suspend fun permanentlyDelete(id: Long): Boolean = pinMutex.withLock {
        val deleted = dao.permanentlyDelete(id) > 0
        if (deleted) {
            nextPinRevision(id)
            cleanupOrphanAudioFiles()
            cleanupOrphanImageFiles()
        }
        deleted
    }

    override suspend fun emptyRecycleBin(): Int = pinMutex.withLock {
        val deletedCount = dao.emptyRecycleBin()
        if (deletedCount > 0) {
            cleanupOrphanAudioFiles()
            cleanupOrphanImageFiles()
        }
        deletedCount
    }

    private suspend fun cleanupOrphanAudioFiles() {
        attachmentFiles?.deleteUnreferenced(dao.getAllAudioAttachmentPaths().toSet())
    }

    private suspend fun cleanupOrphanImageFiles() {
        imageAttachmentFiles?.deleteUnreferenced(dao.getAllImageAttachmentPaths().toSet())
    }

    private suspend fun resolveTagIds(tags: List<Tag>): List<Long> {
        val ids = tags.mapNotNull(Tag::id).distinct()
        return if (ids.isEmpty()) emptyList() else dao.getTagsByIds(ids).map(TagEntity::id)
    }

    private fun nextPinRevision(id: Long): Long =
        ((pinRevisions[id] ?: 0L) + 1L).also { pinRevisions[id] = it }
}

internal fun escapeSqlLikeTerm(term: String): String =
    term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

private fun normalizeTagName(name: String): String = name.trim().also {
    require(it.isNotEmpty()) { "标签名称不能为空" }
    require(it.length <= 40) { "标签名称不能超过 40 个字符" }
}

private fun isOpaqueArgb(colorArgb: Long): Boolean = colorArgb in 0xFF000000L..0xFFFFFFFFL

private fun List<NoteEntity>.withTags(assignments: List<NoteTagAssignment>): List<Note> {
    val tagsByNote = assignments.groupBy(NoteTagAssignment::noteId)
    return map { row ->
        val tags = tagsByNote[row.id].orEmpty().map { assignment ->
            Tag(id = assignment.tagId, name = assignment.tagName, colorArgb = assignment.colorArgb)
        }
        row.toNote(tags)
    }
}

private fun TagEntity.toTag() = Tag(id = id, name = name, colorArgb = colorArgb)

private fun AudioAttachmentEntity.toAudioAttachment() = AudioAttachment(
    id = id,
    noteId = noteId,
    fileName = fileName,
    mimeType = mimeType,
    byteCount = byteCount,
    durationMs = durationMs,
    createdAt = createdAt
)

private fun ImageAttachmentEntity.toImageAttachment() = ImageAttachment(
    id = id,
    noteId = noteId,
    fileName = fileName,
    mimeType = mimeType,
    byteCount = byteCount,
    createdAt = createdAt
)

private fun NoteEntity.toNote(tags: List<Tag> = emptyList()) = Note(
    id = id,
    title = title,
    body = body,
    updatedAt = updatedAt,
    createdAt = createdAt,
    isPinned = isPinned,
    colorKey = colorKey,
    tags = tags,
    customColorArgb = customColorArgb,
    isArchived = isArchived,
    contentFormat = contentFormat
)

private fun Note.toEntity() = NoteEntity(
    id = id ?: 0,
    title = title,
    body = body,
    updatedAt = updatedAt,
    createdAt = createdAt,
    isPinned = isPinned,
    colorKey = colorKey,
    customColorArgb = customColorArgb,
    isArchived = isArchived,
    contentFormat = contentFormat
)

class NotesApplication : android.app.Application() {
    val repository: NotesRepository by lazy {
        val database = Room.databaseBuilder<NotesDatabase>(applicationContext, "ayato-notes.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
            .setDriver(AndroidSQLiteDriver())
            .build()
        RoomNotesRepository(database.noteDao(), File(applicationContext.filesDir, "attachments"))
    }
}
