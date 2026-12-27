package com.ayato.notes.data

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesRepositoryTest {
    private lateinit var database: NotesDatabase
    private lateinit var repository: RoomNotesRepository

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            NotesDatabase::class.java
        )
            .setDriver(AndroidSQLiteDriver())
            .build()
        repository = RoomNotesRepository(database.noteDao())
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun pinnedNotesSortFirstInListsAndSearchWithoutChangingUpdatedAt() = runBlocking {
        val newest = repository.upsert(
            Note(title = "Newest", body = "match", updatedAt = 300, createdAt = 1)
        )
        val oldest = repository.upsert(
            Note(title = "Oldest", body = "match", updatedAt = 100, createdAt = 2)
        )
        val middle = repository.upsert(
            Note(title = "Middle", body = "match", updatedAt = 200, createdAt = 3)
        )

        assertTrue(repository.setPinned(requireNotNull(oldest.id), true))
        assertTrue(repository.setPinned(requireNotNull(oldest.id), true))
        assertFalse(repository.setPinned(Long.MAX_VALUE, true))

        assertEquals(
            listOf(oldest.id, newest.id, middle.id),
            repository.observeAll().first().map(Note::id)
        )
        assertEquals(
            listOf(oldest.id, newest.id, middle.id),
            repository.search("match").first().map(Note::id)
        )
        assertEquals(100L, repository.getById(requireNotNull(oldest.id))?.updatedAt)

        assertTrue(repository.setPinned(requireNotNull(oldest.id), false))
        assertEquals(
            listOf(newest.id, middle.id, oldest.id),
            repository.observeAll().first().map(Note::id)
        )
        assertEquals(100L, repository.getById(requireNotNull(oldest.id))?.updatedAt)
    }

    @Test
    fun searchResultsSortPinnedFirstThenNewestThenByDescendingId() = runBlocking {
        val tiedFirst = repository.upsert(
            Note(title = "Tie first", body = "sort", updatedAt = 200, createdAt = 1)
        )
        val tiedSecond = repository.upsert(
            Note(title = "Tie second", body = "sort", updatedAt = 200, createdAt = 2)
        )
        val older = repository.upsert(
            Note(title = "Older", body = "sort", updatedAt = 100, createdAt = 3)
        )
        val pinnedOlder = repository.upsert(
            Note(title = "Pinned older", body = "sort", updatedAt = 50, createdAt = 4)
        )
        assertTrue(repository.setPinned(requireNotNull(pinnedOlder.id), true))

        assertEquals(
            listOf(pinnedOlder.id, tiedSecond.id, tiedFirst.id, older.id),
            repository.search("sort").first().map(Note::id)
        )
    }

    @Test
    fun noteColorPersistsAcrossInsertUpdateAndRead() = runBlocking {
        val inserted = repository.upsert(
            Note(
                title = "Colored",
                body = "Keep this note",
                updatedAt = 30,
                createdAt = 10,
                colorKey = NoteColor.PRIMARY.key,
                customColorArgb = 0xFF4F46E5L
            )
        )
        assertEquals(NoteColor.PRIMARY.key, inserted.colorKey)
        assertEquals(0xFF4F46E5L, inserted.customColorArgb)

        val updated = repository.upsert(
            inserted.copy(body = "Updated", colorKey = NoteColor.WARM.key, customColorArgb = 0xFFFFCA28L)
        )

        assertEquals(NoteColor.WARM.key, updated.colorKey)
        assertEquals(0xFFFFCA28L, updated.customColorArgb)
        assertEquals(NoteColor.WARM.key, repository.getById(requireNotNull(inserted.id))?.colorKey)
        assertEquals(0xFFFFCA28L, repository.getById(requireNotNull(inserted.id))?.customColorArgb)
        assertEquals(0xFFFFCA28L, repository.observeAll().first().single().customColorArgb)
    }

    @Test
    fun repositoryRejectsTransparentCustomNoteColors() = runBlocking {
        val result = runCatching {
            repository.upsert(
                Note(
                    title = "Invalid color",
                    body = "",
                    updatedAt = 30,
                    createdAt = 10,
                    customColorArgb = 0x804F46E5L
                )
            )
        }

        assertTrue(result.isFailure)
        assertTrue(repository.observeAll().first().isEmpty())
    }

    @Test
    fun notesCanHaveMultipleColoredTagsAndDeletingTagsKeepsNotes() = runBlocking {
        val note = repository.upsert(Note(title = "Tagged note", body = "Keep the note", updatedAt = 30, createdAt = 10))
        val work = repository.createTag("工作", 0xFF6750A4L)
        val personal = repository.createTag("个人", 0xFF008577L)
        assertEquals(0xFF6750A4L, work.colorArgb)
        assertEquals(0xFF008577L, personal.colorArgb)
        val id = requireNotNull(note.id)

        val tagged = repository.upsert(note.copy(tags = listOf(work, personal)))
        assertEquals(setOf(work.id, personal.id), tagged.tags.map(Tag::id).toSet())
        assertEquals(setOf(work.id, personal.id), repository.observeAll().first().single().tags.map(Tag::id).toSet())
        assertEquals(listOf(id), repository.search("工作").first().map(Note::id))

        val renamed = repository.updateTag(work.copy(name = "项目", colorArgb = 0xFFD97706L))
        assertEquals("项目", renamed.name)
        assertEquals(0xFFD97706L, repository.getById(id)?.tags?.first { it.id == work.id }?.colorArgb)

        assertTrue(repository.deleteTag(requireNotNull(work.id)))
        val remainingNote = repository.getById(id)
        assertEquals(id, remainingNote?.id)
        assertEquals(listOf(personal.id), remainingNote?.tags?.map(Tag::id))

        assertTrue(repository.deleteTag(requireNotNull(personal.id)))
        assertTrue(repository.getById(id)?.tags.isNullOrEmpty())
        assertEquals(1, repository.observeAll().first().size)
    }

    @Test
    fun tagNamesAreTrimmedAndCaseInsensitiveDuplicatesAreRejected() = runBlocking {
        val created = repository.createTag("  Work  ", 0xFF607D8BL)
        assertEquals("Work", created.name)
        assertTrue(runCatching { repository.createTag("work", 0xFF6750A4L) }.isFailure)
    }

    @Test
    fun searchUsesSingleCharacterEscapeAndTreatsLikeMetacharactersLiterally() = runBlocking {
        val literal = repository.upsert(
            Note(title = "100%_match\\", body = "", updatedAt = 20, createdAt = 10)
        )
        repository.upsert(Note(title = "100AXmatchY", body = "", updatedAt = 30, createdAt = 11))
        val deleted = repository.upsert(
            Note(title = "deleted %_\\", body = "", updatedAt = 40, createdAt = 12)
        )
        assertTrue(repository.softDelete(requireNotNull(deleted.id)))

        assertEquals(listOf(literal.id), repository.search("%_\\").first().map(Note::id))
    }

    @Test
    fun pinUndoRestoresOnlyPinStateAndCannotOverrideLaterOperation() = runBlocking {
        val original = repository.upsert(
            Note(title = "Undo", body = "Keep timestamp", updatedAt = 100, createdAt = 10)
        )
        val id = requireNotNull(original.id)

        val firstChange = requireChanged(repository.changePinned(id, true))
        assertTrue(repository.undoPinned(firstChange))
        assertFalse(requireNotNull(repository.getById(id)).isPinned)
        assertEquals(100L, repository.getById(id)?.updatedAt)

        val olderChange = requireChanged(repository.changePinned(id, true))
        val laterChange = requireChanged(repository.changePinned(id, false))
        assertFalse(repository.undoPinned(olderChange))
        assertFalse(requireNotNull(repository.getById(id)).isPinned)
        assertEquals(100L, repository.getById(id)?.updatedAt)

        assertTrue(repository.undoPinned(laterChange))
        assertTrue(requireNotNull(repository.getById(id)).isPinned)
        assertEquals(100L, repository.getById(id)?.updatedAt)
    }

    @Test
    fun staleEditorUpsertPreservesCurrentPinAndDoesNotInvalidateItsUndo() = runBlocking {
        val original = repository.upsert(
            Note(title = "Shared", body = "Before", updatedAt = 100, createdAt = 10)
        )
        val id = requireNotNull(original.id)
        val change = requireChanged(repository.changePinned(id, true))

        val saved = repository.upsert(original.copy(body = "Edited after pinning"))
        assertTrue(saved.isPinned)
        assertEquals("Edited after pinning", saved.body)
        assertTrue(repository.undoPinned(change))

        val restored = requireNotNull(repository.getById(id))
        assertFalse(restored.isPinned)
        assertEquals("Edited after pinning", restored.body)
        assertEquals(100L, restored.updatedAt)
    }

    @Test
    fun sameTargetPinReturnsNoOpAndInvalidatesOlderUndo() = runBlocking {
        val original = repository.upsert(
            Note(title = "No-op", body = "Keep current state", updatedAt = 100, createdAt = 10)
        )
        val id = requireNotNull(original.id)
        val firstChange = requireChanged(repository.changePinned(id, true))

        assertEquals(PinChangeResult.AlreadyInRequestedState(isPinned = true), repository.changePinned(id, true))
        assertFalse(repository.undoPinned(firstChange))
        assertTrue(requireNotNull(repository.getById(id)).isPinned)
    }

    @Test
    fun softDeletedNotesLeaveMainListAndSearchAndUseUpdatedAtThenIdOrderingInTrash() = runBlocking {
        val oldest = repository.upsert(Note(title = "match oldest", body = "needle", updatedAt = 100, createdAt = 10))
        val newerFirst = repository.upsert(Note(title = "match newer first", body = "needle", updatedAt = 300, createdAt = 20))
        val newerSecond = repository.upsert(Note(title = "match newer second", body = "needle", updatedAt = 300, createdAt = 30))

        assertTrue(repository.softDelete(requireNotNull(oldest.id)))
        assertTrue(repository.softDelete(requireNotNull(newerFirst.id)))
        assertTrue(repository.softDelete(requireNotNull(newerSecond.id)))

        assertTrue(repository.observeAll().first().isEmpty())
        assertTrue(repository.search("needle").first().isEmpty())
        assertEquals(
            listOf(newerSecond.id, newerFirst.id, oldest.id),
            repository.observeDeleted().first().map(Note::id)
        )
        assertEquals(null, repository.getById(requireNotNull(newerFirst.id)))
        assertFalse(repository.setPinned(requireNotNull(newerFirst.id), false))
    }

    @Test
    fun restoringNotePreservesOriginalContentTimestampsAndPinnedState() = runBlocking {
        val original = repository.upsert(
            Note(title = "Pinned note", body = "Keep all fields", updatedAt = 900, createdAt = 100, isPinned = true)
        )
        val id = requireNotNull(original.id)

        assertTrue(repository.softDelete(id))
        val deleted = repository.observeDeleted().first().single()
        assertEquals(original.title, deleted.title)
        assertEquals(original.body, deleted.body)
        assertEquals(original.updatedAt, deleted.updatedAt)
        assertEquals(original.createdAt, deleted.createdAt)
        assertEquals(original.isPinned, deleted.isPinned)

        assertTrue(repository.restoreDeleted(id))
        assertEquals(original, repository.getById(id))
        assertTrue(repository.observeDeleted().first().isEmpty())
    }

    @Test
    fun staleEditorSnapshotCannotResurrectSoftDeletedNote() = runBlocking {
        val original = repository.upsert(
            Note(title = "Before", body = "Original body", updatedAt = 900, createdAt = 100, isPinned = true)
        )
        val id = requireNotNull(original.id)
        assertTrue(repository.softDelete(id))

        val failure = runCatching {
            repository.upsert(original.copy(title = "Stale edit", body = "Must not return to main list", updatedAt = 1_000))
        }.exceptionOrNull()

        assertTrue(failure is NoteUnavailableException)
        assertTrue(repository.observeAll().first().isEmpty())
        assertEquals(original, repository.observeDeleted().first().single())
    }

    @Test
    fun permanentDeleteOnlyRemovesNotesAlreadyInTrash() = runBlocking {
        val original = repository.upsert(Note(title = "Permanent", body = "Remove", updatedAt = 40, createdAt = 20))
        val id = requireNotNull(original.id)

        assertFalse(repository.permanentlyDelete(id))
        assertTrue(repository.getById(id) != null)
        assertTrue(repository.softDelete(id))
        assertTrue(repository.permanentlyDelete(id))
        assertTrue(repository.observeDeleted().first().isEmpty())
        assertEquals(null, repository.getById(id))
    }

    @Test
    fun emptyRecycleBinRemovesOnlySoftDeletedNotes() = runBlocking {
        val active = repository.upsert(Note(title = "Keep active", body = "", updatedAt = 20, createdAt = 10))
        val deleted = repository.upsert(Note(title = "Remove deleted", body = "", updatedAt = 30, createdAt = 11))
        val activeId = requireNotNull(active.id)
        val deletedId = requireNotNull(deleted.id)
        assertTrue(repository.softDelete(deletedId))

        assertEquals(1, repository.emptyRecycleBin())
        assertTrue(repository.observeDeleted().first().isEmpty())
        assertEquals(active, repository.getById(activeId))
        assertEquals(null, repository.getById(deletedId))
        assertEquals(0, repository.emptyRecycleBin())
    }

    private fun requireChanged(result: PinChangeResult): PinChange =
        (result as? PinChangeResult.Changed)?.change ?: error("Expected a persisted pin change, got $result")
}
