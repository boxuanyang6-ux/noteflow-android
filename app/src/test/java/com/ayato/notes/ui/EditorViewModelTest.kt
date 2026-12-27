package com.ayato.notes.ui

import androidx.lifecycle.SavedStateHandle
import com.ayato.notes.ai.AiAssistantStatus
import com.ayato.notes.ai.AiOperation
import com.ayato.notes.ai.AiPrompt
import com.ayato.notes.ai.AiProvider
import com.ayato.notes.ai.AiProviderConfig
import com.ayato.notes.ai.AiResultPlacement
import com.ayato.notes.ai.AiSettingsStore
import com.ayato.notes.ai.AiApplyResult
import com.ayato.notes.data.Note
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.NoteLinkCandidate
import com.ayato.notes.data.NoteLinkSyntax
import com.ayato.notes.data.NoteUnavailableException
import com.ayato.notes.data.NotesBackupImportSummary
import com.ayato.notes.data.NotesBackupSnapshot
import com.ayato.notes.data.PinChange
import com.ayato.notes.data.PinChangeResult
import com.ayato.notes.data.Tag
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeNotesRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeNotesRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun firstInputIsDebouncedAndCreatesANote() = runTest(dispatcher) {
        val savedStateHandle = SavedStateHandle()
        val viewModel = EditorViewModel(repository, savedStateHandle)
        viewModel.onBodyChanged("First thought")

        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, repository.writeCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, repository.writeCount)
        assertEquals("First thought", repository.notes.value.single().body)
        assertNotNull(viewModel.uiState.value.noteId)
        assertEquals(repository.notes.value.single().id, viewModel.uiState.value.noteId)
        assertEquals(repository.notes.value.single().id, savedStateHandle.get<Long>(EditorViewModel.NOTE_ID_STATE_KEY))
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun autoResolvedTitleReferenceIsReflectedInEditorAfterSave() = runTest(dispatcher) {
        val target = Note(id = 200L, title = "Target", body = "Body", updatedAt = 10L, createdAt = 5L)
        val source = Note(id = 201L, title = "Source", body = "Draft", updatedAt = 11L, createdAt = 6L)
        repository.notes.value = listOf(target, source)
        val editor = newEditor(initialNoteId = 201L)
        advanceUntilIdle()

        editor.onBodyChanged("See [[Target]]")
        assertTrue(editor.flush())

        val stored = repository.notes.value.single { it.id == source.id }
        assertEquals("See [[note:200|Target]]", stored.body)
        assertEquals(stored.body, editor.uiState.value.body)
        assertEquals(SaveStatus.SAVED, editor.uiState.value.saveStatus)
    }

    @Test
    fun insertingChecklistItemUsesTheExistingBodyAndAutosaves() = runTest(dispatcher) {
        val editor = newEditor()

        editor.onChecklistItemInserted()
        advanceTimeBy(400)
        runCurrent()

        assertEquals("- [ ] ", editor.uiState.value.body)
        assertEquals("- [ ] ", repository.notes.value.single().body)
        assertEquals(SaveStatus.SAVED, editor.uiState.value.saveStatus)
    }

    @Test
    fun checkingChecklistItemWritesBodyAndSurvivesEditorReload() = runTest(dispatcher) {
        val original = Note(
            id = 46L,
            title = "Checklist",
            body = "Today\n- [ ] Review changes\n- [x] Reply",
            updatedAt = 10L,
            createdAt = 5L
        )
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 46L)
        advanceUntilIdle()

        editor.onChecklistItemToggled(lineIndex = 1)
        assertEquals("Today\n- [x] Review changes\n- [x] Reply", editor.uiState.value.body)
        advanceTimeBy(400)
        runCurrent()
        assertEquals(editor.uiState.value.body, repository.notes.value.single().body)
        assertEquals(SaveStatus.SAVED, editor.uiState.value.saveStatus)

        val reloadedEditor = newEditor(initialNoteId = 46L)
        advanceUntilIdle()
        assertEquals("Today\n- [x] Review changes\n- [x] Reply", reloadedEditor.uiState.value.body)
        assertEquals(listOf(true, true), ChecklistText.entries(reloadedEditor.uiState.value.body).map { it.checked })
    }

    @Test
    fun colorChangeIsDebouncedAndSavedToAnExistingNote() = runTest(dispatcher) {
        val original = Note(id = 44L, title = "Color", body = "Body", updatedAt = 10L, createdAt = 5L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 44L)
        advanceUntilIdle()

        editor.onColorChanged(NoteColor.TERTIARY.key)
        assertEquals(SaveStatus.SAVING, editor.uiState.value.saveStatus)
        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, repository.writeCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(NoteColor.TERTIARY.key, repository.notes.value.single().colorKey)
        assertEquals(SaveStatus.SAVED, editor.uiState.value.saveStatus)
    }

    @Test
    fun customColorIsValidatedAndSavedToAnExistingNote() = runTest(dispatcher) {
        val original = Note(id = 45L, title = "Custom", body = "Body", updatedAt = 10L, createdAt = 5L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 45L)
        advanceUntilIdle()

        editor.onCustomColorChanged(0xFF4F46E5L)
        editor.onCustomColorChanged(0x804F46E5L)
        assertEquals(0xFF4F46E5L, editor.uiState.value.customColorArgb)
        advanceTimeBy(400)
        runCurrent()

        assertEquals(0xFF4F46E5L, repository.notes.value.single().customColorArgb)
        assertEquals(0xFF4F46E5L, editor.uiState.value.customColorArgb)
        assertEquals(SaveStatus.SAVED, editor.uiState.value.saveStatus)
    }

    @Test
    fun selectingATagIsDebouncedAndSavedWithTheNote() = runTest(dispatcher) {
        val tag = repository.createTag("工作", 0xFF6750A4L)
        val editor = newEditor()
        runCurrent()

        editor.onTagToggled(requireNotNull(tag.id))
        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, repository.writeCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(tag), repository.notes.value.single().tags)
        assertEquals(setOf(tag.id), editor.uiState.value.selectedTagIds)
        assertEquals(SaveStatus.SAVED, editor.uiState.value.saveStatus)
    }

    @Test
    fun selectingAColorPersistsAnOtherwiseBlankDraft() = runTest(dispatcher) {
        val editor = newEditor()

        editor.onColorChanged(NoteColor.WARM.key)
        advanceTimeBy(400)
        runCurrent()

        assertEquals(1, repository.writeCount)
        assertEquals("", repository.notes.value.single().title)
        assertEquals("", repository.notes.value.single().body)
        assertEquals(NoteColor.WARM.key, repository.notes.value.single().colorKey)
    }

    @Test
    fun selectingACustomColorPersistsAnOtherwiseBlankDraft() = runTest(dispatcher) {
        val editor = newEditor()

        editor.onCustomColorChanged(0xFF4F46E5L)
        advanceTimeBy(400)
        runCurrent()

        assertEquals(1, repository.writeCount)
        assertEquals("", repository.notes.value.single().title)
        assertEquals("", repository.notes.value.single().body)
        assertEquals(0xFF4F46E5L, repository.notes.value.single().customColorArgb)
    }

    @Test
    fun savedNewNoteIdRestoresTheExistingNote() = runTest(dispatcher) {
        val savedStateHandle = SavedStateHandle()
        val editor = EditorViewModel(repository, savedStateHandle)
        editor.onBodyChanged("Restored content")
        advanceTimeBy(400)
        runCurrent()

        val noteId = requireNotNull(savedStateHandle.get<Long>(EditorViewModel.NOTE_ID_STATE_KEY))
        val restoredEditor = EditorViewModel(
            repository,
            SavedStateHandle(mapOf(EditorViewModel.NOTE_ID_STATE_KEY to noteId))
        )
        advanceUntilIdle()

        assertEquals(noteId, restoredEditor.uiState.value.noteId)
        assertEquals("Restored content", restoredEditor.uiState.value.body)
    }

    @Test
    fun searchQueryAndResultsRemainAvailableWhileOpeningAnEditor() = runTest(dispatcher) {
        val matching = Note(id = 18L, title = "Match", body = "needle", updatedAt = 20L, createdAt = 10L)
        val other = Note(id = 19L, title = "Other", body = "different", updatedAt = 10L, createdAt = 5L)
        repository.notes.value = listOf(matching, other)
        val notesViewModel = NotesViewModel(repository)

        notesViewModel.onSearchQueryChanged("needle")
        runCurrent()
        val resultsBeforeEditor = notesViewModel.searchResults.value
        val editor = newEditor(initialNoteId = 18L)
        advanceUntilIdle()

        assertEquals("needle", notesViewModel.searchQuery.value)
        assertEquals(listOf(matching), resultsBeforeEditor)
        assertEquals(resultsBeforeEditor, notesViewModel.searchResults.value)
        assertEquals("Match", editor.uiState.value.title)
    }

    @Test
    fun recentSearchesLoadDeduplicateMoveToFrontAndCanBeRemovedOrCleared() = runTest(dispatcher) {
        val historyStore = FakeSearchHistoryStore(listOf("  Work  ", "work", "", "Ideas"))
        val notesViewModel = NotesViewModel(repository, historyStore)

        assertEquals(listOf("Work", "Ideas"), notesViewModel.searchHistory.value)
        notesViewModel.useRecentSearch("Ideas")
        runCurrent()
        assertEquals("Ideas", notesViewModel.searchQuery.value)
        assertEquals("Ideas", notesViewModel.searchHistory.value.first())

        notesViewModel.recordSearch("  Today  ")
        notesViewModel.recordSearch("WORK")
        assertEquals(listOf("WORK", "Today", "Ideas"), notesViewModel.searchHistory.value)
        assertEquals(notesViewModel.searchHistory.value, historyStore.savedQueries)

        notesViewModel.removeRecentSearch("today")
        assertEquals(listOf("WORK", "Ideas"), notesViewModel.searchHistory.value)
        notesViewModel.clearSearchHistory()
        assertTrue(notesViewModel.searchHistory.value.isEmpty())
        assertTrue(historyStore.savedQueries.isEmpty())
    }

    @Test
    fun searchHighlightRangesFindEveryCaseInsensitiveMatch() {
        assertEquals(listOf(0..5, 11..16), searchMatchRanges("Needle and NEEDLE", "needle"))
        assertTrue(searchMatchRanges("Nothing here", "").isEmpty())
        assertTrue(searchMatchRanges("Short", "much longer").isEmpty())
    }

    @Test
    fun onStopFlushPersistsPendingEditImmediately() = runTest(dispatcher) {
        val viewModel = newEditor()
        viewModel.onTitleChanged("On the way out")

        assertTrue(flushEditorOnStop(viewModel))
        assertEquals("On the way out", repository.notes.value.single().title)
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun onStopFlushPersistsPendingEditWhenLifecycleCoroutineIsCancelled() = runTest(dispatcher) {
        val viewModel = newEditor()
        viewModel.onTitleChanged("Cancelled lifecycle caller")
        var flushResult = false
        val lifecycleJob = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                flushResult = flushEditorOnStop(viewModel)
            }
        }

        lifecycleJob.cancelAndJoin()

        assertTrue(flushResult)
        assertEquals("Cancelled lifecycle caller", repository.notes.value.single().title)
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun bulkPinAndSoftDeleteAffectOnlyDistinctRequestedActiveNotes() = runTest(dispatcher) {
        repository.notes.value = listOf(
            Note(id = 31L, title = "First", body = "", updatedAt = 20L, createdAt = 10L),
            Note(id = 32L, title = "Second", body = "", updatedAt = 10L, createdAt = 5L)
        )
        val viewModel = NotesViewModel(repository)

        assertEquals(2, viewModel.setPinnedNotes(listOf(31L, 32L, 31L), isPinned = true))
        assertTrue(repository.notes.value.all(Note::isPinned))
        assertEquals(1, viewModel.softDeleteNotes(listOf(31L, 999L, 31L)))
        assertEquals(listOf(32L), repository.notes.value.mapNotNull(Note::id))
        assertEquals(listOf(31L), repository.deletedNotes.value.mapNotNull(Note::id))
    }

    @Test
    fun failedSaveCanBeRetried() = runTest(dispatcher) {
        val viewModel = newEditor()
        repository.failWrites = 1
        viewModel.onBodyChanged("Retry me")
        advanceTimeBy(400)
        runCurrent()

        assertEquals(SaveStatus.FAILED, viewModel.uiState.value.saveStatus)
        assertEquals(0, repository.notes.value.size)

        viewModel.retrySave()
        advanceUntilIdle()
        assertEquals(1, repository.notes.value.size)
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun untouchedBlankDraftFlushesWithoutWriting() = runTest(dispatcher) {
        val viewModel = newEditor()

        assertTrue(viewModel.flush())
        assertEquals(0, repository.writeCount)
        assertFalse(EditorSavePolicy.shouldPersist(null, "", "  \n"))
        assertTrue(EditorSavePolicy.shouldPersist(null, "", "", NoteColor.PRIMARY.key))
        assertTrue(EditorSavePolicy.shouldPersist(null, "", "", hasTags = true))
        assertTrue(EditorSavePolicy.shouldPersist(null, "", "", customColorArgb = 0xFF4F46E5L))
    }

    @Test
    fun rapidLongTextInputIsDebouncedAndUndoRedoUsesTheExistingSavePath() = runTest(dispatcher) {
        val editor = newEditor()
        val first = "A".repeat(40_000)
        val second = first + "B"
        val third = second + "C"

        editor.onBodyChanged(first, nowMillis = 100)
        editor.onBodyChanged(second, nowMillis = 200)
        editor.onBodyChanged(third, nowMillis = 300)
        assertEquals(0, repository.writeCount)
        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, repository.writeCount)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, repository.writeCount)
        assertEquals(third, repository.notes.value.single().body)

        assertTrue(editor.undoBody())
        assertEquals("", editor.uiState.value.body)
        assertEquals(1, repository.writeCount)
        advanceTimeBy(400)
        runCurrent()
        assertEquals(2, repository.writeCount)
        assertEquals("", repository.notes.value.single().body)

        assertTrue(editor.redoBody())
        assertEquals(third, editor.uiState.value.body)
        advanceTimeBy(400)
        runCurrent()
        assertEquals(3, repository.writeCount)
        assertEquals(third, repository.notes.value.single().body)
    }

    @Test
    fun formattingAndChecklistChangesCanBeUndoneAndRedone() = runTest(dispatcher) {
        val editor = newEditor()
        editor.onBodyChanged("Keep this", nowMillis = 1)
        editor.applyBodyEdit(MarkdownEditorActions.bold("Keep this", 0, 9), nowMillis = 2)
        assertEquals("**Keep this**", editor.uiState.value.body)

        assertTrue(editor.undoBody())
        assertEquals("Keep this", editor.uiState.value.body)
        assertTrue(editor.redoBody())
        assertEquals("**Keep this**", editor.uiState.value.body)

        editor.onChecklistItemInserted()
        assertEquals("**Keep this**\n- [ ] ", editor.uiState.value.body)
        assertTrue(editor.undoBody())
        assertEquals("**Keep this**", editor.uiState.value.body)
    }

    @Test
    fun deletingAndUndoingRestoresTheEditedNote() = runTest(dispatcher) {
        val original = Note(id = 7L, title = "Draft", body = "Before", updatedAt = 10L, createdAt = 1L, isPinned = true)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 7L)
        advanceUntilIdle()

        editor.onBodyChanged("After")
        val deleted = editor.deleteCurrent() ?: error("Expected the note to be deleted")
        assertEquals(editor.uiState.value.updatedAt, deleted.updatedAt)
        assertTrue(repository.notes.value.isEmpty())

        val notesViewModel = NotesViewModel(repository)
        notesViewModel.undoDelete(deleted) { error("Undo should succeed") }
        advanceUntilIdle()
        assertEquals("After", repository.notes.value.single().body)
        assertEquals(deleted.updatedAt, repository.notes.value.single().updatedAt)
        assertTrue(repository.notes.value.single().isPinned)
    }

    @Test
    fun pinningDoesNotChangeUpdatedAtAndEditSavePreservesPinnedState() = runTest(dispatcher) {
        val original = Note(id = 11L, title = "Pinned", body = "Keep", updatedAt = 90L, createdAt = 12L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 11L)
        advanceUntilIdle()

        assertTrue(editor.setPinned(true))
        assertTrue(editor.uiState.value.isPinned)
        assertEquals(original.updatedAt, editor.uiState.value.updatedAt)
        assertEquals(original.updatedAt, repository.notes.value.single().updatedAt)

        editor.onBodyChanged("Edited while pinned")
        assertTrue(editor.flush())
        val saved = repository.notes.value.single()
        assertTrue(saved.isPinned)
        assertEquals("Edited while pinned", saved.body)
    }

    @Test
    fun pinningKeepsEditorChangesMadeWhileDatabaseUpdateIsSuspended() = runTest(dispatcher) {
        val original = Note(id = 12L, title = "Pinned", body = "Before", updatedAt = 90L, createdAt = 12L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 12L)
        advanceUntilIdle()
        val pinGate = CompletableDeferred<Unit>()
        repository.pinUpdateGate = pinGate

        val pinJob = launch { assertTrue(editor.setPinned(true)) }
        runCurrent()
        editor.onBodyChanged("Changed during pin update")
        pinGate.complete(Unit)
        pinJob.join()

        assertEquals("Changed during pin update", editor.uiState.value.body)
        assertTrue(editor.uiState.value.isPinned)
        assertTrue(editor.flush())
        assertEquals("Changed during pin update", repository.notes.value.single().body)
        assertTrue(repository.notes.value.single().isPinned)
    }

    @Test
    fun listViewModelCanPinAndUnpinWithoutChangingUpdatedAt() = runTest(dispatcher) {
        val original = Note(id = 13L, title = "List note", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        val viewModel = NotesViewModel(repository)

        assertTrue(viewModel.setPinned(original, true))
        val pinned = repository.notes.value.single()
        assertTrue(pinned.isPinned)
        assertEquals(original.updatedAt, pinned.updatedAt)

        assertTrue(viewModel.setPinned(pinned, false))
        val unpinned = repository.notes.value.single()
        assertFalse(unpinned.isPinned)
        assertEquals(original.updatedAt, unpinned.updatedAt)
    }

    @Test
    fun sameTargetPinIsReportedAsNoOpAndInvalidatesOlderUndo() = runTest(dispatcher) {
        val original = Note(id = 21L, title = "No-op pin", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        val viewModel = NotesViewModel(repository)

        val change = requireChanged(viewModel.changePinned(original, true))
        val result = viewModel.changePinned(repository.notes.value.single(), true)

        assertEquals(PinChangeResult.AlreadyInRequestedState(isPinned = true), result)
        assertFalse(viewModel.undoPinned(change))
        assertTrue(repository.notes.value.single().isPinned)
    }

    @Test
    fun pinDatabaseFailureIsDistinctFromAlreadyInRequestedState() = runTest(dispatcher) {
        val original = Note(id = 22L, title = "Failed pin", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        repository.failPinUpdates = true
        val viewModel = NotesViewModel(repository)

        assertEquals(PinChangeResult.Failed, viewModel.changePinned(original, true))
        assertFalse(repository.notes.value.single().isPinned)
    }

    @Test
    fun listPinUndoRestoresOnlyPinnedStateAndPreservesUpdatedAt() = runTest(dispatcher) {
        val original = Note(id = 15L, title = "Undo note", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        val viewModel = NotesViewModel(repository)

        val change = requireChanged(viewModel.changePinned(original, true))
        assertTrue(viewModel.undoPinned(change))

        val restored = repository.notes.value.single()
        assertFalse(restored.isPinned)
        assertEquals(original.updatedAt, restored.updatedAt)
    }

    @Test
    fun olderPinUndoCannotOverrideLaterPinOperation() = runTest(dispatcher) {
        val original = Note(id = 16L, title = "Undo note", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        val viewModel = NotesViewModel(repository)

        val older = requireChanged(viewModel.changePinned(original, true))
        val later = requireChanged(viewModel.changePinned(original.copy(isPinned = true), false))
        assertFalse(viewModel.undoPinned(older))
        assertFalse(repository.notes.value.single().isPinned)
        assertTrue(viewModel.undoPinned(later))
        assertTrue(repository.notes.value.single().isPinned)
        assertEquals(original.updatedAt, repository.notes.value.single().updatedAt)
    }

    @Test
    fun staleEditorSavePreservesLaterListPinAndItsUndoToken() = runTest(dispatcher) {
        val original = Note(id = 20L, title = "Shared note", body = "Before", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 20L)
        advanceUntilIdle()
        val notesViewModel = NotesViewModel(repository)
        val change = requireChanged(notesViewModel.changePinned(original, true))

        editor.onBodyChanged("Edited after pinning")
        assertTrue(editor.flush())
        val saved = repository.notes.value.single()
        assertTrue(saved.isPinned)
        assertEquals("Edited after pinning", saved.body)

        assertTrue(notesViewModel.undoPinned(change))
        val restored = repository.notes.value.single()
        assertFalse(restored.isPinned)
        assertEquals(saved.updatedAt, restored.updatedAt)
    }

    @Test
    fun editorPinUndoRestoresOnlyPinnedStateAndPreservesUpdatedAt() = runTest(dispatcher) {
        val original = Note(id = 17L, title = "Editor note", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 17L)
        advanceUntilIdle()

        val change = requireChanged(editor.changePinned(true))
        assertTrue(editor.undoPinned(change))

        assertFalse(editor.uiState.value.isPinned)
        assertFalse(repository.notes.value.single().isPinned)
        assertEquals(original.updatedAt, repository.notes.value.single().updatedAt)
    }

    @Test
    fun listViewModelSerializesOppositePinRequests() = runTest(dispatcher) {
        val original = Note(id = 14L, title = "List note", body = "Content", updatedAt = 120L, createdAt = 10L)
        repository.notes.value = listOf(original)
        repository.pinUpdateGate = CompletableDeferred()
        val viewModel = NotesViewModel(repository)

        val pinJob = launch { assertTrue(viewModel.changePinned(original, true) is PinChangeResult.Changed) }
        runCurrent()
        val unpinJob = launch { assertTrue(viewModel.changePinned(original.copy(isPinned = true), false) is PinChangeResult.Changed) }
        runCurrent()

        assertEquals(1, repository.activePinCalls)
        assertEquals(1, repository.maxConcurrentPinCalls)
        repository.pinUpdateGate?.complete(Unit)
        pinJob.join()
        unpinJob.join()

        assertFalse(repository.notes.value.single().isPinned)
        assertEquals(1, repository.maxConcurrentPinCalls)
    }

    @Test
    fun deletingAndUndoingUneditedNotePreservesOriginalUpdatedAt() = runTest(dispatcher) {
        val original = Note(id = 7L, title = "Old note", body = "Unchanged", updatedAt = 10L, createdAt = 1L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 7L)
        advanceUntilIdle()

        val deleted = editor.deleteCurrent() ?: error("Expected the note to be deleted")
        assertEquals(original.updatedAt, deleted.updatedAt)

        val notesViewModel = NotesViewModel(repository)
        notesViewModel.undoDelete(deleted) { error("Undo should succeed") }
        advanceUntilIdle()
        assertEquals(original.updatedAt, repository.notes.value.single().updatedAt)
    }

    @Test
    fun deletingFromListReturnsSnapshotThatCanBeUndone() = runTest(dispatcher) {
        val original = Note(id = 9L, title = "List note", body = "Keep this", updatedAt = 50L, createdAt = 2L)
        repository.notes.value = listOf(original)
        val notesViewModel = NotesViewModel(repository)

        val deleted = notesViewModel.delete(original)

        assertEquals(original, deleted)
        assertTrue(repository.notes.value.isEmpty())
        notesViewModel.undoDelete(deleted) { error("Undo should succeed") }
        advanceUntilIdle()
        assertEquals(listOf(original), repository.notes.value)
    }

    @Test
    fun staleEditorSnapshotCannotResurrectNoteMovedToTrashFromTheList() = runTest(dispatcher) {
        val original = Note(id = 31L, title = "Before", body = "Original body", updatedAt = 50L, createdAt = 2L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 31L)
        advanceUntilIdle()
        editor.onBodyChanged("Stale unsaved editor snapshot")

        val notesViewModel = NotesViewModel(repository)
        assertEquals(original, notesViewModel.delete(original))
        assertTrue(repository.notes.value.isEmpty())
        assertEquals(listOf(original), repository.deletedNotes.value)

        advanceTimeBy(400)
        runCurrent()

        assertTrue(editor.uiState.value.loadFailed)
        assertTrue(repository.notes.value.isEmpty())
        assertEquals(listOf(original), repository.deletedNotes.value)
    }

    @Test
    fun aiDoesNotSendBeforeConsentAndOnlyWritesAfterPreviewAcceptance() = runTest(dispatcher) {
        val provider = FakeAiProvider("简短摘要")
        val store = FakeAiSettingsStore()
        val editor = newEditor(aiSettingsStore = store, aiProvider = provider)
        editor.onTitleChanged("Meeting")
        editor.onBodyChanged("Original notes")
        advanceTimeBy(400)
        runCurrent()

        assertTrue(editor.prepareAiOperation(AiOperation.ABSTRACT, "Meeting", "Original notes"))
        assertEquals(AiAssistantStatus.DISCLOSURE_REQUIRED, editor.uiState.value.aiAssistant.status)
        assertEquals(0, provider.callCount)
        assertEquals("Original notes", editor.uiState.value.body)

        editor.confirmAiOperation()
        advanceUntilIdle()

        assertEquals(1, provider.callCount)
        assertEquals(AiAssistantStatus.PREVIEW, editor.uiState.value.aiAssistant.status)
        assertEquals("Original notes", editor.uiState.value.body)
        assertEquals(AiApplyResult.APPLIED, editor.applyAiResult(AiResultPlacement.APPEND))
        assertTrue(editor.uiState.value.body.startsWith("Original notes"))
        assertTrue(editor.uiState.value.body.contains("## 生成摘要\n\n简短摘要"))
        advanceTimeBy(400)
        runCurrent()
        assertEquals(editor.uiState.value.body, repository.notes.value.single().body)
    }

    @Test
    fun rewriteCanOnlyReplaceAfterExplicitAcceptanceAndUndoRestoresOriginal() = runTest(dispatcher) {
        val original = Note(id = 88L, title = "Draft", body = "Original wording", updatedAt = 10L, createdAt = 2L)
        repository.notes.value = listOf(original)
        val editor = newEditor(
            initialNoteId = 88L,
            aiSettingsStore = FakeAiSettingsStore(),
            aiProvider = FakeAiProvider("Improved wording")
        )
        advanceUntilIdle()

        editor.prepareAiOperation(AiOperation.REFINE_EXPRESSION, original.title, original.body)
        editor.confirmAiOperation()
        advanceUntilIdle()

        assertEquals("Original wording", editor.uiState.value.body)
        assertEquals(AiApplyResult.APPLIED, editor.applyAiResult(AiResultPlacement.REPLACE))
        assertEquals("Improved wording", editor.uiState.value.body)
        assertTrue(editor.undoBody())
        assertEquals("Original wording", editor.uiState.value.body)
    }

    @Test
    fun dismissingAiPreviewLeavesBodyUntouched() = runTest(dispatcher) {
        val editor = newEditor(
            aiSettingsStore = FakeAiSettingsStore(),
            aiProvider = FakeAiProvider("Generated copy")
        )
        editor.onBodyChanged("Keep original")
        advanceTimeBy(400)
        runCurrent()

        editor.prepareAiOperation(AiOperation.SHORTEN, "", "Keep original")
        editor.confirmAiOperation()
        advanceUntilIdle()
        editor.dismissAiAssistant()

        assertEquals("Keep original", editor.uiState.value.body)
        assertEquals(AiAssistantStatus.IDLE, editor.uiState.value.aiAssistant.status)
    }

    @Test
    fun stalePreviewCannotOverwriteTextEditedAfterGeneration() = runTest(dispatcher) {
        val editor = newEditor(
            aiSettingsStore = FakeAiSettingsStore(),
            aiProvider = FakeAiProvider("Old result")
        )
        editor.onBodyChanged("Original")
        advanceTimeBy(400)
        runCurrent()
        editor.prepareAiOperation(AiOperation.SHORTEN, "", "Original")
        editor.confirmAiOperation()
        advanceUntilIdle()
        editor.onBodyChanged("New local edit")

        assertEquals(AiApplyResult.SOURCE_CHANGED, editor.applyAiResult(AiResultPlacement.REPLACE))
        assertEquals("New local edit", editor.uiState.value.body)
        assertTrue(editor.uiState.value.aiAssistant.error.orEmpty().contains("已更改"))
    }

    @Test
    fun networkFailureDoesNotBlockOrdinaryOfflineEditingAndSaving() = runTest(dispatcher) {
        val editor = newEditor(
            aiSettingsStore = FakeAiSettingsStore(),
            aiProvider = FakeAiProvider(failure = IllegalStateException("offline"))
        )
        editor.onBodyChanged("Before AI")
        advanceTimeBy(400)
        runCurrent()
        editor.prepareAiOperation(AiOperation.EXTRACT_CORE_IDEAS, "", "Before AI")
        editor.confirmAiOperation()
        advanceUntilIdle()

        assertEquals(AiAssistantStatus.FAILED, editor.uiState.value.aiAssistant.status)
        editor.onBodyChanged("Offline edit still saves")
        advanceTimeBy(400)
        runCurrent()

        assertEquals("Offline edit still saves", repository.notes.value.single().body)
    }

    private fun newEditor(
        initialNoteId: Long? = null,
        aiSettingsStore: AiSettingsStore = FakeAiSettingsStore(),
        aiProvider: AiProvider = FakeAiProvider("AI result")
    ): EditorViewModel {
        val handle = SavedStateHandle()
        initialNoteId?.let { handle[EditorViewModel.NOTE_ID_STATE_KEY] = it }
        return EditorViewModel(repository, handle, aiSettingsStore, aiProvider, dispatcher)
    }

    private class FakeAiSettingsStore : AiSettingsStore {
        private var currentConfig = AiProviderConfig("https://example.test/v1/chat/completions", "test-model")
        private var currentKey: String? = null
        override fun loadConfig() = currentConfig
        override fun saveConfig(config: AiProviderConfig) { currentConfig = config }
        override fun hasApiKey() = currentKey != null
        override fun loadApiKey() = currentKey
        override fun saveApiKey(apiKey: String) { currentKey = apiKey }
        override fun clearApiKey() { currentKey = null }
    }

    private class FakeAiProvider(
        private val result: String = "AI result",
        private val failure: Exception? = null
    ) : AiProvider {
        var callCount = 0
        override suspend fun generate(config: AiProviderConfig, apiKey: String?, prompt: AiPrompt): String {
            callCount += 1
            failure?.let { throw it }
            return result
        }
    }

    private fun requireChanged(result: PinChangeResult): PinChange =
        (result as? PinChangeResult.Changed)?.change ?: error("Expected a persisted pin change, got $result")

    private class FakeNotesRepository : NotesRepository {
        val notes = MutableStateFlow<List<Note>>(emptyList())
        val deletedNotes = MutableStateFlow<List<Note>>(emptyList())
        val tags = MutableStateFlow<List<Tag>>(emptyList())
        var writeCount: Int = 0
        var failWrites: Int = 0
        var failPinUpdates: Boolean = false
        var pinUpdateGate: CompletableDeferred<Unit>? = null
        var activePinCalls: Int = 0
        var maxConcurrentPinCalls: Int = 0
        private var nextId = 1L
        private var nextTagId = 1L

        override fun observeAll(): Flow<List<Note>> = notes

        override fun observeDeleted(): Flow<List<Note>> = deletedNotes

        override fun observeTags(): Flow<List<Tag>> = tags

        override fun search(term: String): Flow<List<Note>> = notes.map { rows ->
            rows.filter {
                it.title.contains(term, ignoreCase = true) || it.body.contains(term, ignoreCase = true) ||
                    it.tags.any { tag -> tag.name.contains(term, ignoreCase = true) }
            }
        }

        override suspend fun getById(id: Long): Note? = notes.value.firstOrNull { it.id == id }

        override suspend fun upsert(note: Note): Note {
            writeCount += 1
            if (failWrites > 0) {
                failWrites -= 1
                error("Simulated local database failure")
            }
            val candidates = notes.value.mapNotNull { candidate ->
                candidate.id?.let { NoteLinkCandidate(it, candidate.title) }
            }
            val resolvedBody = NoteLinkSyntax.resolveUniqueTitleReferences(note.body, candidates)
            val saved = note.copy(id = note.id ?: nextId++, body = resolvedBody)
            val existing = notes.value.firstOrNull { it.id == saved.id }
            if (note.id != null && existing == null) throw NoteUnavailableException(note.id)
            val stored = saved.copy(
                createdAt = existing?.createdAt ?: saved.createdAt,
                isPinned = existing?.isPinned ?: saved.isPinned,
                tags = saved.tags.mapNotNull { selected -> tags.value.firstOrNull { it.id == selected.id } }
            )
            notes.value = notes.value.filterNot { it.id == stored.id } + stored
            if (existing == null) nextPinRevision(requireNotNull(stored.id))
            return stored
        }

        override suspend fun createTag(name: String, colorArgb: Long): Tag {
            require(tags.value.none { it.name.equals(name.trim(), ignoreCase = true) }) { "已有同名标签" }
            val tag = Tag(id = nextTagId++, name = name.trim(), colorArgb = colorArgb)
            tags.value = tags.value + tag
            return tag
        }

        override suspend fun updateTag(tag: Tag): Tag {
            val id = requireNotNull(tag.id)
            require(tags.value.none { it.id != id && it.name.equals(tag.name.trim(), ignoreCase = true) }) { "已有同名标签" }
            val updated = tag.copy(name = tag.name.trim())
            tags.value = tags.value.map { if (it.id == id) updated else it }
            notes.value = notes.value.map { note -> note.copy(tags = note.tags.map { if (it.id == id) updated else it }) }
            deletedNotes.value = deletedNotes.value.map { note -> note.copy(tags = note.tags.map { if (it.id == id) updated else it }) }
            return updated
        }

        override suspend fun deleteTag(id: Long): Boolean {
            if (tags.value.none { it.id == id }) return false
            tags.value = tags.value.filterNot { it.id == id }
            notes.value = notes.value.map { note -> note.copy(tags = note.tags.filterNot { it.id == id }) }
            deletedNotes.value = deletedNotes.value.map { note -> note.copy(tags = note.tags.filterNot { it.id == id }) }
            return true
        }

        override suspend fun setPinned(id: Long, isPinned: Boolean): Boolean {
            activePinCalls += 1
            maxConcurrentPinCalls = maxOf(maxConcurrentPinCalls, activePinCalls)
            return try {
                pinUpdateGate?.await()
                val existing = notes.value.firstOrNull { it.id == id } ?: return false
                notes.value = notes.value.map { note ->
                    if (note.id == id) note.copy(isPinned = isPinned) else note
                }
                nextPinRevision(id)
                existing.isPinned != isPinned
            } finally {
                activePinCalls -= 1
            }
        }

        override suspend fun changePinned(id: Long, isPinned: Boolean): PinChangeResult {
            activePinCalls += 1
            maxConcurrentPinCalls = maxOf(maxConcurrentPinCalls, activePinCalls)
            return try {
                pinUpdateGate?.await()
                if (failPinUpdates) {
                    failPinUpdates = false
                    return PinChangeResult.Failed
                }
                val existing = notes.value.firstOrNull { it.id == id } ?: return PinChangeResult.Failed
                if (existing.isPinned == isPinned) {
                    nextPinRevision(id)
                    return PinChangeResult.AlreadyInRequestedState(isPinned)
                }
                notes.value = notes.value.map { note ->
                    if (note.id == id) note.copy(isPinned = isPinned) else note
                }
                PinChangeResult.Changed(PinChange(id, existing.isPinned, isPinned, nextPinRevision(id)))
            } finally {
                activePinCalls -= 1
            }
        }

        override suspend fun undoPinned(change: PinChange): Boolean {
            if (pinRevisions[change.noteId] != change.revision) return false
            val existing = notes.value.firstOrNull { it.id == change.noteId } ?: return false
            if (existing.isPinned != change.isPinned) return false
            notes.value = notes.value.map { note ->
                if (note.id == change.noteId) note.copy(isPinned = change.previousIsPinned) else note
            }
            nextPinRevision(change.noteId)
            return true
        }

        override suspend fun softDelete(id: Long): Boolean {
            val note = notes.value.firstOrNull { it.id == id } ?: return false
            notes.value = notes.value.filterNot { it.id == id }
            deletedNotes.value = deletedNotes.value.filterNot { it.id == id } + note
            nextPinRevision(id)
            return true
        }

        override suspend fun restoreDeleted(id: Long): Boolean {
            val note = deletedNotes.value.firstOrNull { it.id == id } ?: return false
            deletedNotes.value = deletedNotes.value.filterNot { it.id == id }
            notes.value = notes.value.filterNot { it.id == id } + note
            nextPinRevision(id)
            return true
        }

        override suspend fun permanentlyDelete(id: Long): Boolean {
            val originalSize = deletedNotes.value.size
            deletedNotes.value = deletedNotes.value.filterNot { it.id == id }
            if (deletedNotes.value.size == originalSize) return false
            nextPinRevision(id)
            return true
        }

        override suspend fun emptyRecycleBin(): Int {
            val deleted = deletedNotes.value
            deletedNotes.value = emptyList()
            deleted.mapNotNull(Note::id).forEach(::nextPinRevision)
            return deleted.size
        }

        override suspend fun createBackupSnapshot(): NotesBackupSnapshot = NotesBackupSnapshot(emptyList(), emptyList())

        override suspend fun importBackup(snapshot: NotesBackupSnapshot): NotesBackupImportSummary =
            NotesBackupImportSummary(0, 0, 0, 0, 0, 0)

        private val pinRevisions = mutableMapOf<Long, Long>()

        private fun nextPinRevision(id: Long): Long =
            ((pinRevisions[id] ?: 0L) + 1L).also { pinRevisions[id] = it }
    }

    private class FakeSearchHistoryStore(initial: List<String> = emptyList()) : SearchHistoryStore {
        private var storedQueries = initial
        var savedQueries: List<String> = initial
            private set

        override fun load(): List<String> = storedQueries

        override fun save(queries: List<String>) {
            storedQueries = queries
            savedQueries = queries
        }
    }
}
