package com.ayato.notes.data

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "image_attachments",
    indices = [Index(value = ["note_id"])],
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["note_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ImageAttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "note_id") val noteId: Long,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "byte_count") val byteCount: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "sha256") val sha256: String
)

data class ImageAttachment(
    val id: String,
    val noteId: Long,
    val fileName: String,
    val mimeType: String,
    val byteCount: Long,
    val createdAt: Long
)

data class NotesBackupImageAttachment(
    val id: String,
    val noteId: Long,
    val fileName: String,
    val mimeType: String,
    val byteCount: Long,
    val createdAt: Long,
    val sha256: String,
    val bytes: ByteArray
)
