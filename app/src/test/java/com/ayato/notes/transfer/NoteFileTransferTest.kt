package com.ayato.notes.transfer

import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesRepository
import com.ayato.notes.data.NotesBackupImportSummary
import com.ayato.notes.data.NotesBackupSnapshot
import com.ayato.notes.data.PinChange
import com.ayato.notes.data.PinChangeResult
import com.ayato.notes.data.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteFileTransferTest {
    private val document = NoteTransferDocument(
        title = "会议记录",
        body = "第一行\n\n- [ ] 待办\n正文里的 \"引号\" 和符号。\n"
    )

    @Test
    fun markdown_txt_and_json_round_trip_title_and_body() {
        listOf(NoteFileFormat.MARKDOWN, NoteFileFormat.TEXT, NoteFileFormat.JSON).forEach { format ->
            val encoded = NoteFileTransfer.encode(document, format)
            val decoded = NoteFileTransfer.parse(encoded, format, fallbackTitle = "fallback")
            assertEquals("${format.label} title", document.title, decoded.title)
            assertEquals("${format.label} body", document.body, decoded.body)
        }
    }

    @Test
    fun markdown_without_heading_uses_file_name_and_preserves_body() {
        val parsed = NoteFileTransfer.parse("line one\r\nline two\r\n", NoteFileFormat.MARKDOWN, "notes")

        assertEquals("notes", parsed.title)
        assertEquals("line one\nline two\n", parsed.body)
    }

    @Test
    fun txt_without_app_header_uses_file_name_and_preserves_text() {
        val parsed = NoteFileTransfer.parse("plain text\nsecond line", NoteFileFormat.TEXT, "memo")

        assertEquals("memo", parsed.title)
        assertEquals("plain text\nsecond line", parsed.body)
    }

    @Test
    fun json_rejects_malformed_or_unsupported_documents() {
        assertTransferFailure("JSON 格式错误") {
            NoteFileTransfer.parse("{broken", NoteFileFormat.JSON, "fallback")
        }
        assertTransferFailure("版本不受支持") {
            NoteFileTransfer.parse(
                """{"format":"noteflow-note","version":2,"title":"A","body":"B"}""",
                NoteFileFormat.JSON,
                "fallback"
            )
        }
        assertTransferFailure("字符串类型的 body") {
            NoteFileTransfer.parse("""{"title":"A","body":4}""", NoteFileFormat.JSON, "fallback")
        }
    }

    @Test
    fun empty_documents_and_unknown_extensions_are_rejected() {
        assertTransferFailure("内容为空") {
            NoteFileTransfer.parse("  \n", NoteFileFormat.TEXT, "empty")
        }
        assertTransferFailure("不支持") {
            NoteFileFormat.fromNameAndMimeType("notes.csv", "text/plain")
        }
        assertEquals(
            NoteFileFormat.JSON,
            NoteFileFormat.fromNameAndMimeType("no-extension", "application/json")
        )
    }

    @Test
    fun duplicate_detection_normalizes_line_endings_and_trailing_whitespace() {
        assertTrue(
            NoteFileTransfer.isDuplicate(
                NoteTransferDocument(" same title ", "body\r\nline\n"),
                NoteTransferDocument("same title", "body\nline")
            )
        )
        assertFalse(
            NoteFileTransfer.isDuplicate(
                NoteTransferDocument("same title", "body one"),
                NoteTransferDocument("same title", "body two")
            )
        )
    }

    @Test
    fun suggested_filename_removes_path_and_control_characters() {
        assertEquals(
            "weekly_notes.md",
            NoteFileTransfer.suggestedFileName("weekly/notes\n", NoteFileFormat.MARKDOWN)
        )
        assertEquals("noteflow-note.json", NoteFileTransfer.suggestedFileName("...", NoteFileFormat.JSON))
    }

    @Test
    fun import_creates_new_id_without_modifying_existing_note() = runBlocking {
        val existing = Note(id = 7, title = "Existing", body = "local copy", createdAt = 1, updatedAt = 1)
        val repository = FakeNotesRepository(active = listOf(existing))

        val result = NoteFileTransfer.importValidatedDocument(
            NoteTransferDocument("Imported", "new content"),
            repository
        )

        assertTrue(result is NoteImportResult.Imported)
        val imported = (result as NoteImportResult.Imported).note
        assertEquals(8L, imported.id)
        assertEquals("local copy", repository.active.single { it.id == 7L }.body)
        assertEquals("new content", repository.active.single { it.id == 8L }.body)
    }

    @Test
    fun duplicate_import_is_skipped_without_upsert_and_preserves_local_version() = runBlocking {
        val existing = Note(id = 9, title = "Repeated", body = "same\r\ntext", createdAt = 2, updatedAt = 3)
        val repository = FakeNotesRepository(active = listOf(existing))

        val result = NoteFileTransfer.importValidatedDocument(
            NoteTransferDocument("Repeated", "same\ntext\n"),
            repository
        )

        assertEquals(NoteImportResult.DuplicateSkipped("Repeated"), result)
        assertEquals(0, repository.upsertCalls)
        assertEquals(existing, repository.active.single())
    }

    @Test
    fun identical_note_in_recycle_bin_is_also_skipped() = runBlocking {
        val deleted = Note(id = 13, title = "Archived", body = "same", createdAt = 1, updatedAt = 1)
        val repository = FakeNotesRepository(deleted = listOf(deleted))

        val result = NoteFileTransfer.importValidatedDocument(
            NoteTransferDocument("Archived", "same"),
            repository
        )

        assertTrue(result is NoteImportResult.DuplicateSkipped)
        assertTrue(repository.active.isEmpty())
        assertEquals(0, repository.upsertCalls)
    }

    private fun assertTransferFailure(message: String, block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected NoteTransferException")
        } catch (error: NoteTransferException) {
            assertTrue(error.userMessage, error.userMessage.contains(message))
        }
    }

    private class FakeNotesRepository(
        active: List<Note> = emptyList(),
        deleted: List<Note> = emptyList()
    ) : NotesRepository {
        val active = active.toMutableList()
        private val deleted = deleted.toMutableList()
        var upsertCalls = 0
            private set

        override fun observeAll(): Flow<List<Note>> = flowOf(active.toList())
        override fun observeDeleted(): Flow<List<Note>> = flowOf(deleted.toList())
        override fun observeTags(): Flow<List<Tag>> = flowOf(emptyList())
        override fun search(term: String): Flow<List<Note>> = flowOf(emptyList())
        override suspend fun getById(id: Long): Note? = active.firstOrNull { it.id == id }

        override suspend fun upsert(note: Note): Note {
            upsertCalls++
            if (note.id == null) {
                val nextId = (active + deleted).mapNotNull(Note::id).maxOrNull()?.plus(1) ?: 1L
                return note.copy(id = nextId).also(active::add)
            }
            val index = active.indexOfFirst { it.id == note.id }
            if (index < 0) return note
            active[index] = note
            return note
        }

        override suspend fun createTag(name: String, colorArgb: Long): Tag = Tag(id = 1, name = name, colorArgb = colorArgb)
        override suspend fun updateTag(tag: Tag): Tag = tag
        override suspend fun deleteTag(id: Long): Boolean = false
        override suspend fun setPinned(id: Long, isPinned: Boolean): Boolean = false
        override suspend fun changePinned(id: Long, isPinned: Boolean): PinChangeResult = PinChangeResult.Failed
        override suspend fun undoPinned(change: PinChange): Boolean = false
        override suspend fun softDelete(id: Long): Boolean = false
        override suspend fun restoreDeleted(id: Long): Boolean = false
        override suspend fun permanentlyDelete(id: Long): Boolean = false
        override suspend fun emptyRecycleBin(): Int = 0
        override suspend fun createBackupSnapshot(): NotesBackupSnapshot = NotesBackupSnapshot(emptyList(), emptyList())
        override suspend fun importBackup(snapshot: NotesBackupSnapshot): NotesBackupImportSummary =
            NotesBackupImportSummary(0, 0, 0, 0, 0, 0)
    }
}
