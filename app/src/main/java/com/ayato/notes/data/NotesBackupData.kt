package com.ayato.notes.data

data class NotesBackupTag(
    val id: Long,
    val name: String,
    val colorArgb: Long
)

data class NotesBackupNote(
    val id: Long,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isPinned: Boolean,
    val isDeleted: Boolean,
    val colorKey: Int,
    val customColorArgb: Long?,
    val tagIds: List<Long>,
    val isArchived: Boolean = false,
    val contentFormat: String = "markdown"
)

data class NotesBackupSnapshot(
    val notes: List<NotesBackupNote>,
    val tags: List<NotesBackupTag>,
    val attachments: List<NotesBackupAttachment> = emptyList(),
    val imageAttachments: List<NotesBackupImageAttachment> = emptyList()
)

data class NotesBackupImportSummary(
    val importedNotes: Int,
    val duplicateNotesSkipped: Int,
    val reassignedNoteIds: Int,
    val importedTags: Int,
    val reusedTags: Int,
    val renamedTags: Int,
    val importedAttachments: Int = 0,
    val skippedAttachments: Int = 0,
    val importedImageAttachments: Int = 0,
    val skippedImageAttachments: Int = 0
)

data class NotesBackupImportOutcome(
    val summary: NotesBackupImportSummary,
    val noteIdMappings: Map<Long, Long>
)

internal data class NoteContentKey(val title: String, val body: String)

internal fun noteContentKey(title: String, body: String): NoteContentKey = NoteContentKey(
    title = title.trim(),
    body = body.replace("\r\n", "\n").replace('\r', '\n').trimEnd()
)

internal fun hasSameNoteContent(
    firstTitle: String,
    firstBody: String,
    secondTitle: String,
    secondBody: String
): Boolean = noteContentKey(firstTitle, firstBody) == noteContentKey(secondTitle, secondBody)
