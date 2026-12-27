package com.ayato.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteLinkSyntaxTest {
    @Test
    fun autoLinksOnlyAnUnambiguousExistingTitle() {
        val body = "See [[Unique]] and [[Duplicate]]."
        val candidates = listOf(
            NoteLinkCandidate(7, "Unique"),
            NoteLinkCandidate(8, "Duplicate"),
            NoteLinkCandidate(9, "duplicate")
        )

        val resolved = NoteLinkSyntax.resolveUniqueTitleReferences(body, candidates)

        assertEquals("See [[note:7|Unique]] and [[Duplicate]].", resolved)
        assertEquals(listOf(NoteLinkReference(7, "Unique")), NoteLinkSyntax.extract(resolved))
    }

    @Test
    fun explicitIdLinksRemainStableAcrossDisplayTitleChanges() {
        val storedBody = "Related: ${NoteLinkSyntax.format(41, "Old title")}."
        val renamedTarget = NoteLinkCandidate(41, "New title")

        val resolved = NoteLinkSyntax.resolveUniqueTitleReferences(storedBody, listOf(renamedTarget))

        assertEquals(storedBody, resolved)
        assertEquals(listOf(NoteLinkReference(41, "Old title")), NoteLinkSyntax.extract(resolved))
    }

    @Test
    fun restoresRewriteOnlyIdsWithKnownLocalMappings() {
        val body = "[[note:1|Target]] and [[note:500|External]]."

        val restored = NoteLinkSyntax.remapTargetIds(body, mapOf(1L to 25L))

        assertEquals("[[note:25|Target]] and [[note:500|External]].", restored)
        assertTrue(NoteLinkSyntax.extract(restored).map(NoteLinkReference::targetNoteId).contains(25L))
    }

    @Test
    fun noteUriParsingRejectsExternalOrMalformedUris() {
        assertEquals(12L, NoteLinkSyntax.noteIdFromUri(NoteLinkSyntax.uriFor(12)))
        assertNull(NoteLinkSyntax.noteIdFromUri("https://example.com/noteflow://note/12"))
        assertNull(NoteLinkSyntax.noteIdFromUri("noteflow://note/0"))
        assertNull(NoteLinkSyntax.noteIdFromUri("noteflow://note/12?extra=1"))
    }
}
