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

    private fun requireChanged(result: PinChangeResult): PinChange =
        (result as? PinChangeResult.Changed)?.change ?: error("Expected a persisted pin change, got $result")
}
