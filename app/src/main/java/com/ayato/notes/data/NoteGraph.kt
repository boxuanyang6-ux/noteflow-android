package com.ayato.notes.data

import java.util.Locale

data class NoteGraphSourceNote(
    val id: Long,
    val title: String,
    val isDeleted: Boolean
)

data class NoteGraphNode(
    val id: Long,
    val title: String,
    val isDeleted: Boolean = false,
    val isMissing: Boolean = false
)

data class NoteGraphEdge(
    val sourceNoteId: Long,
    val targetNoteId: Long
)

data class NoteGraph(
    val nodes: List<NoteGraphNode>,
    val edges: List<NoteGraphEdge>
) {
    companion object {
        val EMPTY = NoteGraph(emptyList(), emptyList())
    }
}

/** Builds the graph from the same stable-ID rows that power internal links and backlinks. */
internal object NoteGraphBuilder {
    fun build(notes: List<NoteGraphSourceNote>, links: List<NoteLinkEntity>): NoteGraph {
        val nodesById = linkedMapOf<Long, NoteGraphNode>()
        notes.asSequence()
            .filter { it.id > 0L }
            .sortedWith(compareBy<NoteGraphSourceNote> { it.id }.thenBy { it.title })
            .forEach { note ->
                nodesById.putIfAbsent(
                    note.id,
                    NoteGraphNode(
                        id = note.id,
                        title = note.title.ifBlank { "无标题" },
                        isDeleted = note.isDeleted
                    )
                )
            }

        val validLinks = links.asSequence()
            .filter { it.sourceNoteId > 0L && it.targetNoteId > 0L && it.sourceNoteId in nodesById }
            .sortedWith(compareBy<NoteLinkEntity> { it.sourceNoteId }.thenBy { it.targetNoteId }.thenBy { it.targetTitle })
            .distinctBy { it.sourceNoteId to it.targetNoteId }
            .toList()

        validLinks.forEach { link ->
            if (link.targetNoteId !in nodesById) {
                nodesById[link.targetNoteId] = NoteGraphNode(
                    id = link.targetNoteId,
                    title = link.targetTitle.ifBlank { "已永久删除的笔记" },
                    isMissing = true
                )
            }
        }

        val sortedNodes = nodesById.values.sortedWith(
            compareBy<NoteGraphNode> { it.title.lowercase(Locale.ROOT) }.thenBy { it.id }
        )
        val sortedEdges = validLinks.map { link ->
            NoteGraphEdge(sourceNoteId = link.sourceNoteId, targetNoteId = link.targetNoteId)
        }
        return NoteGraph(nodes = sortedNodes, edges = sortedEdges)
    }
}
