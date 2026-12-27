package com.ayato.notes.widgets

import com.ayato.notes.data.Note
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteWidgetDataTest {
    @Test
    fun recentNotesAreOrderedByMostRecentlyUpdatedAndLimited() {
        val oldest = note(id = 1, updatedAt = 10, body = "old")
        val newest = note(id = 2, updatedAt = 30, body = "new")
        val middle = note(id = 3, updatedAt = 20, body = "middle")

        assertEquals(
            listOf(newest, middle),
            NoteWidgetData.recentNotes(listOf(oldest, newest, middle), limit = 2)
        )
    }

    @Test
    fun pendingTodosReuseChecklistLinesAndSkipCompletedItems() {
        val older = note(
            id = 1,
            updatedAt = 10,
            title = "旧笔记",
            body = "说明\n- [ ] 旧事项"
        )
        val newer = note(
            id = 2,
            updatedAt = 20,
            title = "今天",
            body = "- [x] 已完成\n1. [ ] 买菜\n* [ ] 写总结"
        )

        val todos = NoteWidgetData.pendingTodos(listOf(older, newer), limit = 10)

        assertEquals(
            listOf(
                WidgetTodoItem(noteId = 2, noteTitle = "今天", lineIndex = 1, text = "买菜"),
                WidgetTodoItem(noteId = 2, noteTitle = "今天", lineIndex = 2, text = "写总结"),
                WidgetTodoItem(noteId = 1, noteTitle = "旧笔记", lineIndex = 1, text = "旧事项")
            ),
            todos
        )
    }

    @Test
    fun pendingTodosHonorTheVisibleItemLimit() {
        val note = note(
            id = 9,
            updatedAt = 1,
            body = "- [ ] A\n- [ ] B\n- [ ] C"
        )

        assertEquals(listOf("A"), NoteWidgetData.pendingTodos(listOf(note), limit = 1).map { it.text })
        assertEquals(emptyList<WidgetTodoItem>(), NoteWidgetData.pendingTodos(listOf(note), limit = 0))
    }

    private fun note(
        id: Long,
        updatedAt: Long,
        body: String,
        title: String = ""
    ) = Note(
        id = id,
        title = title,
        body = body,
        updatedAt = updatedAt,
        createdAt = updatedAt
    )
}
