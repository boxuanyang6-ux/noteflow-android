package com.ayato.notes.widgets

import com.ayato.notes.data.Note
import com.ayato.notes.ui.ChecklistText

internal data class WidgetTodoItem(
    val noteId: Long,
    val noteTitle: String,
    val lineIndex: Int,
    val text: String
)

internal object NoteWidgetData {
    fun recentNotes(notes: List<Note>, limit: Int): List<Note> =
        notes.sortedWith(
            compareByDescending<Note> { it.updatedAt }
                .thenByDescending { it.id ?: Long.MIN_VALUE }
        ).take(limit.coerceAtLeast(0))

    fun pendingTodos(notes: List<Note>, limit: Int): List<WidgetTodoItem> {
        if (limit <= 0) return emptyList()
        return recentNotes(notes, notes.size).flatMap { note ->
            val noteId = note.id ?: return@flatMap emptyList()
            ChecklistText.entries(note.body)
                .asSequence()
                .filterNot { it.checked }
                .map { entry ->
                    WidgetTodoItem(
                        noteId = noteId,
                        noteTitle = note.title.ifBlank { "未命名笔记" },
                        lineIndex = entry.lineIndex,
                        text = entry.text.ifBlank { "待办事项" }
                    )
                }
                .toList()
        }.take(limit)
    }
}
