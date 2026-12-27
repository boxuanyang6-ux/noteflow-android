package com.ayato.notes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import com.ayato.notes.data.NoteLinkSyntax
import java.net.URI
import java.util.ArrayDeque

internal data class MarkdownEditResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

internal object MarkdownEditorActions {
    private val headingPattern = Regex("^([ \\t]{0,3})(#{1,6})(?:[ \\t]+|$)(.*)$")
    private val quotePattern = Regex("^([ \\t]*)(>\\s?)(.*)$")
    private val unorderedPattern = Regex("^([ \\t]*)([-*+]\\s+)(.*)$")
    private val orderedPattern = Regex("^([ \\t]*)(\\d+[.)]\\s+)(.*)$")

    fun bold(text: String, selectionStart: Int, selectionEnd: Int) =
        wrapSelection(text, selectionStart, selectionEnd, "**", "**")

    fun italic(text: String, selectionStart: Int, selectionEnd: Int) =
        wrapSelection(text, selectionStart, selectionEnd, "*", "*")

    fun strikethrough(text: String, selectionStart: Int, selectionEnd: Int) =
        wrapSelection(text, selectionStart, selectionEnd, "~~", "~~")

    fun link(text: String, selectionStart: Int, selectionEnd: Int) =
        wrapSelection(text, selectionStart, selectionEnd, "[", "](https://)")

    fun heading(text: String, selectionStart: Int, selectionEnd: Int, level: Int): MarkdownEditResult {
        require(level in 1..6)
        return transformSelectedLines(text, selectionStart, selectionEnd) { _, line ->
            val match = headingPattern.matchEntire(line)
            val indent = match?.groupValues?.get(1) ?: line.takeWhile { it == ' ' || it == '\t' }
            val content = match?.groupValues?.get(3) ?: line.drop(indent.length)
            "$indent${"#".repeat(level)} ${content.trimStart()}"
        }
    }

    fun quote(text: String, selectionStart: Int, selectionEnd: Int) =
        toggleLinePrefix(text, selectionStart, selectionEnd, quotePattern) { _, indent, content -> "$indent> $content" }

    fun unorderedList(text: String, selectionStart: Int, selectionEnd: Int) =
        toggleLinePrefix(text, selectionStart, selectionEnd, unorderedPattern) { _, indent, content -> "$indent- $content" }

    fun orderedList(text: String, selectionStart: Int, selectionEnd: Int): MarkdownEditResult =
        toggleLinePrefix(text, selectionStart, selectionEnd, orderedPattern) { lineIndex, indent, content ->
            "$indent${lineIndex + 1}. $content"
        }

    fun codeBlock(text: String, selectionStart: Int, selectionEnd: Int): MarkdownEditResult {
        val (start, end) = normalizedRange(text, selectionStart, selectionEnd)
        val lineStart = text.lastIndexOf('\n', start - 1).let { it + 1 }
        val selectionEndAnchor = if (end > start && text.getOrNull(end - 1) == '\n') end - 1 else end
        val lineEnd = text.indexOf('\n', selectionEndAnchor).let { if (it < 0) text.length else it }
        val sourceLines = text.substring(lineStart, lineEnd)
        val replacement = "```\n$sourceLines\n```"
        val updated = text.replaceRange(lineStart, lineEnd, replacement)
        val contentStart = lineStart + 4
        return MarkdownEditResult(updated, contentStart, contentStart + sourceLines.length)
    }

    private fun wrapSelection(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        prefix: String,
        suffix: String
    ): MarkdownEditResult {
        val (start, end) = normalizedRange(text, selectionStart, selectionEnd)
        val selected = text.substring(start, end)
        val replacement = "$prefix$selected$suffix"
        val updated = text.replaceRange(start, end, replacement)
        return if (start == end) {
            val caret = start + prefix.length
            MarkdownEditResult(updated, caret, caret)
        } else {
            MarkdownEditResult(updated, start + prefix.length, start + prefix.length + selected.length)
        }
    }

    private fun toggleLinePrefix(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        pattern: Regex,
        addPrefix: (lineIndex: Int, indent: String, content: String) -> String
    ): MarkdownEditResult = transformSelectedLines(text, selectionStart, selectionEnd) { lineIndex, line ->
        val match = pattern.matchEntire(line)
        val indent = match?.groupValues?.get(1) ?: line.takeWhile { it == ' ' || it == '\t' }
        val content = match?.groupValues?.get(3) ?: line.drop(indent.length)
        if (match == null) addPrefix(lineIndex, indent, content) else "$indent$content"
    }

    private fun transformSelectedLines(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        transform: (lineIndex: Int, line: String) -> String
    ): MarkdownEditResult {
        val (start, end) = normalizedRange(text, selectionStart, selectionEnd)
        val lineStart = text.lastIndexOf('\n', start - 1).let { it + 1 }
        val selectionEndAnchor = if (end > start && text.getOrNull(end - 1) == '\n') end - 1 else end
        val lineEnd = text.indexOf('\n', selectionEndAnchor).let { if (it < 0) text.length else it }
        val selectedLines = text.substring(lineStart, lineEnd).split('\n', limit = Int.MAX_VALUE)
        val transformed = selectedLines.mapIndexed { index, line ->
            if (line.isBlank() && selectedLines.size > 1) line else transform(index, line)
        }.joinToString("\n")
        val updated = text.replaceRange(lineStart, lineEnd, transformed)
        val caret = lineStart + transformed.length
        return MarkdownEditResult(updated, caret, caret)
    }

    private fun normalizedRange(text: String, start: Int, end: Int): Pair<Int, Int> {
        val safeStart = start.coerceIn(0, text.length)
        val safeEnd = end.coerceIn(0, text.length)
        return minOf(safeStart, safeEnd) to maxOf(safeStart, safeEnd)
    }
}

internal sealed interface MarkdownBlock {
    val lineIndex: Int

    data class Heading(override val lineIndex: Int, val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(override val lineIndex: Int, val text: String) : MarkdownBlock
    data class Quote(override val lineIndex: Int, val text: String) : MarkdownBlock
    data class ListItem(override val lineIndex: Int, val marker: String, val text: String) : MarkdownBlock
    data class Task(override val lineIndex: Int, val text: String, val checked: Boolean) : MarkdownBlock
    data class Code(override val lineIndex: Int, val language: String, val text: String) : MarkdownBlock
    data class Blank(override val lineIndex: Int) : MarkdownBlock
}

internal object MarkdownDocumentParser {
    private val headingPattern = Regex("^ {0,3}(#{1,6})[ \\t]+(.*?)\\s*#*\\s*$")
    private val taskPattern = Regex("^([ \\t]*)(?:[-*+]|\\d+[.)])[ \\t]+\\[([ xX])]\\s*(.*)$")
    private val unorderedPattern = Regex("^([ \\t]*)([-*+])[ \\t]+(.*)$")
    private val orderedPattern = Regex("^([ \\t]*)(\\d+[.)])[ \\t]+(.*)$")
    private val quotePattern = Regex("^ {0,3}>[ \\t]?(.*)$")
    private val codeFencePattern = Regex("^ {0,3}```[ \\t]*(.*)$")

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        val lines = markdown.split('\n', limit = Int.MAX_VALUE)
        val blocks = ArrayList<MarkdownBlock>(lines.size)
        var index = 0
        while (index < lines.size) {
            val lineIndex = index
            val line = lines[index].removeSuffix("\r")
            val fence = codeFencePattern.matchEntire(line)
            if (fence != null) {
                val language = fence.groupValues[1]
                val codeLines = ArrayList<String>()
                index++
                while (index < lines.size && !codeFencePattern.matches(lines[index].removeSuffix("\r"))) {
                    codeLines += lines[index].removeSuffix("\r")
                    index++
                }
                if (index < lines.size) index++
                blocks += MarkdownBlock.Code(lineIndex, language, codeLines.joinToString("\n"))
                continue
            }
            if (line.isBlank()) {
                blocks += MarkdownBlock.Blank(lineIndex)
                index++
                continue
            }
            val heading = headingPattern.matchEntire(line)
            if (heading != null) {
                blocks += MarkdownBlock.Heading(lineIndex, heading.groupValues[1].length, heading.groupValues[2])
                index++
                continue
            }
            val task = taskPattern.matchEntire(line)
            if (task != null) {
                blocks += MarkdownBlock.Task(lineIndex, task.groupValues[3], task.groupValues[2].equals("x", true))
                index++
                continue
            }
            val quote = quotePattern.matchEntire(line)
            if (quote != null) {
                blocks += MarkdownBlock.Quote(lineIndex, quote.groupValues[1])
                index++
                continue
            }
            val unordered = unorderedPattern.matchEntire(line)
            if (unordered != null) {
                blocks += MarkdownBlock.ListItem(lineIndex, "•", unordered.groupValues[3])
                index++
                continue
            }
            val ordered = orderedPattern.matchEntire(line)
            if (ordered != null) {
                blocks += MarkdownBlock.ListItem(lineIndex, ordered.groupValues[2], ordered.groupValues[3])
                index++
                continue
            }
            blocks += MarkdownBlock.Paragraph(lineIndex, line)
            index++
        }
        return blocks
    }
}

internal fun inlineMarkdownAnnotatedString(markdown: String, linkColor: Color = Color(0xFF1565C0)): AnnotatedString {
    val tokenPattern = Regex("\\[\\[note:([1-9]\\d*)\\|([^\\]\\r\\n]*)]]|\\*\\*(.+?)\\*\\*|~~(.+?)~~|(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)|(?<!_)_([^_\\n]+)_(?!_)|`([^`\\n]+)`|\\[([^\\]]+)]\\(([^)\\s]+)\\)")
    return buildAnnotatedString {
        var cursor = 0
        tokenPattern.findAll(markdown).forEach { match ->
            append(markdown.substring(cursor, match.range.first))
            val groups = match.groups
            when {
                groups[1] != null -> {
                    val linkStart = length
                    append(groups[2]!!.value)
                    addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), linkStart, length)
                    addStringAnnotation("NOTE_ID", groups[1]!!.value, linkStart, length)
                }
                groups[3] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(groups[3]!!.value) }
                groups[4] != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(groups[4]!!.value) }
                groups[5] != null -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) { append(groups[5]!!.value) }
                groups[6] != null -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) { append(groups[6]!!.value) }
                groups[7] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x1F808080))) { append(groups[7]!!.value) }
                groups[8] != null -> {
                    val label = groups[8]!!.value
                    val safeUrl = safeExternalMarkdownUrl(groups[9]!!.value)
                    val linkStart = length
                    append(label)
                    addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), linkStart, length)
                    if (safeUrl != null) addStringAnnotation("URL", safeUrl, linkStart, length)
                }
            }
            cursor = match.range.last + 1
        }
        append(markdown.substring(cursor))
    }
}

internal fun safeExternalMarkdownUrl(rawUrl: String): String? = runCatching {
    val uri = URI(rawUrl.trim())
    val scheme = uri.scheme?.lowercase()
    if (scheme in setOf("https", "http") && !uri.host.isNullOrBlank()) uri.toASCIIString() else null
}.getOrNull()

internal data class BodyHistoryAvailability(val canUndo: Boolean, val canRedo: Boolean)

/** Coalesces rapid typing and bounds retained snapshots to avoid unbounded memory use on long notes. */
internal class EditorBodyHistory(
    private val maxSnapshots: Int = 24,
    private val maxSnapshotCharacters: Int = 2_000_000,
    private val typingGroupMillis: Long = 800
) {
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var lastChangeAt = Long.MIN_VALUE
    private var lastChangeWasTyping = false

    fun record(previous: String, next: String, nowMillis: Long, coalesceTyping: Boolean) {
        if (previous == next) return
        val sameTypingGroup = coalesceTyping && lastChangeWasTyping &&
            lastChangeAt != Long.MIN_VALUE && nowMillis >= lastChangeAt &&
            nowMillis - lastChangeAt <= typingGroupMillis
        if (!sameTypingGroup && previous.length <= maxSnapshotCharacters && maxSnapshots > 0) {
            undoStack.addLast(previous)
        }
        redoStack.clear()
        lastChangeAt = nowMillis
        lastChangeWasTyping = coalesceTyping
        trim()
    }

    fun undo(current: String): String? {
        if (undoStack.isEmpty()) return null
        val restored = undoStack.removeLast()
        if (current.length <= maxSnapshotCharacters) redoStack.addLast(current)
        lastChangeAt = Long.MIN_VALUE
        lastChangeWasTyping = false
        trim()
        return restored
    }

    fun redo(current: String): String? {
        if (redoStack.isEmpty()) return null
        val restored = redoStack.removeLast()
        if (current.length <= maxSnapshotCharacters) undoStack.addLast(current)
        lastChangeAt = Long.MIN_VALUE
        lastChangeWasTyping = false
        trim()
        return restored
    }

    fun availability() = BodyHistoryAvailability(undoStack.isNotEmpty(), redoStack.isNotEmpty())

    private fun trim() {
        fun snapshotCount() = undoStack.size + redoStack.size
        fun characterCount() = undoStack.sumOf(String::length) + redoStack.sumOf(String::length)
        while (snapshotCount() > maxSnapshots || characterCount() > maxSnapshotCharacters) {
            if (undoStack.isNotEmpty()) undoStack.removeFirst() else if (redoStack.isNotEmpty()) redoStack.removeFirst() else break
        }
    }
}

internal fun noteShareText(title: String, body: String): String = when {
    title.isBlank() -> body
    body.isBlank() -> title
    else -> "$title\n\n$body"
}
