package com.ayato.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownEditorTest {
    @Test
    fun inlineFormattingAndLinkWrapOnlyTheSelectedText() {
        assertEquals("**note**", MarkdownEditorActions.bold("note", 0, 4).text)
        assertEquals("*note*", MarkdownEditorActions.italic("note", 0, 4).text)
        assertEquals("~~note~~", MarkdownEditorActions.strikethrough("note", 0, 4).text)
        val link = MarkdownEditorActions.link("Open", 0, 4)
        assertEquals("[Open](https://)", link.text)
        assertEquals(1, link.selectionStart)
        assertEquals(5, link.selectionEnd)
    }

    @Test
    fun emptyInlineSelectionLeavesCaretBetweenFormattingDelimiters() {
        val bold = MarkdownEditorActions.bold("text", 2, 2)
        assertEquals("te****xt", bold.text)
        assertEquals(4, bold.selectionStart)
        assertEquals(4, bold.selectionEnd)
    }

    @Test
    fun headingLevelsAndQuoteListCommandsTransformSelectedLines() {
        assertEquals("### First\n### Second", MarkdownEditorActions.heading("First\nSecond", 0, 12, 3).text)
        assertEquals("> First\n> Second", MarkdownEditorActions.quote("First\nSecond", 0, 12).text)
        assertEquals("- First\n- Second", MarkdownEditorActions.unorderedList("First\nSecond", 0, 12).text)
        assertEquals("1. First\n2. Second", MarkdownEditorActions.orderedList("First\nSecond", 0, 12).text)
        assertEquals("First\nSecond", MarkdownEditorActions.quote("> First\n> Second", 0, 18).text)
    }

    @Test
    fun emptyHeadingAndListCommandsRemainRecognizableInPreview() {
        assertTrue(MarkdownDocumentParser.parse(MarkdownEditorActions.heading("", 0, 0, 1).text).single() is MarkdownBlock.Heading)
        assertTrue(MarkdownDocumentParser.parse(MarkdownEditorActions.unorderedList("", 0, 0).text).single() is MarkdownBlock.ListItem)
        assertTrue(MarkdownDocumentParser.parse(MarkdownEditorActions.orderedList("", 0, 0).text).single() is MarkdownBlock.ListItem)
    }

    @Test
    fun codeBlockPlacesCaretInsideAndSelectsTheWrappedContent() {
        val empty = MarkdownEditorActions.codeBlock("", 0, 0)
        assertEquals("```\n\n```", empty.text)
        assertEquals(4, empty.selectionStart)
        assertEquals(4, empty.selectionEnd)

        val selected = MarkdownEditorActions.codeBlock("before\nprint(1)\nafter", 8, 13)
        assertEquals("before\n```\nprint(1)\n```\nafter", selected.text)
        assertEquals(11, selected.selectionStart)
        assertEquals(19, selected.selectionEnd)
    }

    @Test
    fun parserRecognizesHeadingsQuotesBothListsTasksCodeAndParagraphs() {
        val markdown = """# Heading
> Quoted
- Bullet
2. Ordered
- [ ] Todo
- [x] Done
```kotlin
val n = 1
```
Plain **text**"""
        val blocks = MarkdownDocumentParser.parse(markdown)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.Quote)
        assertTrue(blocks[2] is MarkdownBlock.ListItem)
        assertEquals("2.", (blocks[3] as MarkdownBlock.ListItem).marker)
        assertEquals("Todo", (blocks[4] as MarkdownBlock.Task).text)
        assertTrue((blocks[5] as MarkdownBlock.Task).checked)
        assertEquals("kotlin", (blocks[6] as MarkdownBlock.Code).language)
        assertEquals("val n = 1", (blocks[6] as MarkdownBlock.Code).text)
        assertTrue(blocks.last() is MarkdownBlock.Paragraph)
    }

    @Test
    fun inlinePreviewStylesTextAndAnnotatesOnlySafeLinks() {
        val preview = inlineMarkdownAnnotatedString("**bold** *italic* ~~old~~ `code` [site](https://example.com/path)")
        assertEquals("bold italic old code site", preview.text)
        assertEquals("https://example.com/path", preview.getStringAnnotations("URL", 21, 22).single().item)

        val unsafe = inlineMarkdownAnnotatedString("[bad](javascript:alert(1))")
        assertTrue(unsafe.getStringAnnotations("URL", 0, unsafe.length).isEmpty())
        assertEquals("alert(1)", safeExternalMarkdownUrl("https://example.com/alert(1)")?.substringAfterLast('/'))
        assertNull(safeExternalMarkdownUrl("javascript:alert(1)"))
        assertNull(safeExternalMarkdownUrl("file:///etc/passwd"))
        assertNull(safeExternalMarkdownUrl("https://"))
        assertEquals("http://example.com", safeExternalMarkdownUrl("http://example.com"))
    }

    @Test
    fun historyCoalescesTypingSupportsRedoAndBoundsSnapshotMemory() {
        val history = EditorBodyHistory(maxSnapshots = 3, maxSnapshotCharacters = 10, typingGroupMillis = 800)
        history.record("", "a", nowMillis = 0, coalesceTyping = true)
        history.record("a", "ab", nowMillis = 200, coalesceTyping = true)
        history.record("ab", "abc", nowMillis = 500, coalesceTyping = true)
        assertEquals("", history.undo("abc"))
        assertTrue(history.availability().canRedo)
        assertEquals("abc", history.redo(""))
        assertFalse(history.availability().canRedo)

        val oversized = EditorBodyHistory(maxSnapshotCharacters = 3)
        oversized.record("four", "five", nowMillis = 0, coalesceTyping = false)
        assertFalse(oversized.availability().canUndo)
        assertNull(oversized.undo("five"))

        val largeCurrent = EditorBodyHistory(maxSnapshotCharacters = 3)
        largeCurrent.record("", "more than three characters", nowMillis = 0, coalesceTyping = false)
        assertEquals("", largeCurrent.undo("more than three characters"))
        assertFalse(largeCurrent.availability().canRedo)
    }

    @Test
    fun shareTextCombinesTitleAndBodyWithoutAddingMarkdownWrappers() {
        assertEquals("Title\n\nBody", noteShareText("Title", "Body"))
        assertEquals("Body", noteShareText("  ", "Body"))
        assertEquals("Title", noteShareText("Title", ""))
        assertEquals("", noteShareText("", ""))
    }
}
