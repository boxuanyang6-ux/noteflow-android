package com.ayato.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChecklistTextTest {
    @Test
    fun appendsChecklistItemWithoutLosingExistingBodyOrTrailingNewline() {
        assertEquals("- [ ] ", ChecklistText.appendItem(""))
        assertEquals("Notes\n- [ ] ", ChecklistText.appendItem("Notes"))
        assertEquals("Notes\n- [ ] ", ChecklistText.appendItem("Notes\n"))
    }

    @Test
    fun parsesAndTogglesMarkdownCheckboxesWithoutChangingOtherLines() {
        val body = "Today\n- [ ] Buy milk\n  1. [X] Pack bag\nPlain text"

        assertEquals(
            listOf(
                ChecklistEntry(lineIndex = 1, text = "Buy milk", checked = false),
                ChecklistEntry(lineIndex = 2, text = "Pack bag", checked = true)
            ),
            ChecklistText.entries(body)
        )
        assertEquals(
            "Today\n- [x] Buy milk\n  1. [X] Pack bag\nPlain text",
            ChecklistText.toggleLine(body, 1)
        )
        assertEquals(
            "Today\n- [ ] Buy milk\n  1. [ ] Pack bag\nPlain text",
            ChecklistText.toggleLine(body, 2)
        )
    }

    @Test
    fun doesNotToggleNonChecklistLinesOrInvalidIndexes() {
        val body = "Plain text\n- ordinary bullet"

        assertNull(ChecklistText.toggleLine(body, 0))
        assertNull(ChecklistText.toggleLine(body, 1))
        assertNull(ChecklistText.toggleLine(body, 2))
    }
}
