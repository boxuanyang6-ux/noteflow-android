package com.ayato.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorNavigationTest {
    @Test
    fun returningFromAnEditorOpenedFromSearchReturnsToSearch() {
        assertEquals(AppScreen.SEARCH, editorBackTarget(AppScreen.SEARCH))
    }

    @Test
    fun returningFromAnEditorOpenedFromTheListReturnsToTheList() {
        assertEquals(AppScreen.NOTES, editorBackTarget(AppScreen.NOTES))
    }

    @Test
    fun returningFromAnEditorOpenedFromTimelineReturnsToTimeline() {
        assertEquals(AppScreen.TIMELINE, editorBackTarget(AppScreen.TIMELINE))
    }

    @Test
    fun searchOriginUsesSearchResultsBackLabel() {
        assertEquals("返回搜索结果", editorBackLabel(AppScreen.SEARCH))
    }

    @Test
    fun listOriginUsesNotesListBackLabel() {
        assertEquals("返回笔记列表", editorBackLabel(AppScreen.NOTES))
    }

    @Test
    fun timelineOriginUsesTimelineBackLabel() {
        assertEquals("返回时间轴", editorBackLabel(AppScreen.TIMELINE))
    }
}
