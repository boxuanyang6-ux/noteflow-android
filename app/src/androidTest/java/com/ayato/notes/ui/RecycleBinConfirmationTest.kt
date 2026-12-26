package com.ayato.notes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesDatabase
import com.ayato.notes.data.RoomNotesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecycleBinConfirmationTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NotesDatabase
    private lateinit var repository: RoomNotesRepository
    private var activeNoteId: Long = 0
    private var deletedNoteId: Long = 0

    @Before
    fun createDatabaseAndNotes() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            NotesDatabase::class.java
        )
            .setDriver(AndroidSQLiteDriver())
            .build()
        repository = RoomNotesRepository(database.noteDao())
        activeNoteId = requireNotNull(
            repository.upsert(Note(title = "Keep active", body = "", updatedAt = 20, createdAt = 10)).id
        )
        deletedNoteId = requireNotNull(
            repository.upsert(Note(title = "Delete from bin", body = "", updatedAt = 30, createdAt = 11)).id
        )
        assertTrue(repository.softDelete(deletedNoteId))
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun cancelKeepsTrashAndConfirmDeletesOnlyTrash() = runBlocking {
        composeRule.setContent {
            MaterialTheme {
                NotesRoot(repository)
            }
        }

        composeRule.onNodeWithContentDescription("打开回收站").performClick()
        composeRule.onNodeWithContentDescription("清空回收站").performClick()
        composeRule.onNodeWithText("取消").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(deletedNoteId), repository.observeDeleted().first().map(Note::id))
        assertEquals("Keep active", repository.getById(activeNoteId)?.title)

        composeRule.onNodeWithContentDescription("清空回收站").performClick()
        composeRule.onNodeWithContentDescription("确认清空回收站").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { repository.observeDeleted().first().isEmpty() }
        }

        assertEquals("Keep active", repository.getById(activeNoteId)?.title)
        assertEquals(null, repository.getById(deletedNoteId))
    }
}
