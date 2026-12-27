package com.ayato.notes.ui

internal data class ChecklistEntry(
    val lineIndex: Int,
    val text: String,
    val checked: Boolean
)

/** Markdown checklist operations over the existing note body; no separate task storage is used. */
internal object ChecklistText {
    private val itemPattern = Regex("^(\\s*(?:[-*+]|\\d+[.)])\\s+\\[)([ xX])(\\]\\s*)(.*)$")

    fun entries(body: String): List<ChecklistEntry> =
        body.split('\n', limit = Int.MAX_VALUE).mapIndexedNotNull { lineIndex, line ->
            val match = itemPattern.matchEntire(line) ?: return@mapIndexedNotNull null
            ChecklistEntry(
                lineIndex = lineIndex,
                text = match.groupValues[4].removeSuffix("\r"),
                checked = match.groupValues[2].equals("x", ignoreCase = true)
            )
        }

    fun appendItem(body: String): String = buildString {
        append(body)
        if (body.isNotEmpty() && !body.endsWith('\n')) append('\n')
        append("- [ ] ")
    }

    fun toggleLine(body: String, lineIndex: Int): String? {
        val lines = body.split('\n', limit = Int.MAX_VALUE).toMutableList()
        val line = lines.getOrNull(lineIndex) ?: return null
        val match = itemPattern.matchEntire(line) ?: return null
        val nextMark = if (match.groupValues[2].equals("x", ignoreCase = true)) " " else "x"
        lines[lineIndex] = buildString {
            append(match.groupValues[1])
            append(nextMark)
            append(match.groupValues[3])
            append(match.groupValues[4])
        }
        return lines.joinToString("\n")
    }
}
