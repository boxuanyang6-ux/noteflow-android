package com.ayato.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteGraphBuilderTest {
    @Test
    fun isolatedNotesRemainVisibleWithoutEdges() {
        val graph = NoteGraphBuilder.build(
            notes = listOf(
                NoteGraphSourceNote(id = 12, title = "独立笔记", isDeleted = false),
                NoteGraphSourceNote(id = 4, title = "另一个孤立笔记", isDeleted = false)
            ),
            links = emptyList()
        )

        assertEquals(setOf(4L, 12L), graph.nodes.map(NoteGraphNode::id).toSet())
        assertTrue(graph.edges.isEmpty())
    }

    @Test
    fun directedCyclesAndSelfLinksKeepTheirStableIdDirection() {
        val links = listOf(
            NoteLinkEntity(sourceNoteId = 1, targetNoteId = 2, targetTitle = "B"),
            NoteLinkEntity(sourceNoteId = 2, targetNoteId = 1, targetTitle = "A"),
            NoteLinkEntity(sourceNoteId = 1, targetNoteId = 1, targetTitle = "A")
        )
        val graph = NoteGraphBuilder.build(
            notes = listOf(
                NoteGraphSourceNote(1, "A", isDeleted = false),
                NoteGraphSourceNote(2, "B", isDeleted = false)
            ),
            links = links
        )

        assertEquals(
            listOf(NoteGraphEdge(1, 1), NoteGraphEdge(1, 2), NoteGraphEdge(2, 1)),
            graph.edges
        )
        assertEquals(setOf(1L, 2L), graph.nodes.map(NoteGraphNode::id).toSet())
    }

    @Test
    fun everyEdgeEndpointHasANodeAndMissingSourcesAreIgnored() {
        val graph = NoteGraphBuilder.build(
            notes = listOf(NoteGraphSourceNote(5, "來源", isDeleted = false)),
            links = listOf(
                NoteLinkEntity(sourceNoteId = 5, targetNoteId = 99, targetTitle = "已刪除目標"),
                NoteLinkEntity(sourceNoteId = 88, targetNoteId = 5, targetTitle = "來源")
            )
        )

        val ids = graph.nodes.map(NoteGraphNode::id).toSet()
        assertEquals(setOf(5L, 99L), ids)
        assertEquals(listOf(NoteGraphEdge(5, 99)), graph.edges)
        assertTrue(graph.edges.all { it.sourceNoteId in ids && it.targetNoteId in ids })
        assertTrue(graph.nodes.single { it.id == 99L }.isMissing)
    }

    @Test
    fun softDeleteAndRestoreChangeNodeStatusWithoutChangingStableEdges() {
        val links = listOf(NoteLinkEntity(sourceNoteId = 1, targetNoteId = 2, targetTitle = "目標"))
        val active = NoteGraphBuilder.build(
            notes = listOf(
                NoteGraphSourceNote(1, "來源", isDeleted = false),
                NoteGraphSourceNote(2, "目標", isDeleted = false)
            ),
            links = links
        )
        val inTrash = NoteGraphBuilder.build(
            notes = listOf(
                NoteGraphSourceNote(1, "來源", isDeleted = false),
                NoteGraphSourceNote(2, "目標", isDeleted = true)
            ),
            links = links
        )
        val restored = NoteGraphBuilder.build(
            notes = listOf(
                NoteGraphSourceNote(1, "來源", isDeleted = false),
                NoteGraphSourceNote(2, "目標", isDeleted = false)
            ),
            links = links
        )

        assertFalse(active.nodes.single { it.id == 2L }.isDeleted)
        assertTrue(inTrash.nodes.single { it.id == 2L }.isDeleted)
        assertFalse(restored.nodes.single { it.id == 2L }.isDeleted)
        assertEquals(active.edges, inTrash.edges)
        assertEquals(inTrash.edges, restored.edges)
    }

    @Test
    fun permanentlyDeletedTargetRemainsAnExplicitMissingNode() {
        val graph = NoteGraphBuilder.build(
            notes = listOf(NoteGraphSourceNote(1, "来源", isDeleted = false)),
            links = listOf(NoteLinkEntity(sourceNoteId = 1, targetNoteId = 7, targetTitle = "旧标题"))
        )
        val missingTarget = graph.nodes.single { it.id == 7L }

        assertEquals("旧标题", missingTarget.title)
        assertTrue(missingTarget.isMissing)
        assertFalse(missingTarget.isDeleted)
        assertEquals(listOf(NoteGraphEdge(1, 7)), graph.edges)
    }
}
