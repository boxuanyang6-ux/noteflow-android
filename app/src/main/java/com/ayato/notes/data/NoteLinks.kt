package com.ayato.notes.data

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import java.util.Locale

/** One stable note-to-note edge. The target is intentionally not a foreign key so deleted targets remain diagnosable. */
@Entity(
    tableName = "note_links",
    primaryKeys = ["source_note_id", "target_note_id"],
    indices = [Index(value = ["target_note_id"])],
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_note_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class NoteLinkEntity(
    @ColumnInfo(name = "source_note_id") val sourceNoteId: Long,
    @ColumnInfo(name = "target_note_id") val targetNoteId: Long,
    @ColumnInfo(name = "target_title") val targetTitle: String
)

data class NoteLinkCandidate(val id: Long, val title: String)

data class NoteLinkInfo(
    @ColumnInfo(name = "source_note_id") val sourceNoteId: Long,
    @ColumnInfo(name = "target_note_id") val targetNoteId: Long,
    @ColumnInfo(name = "target_title_at_link") val targetTitleAtLink: String,
    @ColumnInfo(name = "source_title") val sourceTitle: String?,
    @ColumnInfo(name = "resolved_target_title") val resolvedTargetTitle: String?,
    @ColumnInfo(name = "target_is_deleted") val targetIsDeleted: Boolean?
)

data class NoteLinkTargetStatus(
    val id: Long,
    val title: String,
    val isDeleted: Boolean
)

data class NoteLinkReference(val targetNoteId: Long, val targetTitle: String)

/**
 * NoteFlow's editable Markdown extension. Explicit picker links store a numeric note ID; plain [[Title]]
 * references are converted only when exactly one active note currently has that title.
 */
internal object NoteLinkSyntax {
    private val stablePattern = Regex("\\[\\[note:([1-9]\\d*)\\|([^\\]\\r\\n]*)]]")
    private val titlePattern = Regex("\\[\\[([^\\]\\r\\n]+)]]")
    private val uriPattern = Regex("^noteflow://note/([1-9]\\d*)$")

    fun format(targetNoteId: Long, title: String): String {
        require(targetNoteId > 0) { "笔记 ID 无效" }
        val label = title
            .replace('[', ' ')
            .replace(']', ' ')
            .replace('|', ' ')
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
            .ifEmpty { "无标题" }
        return "[[note:$targetNoteId|$label]]"
    }

    fun extract(body: String): List<NoteLinkReference> = stablePattern.findAll(body)
        .mapNotNull { match ->
            val id = match.groupValues[1].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            NoteLinkReference(id, match.groupValues[2].trim().ifEmpty { "无标题" })
        }
        .distinctBy(NoteLinkReference::targetNoteId)
        .toList()

    fun resolveUniqueTitleReferences(body: String, candidates: List<NoteLinkCandidate>): String {
        val candidatesByTitle = candidates
            .filter { it.id > 0 && it.title.isNotBlank() }
            .groupBy { normalizeTitle(it.title) }
        return titlePattern.replace(body) { match ->
            val title = match.groupValues[1].trim()
            if (title.startsWith("note:", ignoreCase = true)) return@replace match.value
            val matchingNotes = candidatesByTitle[normalizeTitle(title)].orEmpty()
            if (matchingNotes.size == 1) format(matchingNotes.single().id, matchingNotes.single().title) else match.value
        }
    }

    fun remapTargetIds(body: String, idMappings: Map<Long, Long>): String = stablePattern.replace(body) { match ->
        val oldId = match.groupValues[1].toLongOrNull() ?: return@replace match.value
        val newId = idMappings[oldId] ?: return@replace match.value
        format(newId, match.groupValues[2])
    }

    fun uriFor(targetNoteId: Long): String {
        require(targetNoteId > 0) { "笔记 ID 无效" }
        return "noteflow://note/$targetNoteId"
    }

    fun noteIdFromUri(uri: String): Long? {
        val match = uriPattern.matchEntire(uri) ?: return null
        return match.groupValues[1].toLongOrNull()?.takeIf { it > 0 }
    }

    private fun normalizeTitle(title: String): String = title.trim().lowercase(Locale.ROOT)
}
