package com.ayato.notes.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.compose.material3.SnackbarHostState
import com.ayato.notes.data.Note
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.PinChange
import com.ayato.notes.data.PinChangeResult
import com.ayato.notes.data.Tag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotesListBehaviorTest {
    @Test
    fun overflowButtonLabelNamesItsNoteAndFallsBackForBlankTitle() {
        assertEquals("旅行 的笔记操作", noteOverflowLabel("旅行"))
        assertEquals("购物 的笔记操作", noteOverflowLabel("购物"))
        assertEquals("无标题笔记 的笔记操作", noteOverflowLabel(""))
        assertEquals("无标题笔记 的笔记操作", noteOverflowLabel("   "))
    }

    @Test
    fun pinActionLabelReflectsCurrentPinnedState() {
        assertEquals("置顶", pinActionLabel(isPinned = false))
        assertEquals("取消置顶", pinActionLabel(isPinned = true))
    }

    @Test
    fun noteSectionsShowOnlyNonEmptyPinnedAndOtherGroups() {
        val pinned = Note(id = 1L, title = "Pinned", body = "", updatedAt = 30L, createdAt = 10L, isPinned = true)
        val firstOther = Note(id = 2L, title = "First", body = "", updatedAt = 20L, createdAt = 10L)
        val secondOther = Note(id = 3L, title = "Second", body = "", updatedAt = 10L, createdAt = 10L)

        val sections = noteSections(listOf(firstOther, pinned, secondOther))
        assertEquals(listOf("已置顶", "其他笔记"), sections.map(NoteSection::label))
        assertEquals(listOf(pinned), sections[0].notes)
        assertEquals(listOf(firstOther, secondOther), sections[1].notes)
        assertEquals(listOf("已置顶"), noteSections(listOf(pinned)).map(NoteSection::label))
        assertEquals(listOf("其他笔记"), noteSections(listOf(firstOther)).map(NoteSection::label))
    }

    @Test
    fun selectionTogglesByStableIdAndDropsNotesOutsideTheVisibleFilter() {
        val second = Note(id = 2L, title = "Second", body = "", updatedAt = 10L, createdAt = 5L)

        assertEquals(setOf(1L), toggleSelectedNoteId(emptySet(), 1L))
        assertEquals(setOf(2L), toggleSelectedNoteId(setOf(1L, 2L), 1L))
        assertEquals(setOf(2L), retainVisibleNoteIds(setOf(1L, 2L), listOf(second)))
        assertTrue(retainVisibleNoteIds(setOf(1L), listOf(second)).isEmpty())
    }

    @Test
    fun colorFilterReturnsAllNotesOrOnlyTheSelectedColor() {
        val default = Note(id = 1L, title = "Default", body = "", updatedAt = 30L, createdAt = 10L)
        val secondary = Note(
            id = 2L,
            title = "Secondary",
            body = "",
            updatedAt = 20L,
            createdAt = 10L,
            colorKey = NoteColor.SECONDARY.key
        )
        val warm = Note(
            id = 3L,
            title = "Warm",
            body = "",
            updatedAt = 10L,
            createdAt = 10L,
            colorKey = NoteColor.WARM.key
        )
        val custom = Note(
            id = 4L,
            title = "Custom",
            body = "",
            updatedAt = 5L,
            createdAt = 5L,
            customColorArgb = 0xFF4F46E5L
        )
        val notes = listOf(default, secondary, warm, custom)

        assertEquals(notes, filterNotesByColor(notes, null))
        assertEquals(listOf(default), filterNotesByColor(notes, NoteColor.DEFAULT.key))
        assertEquals(listOf(secondary), filterNotesByColor(notes, NoteColor.SECONDARY.key))
        assertEquals(listOf(custom), filterNotesByColor(notes, null, 0xFF4F46E5L))
        assertTrue(filterNotesByColor(notes, 99).isEmpty())
    }

    @Test
    fun tagFilterMatchesAnyOfANotesMultipleTags() {
        val work = Tag(id = 11L, name = "工作", colorArgb = 0xFF6750A4L)
        val personal = Tag(id = 12L, name = "个人", colorArgb = 0xFF008577L)
        val workNote = Note(id = 1L, title = "Work", body = "", updatedAt = 30L, createdAt = 10L, tags = listOf(work, personal))
        val personalNote = Note(id = 2L, title = "Personal", body = "", updatedAt = 20L, createdAt = 10L, tags = listOf(personal))
        val untagged = Note(id = 3L, title = "Other", body = "", updatedAt = 10L, createdAt = 10L)
        val notes = listOf(workNote, personalNote, untagged)

        assertEquals(notes, filterNotesByTag(notes, null))
        assertEquals(listOf(workNote), filterNotesByTag(notes, work.id))
        assertEquals(listOf(workNote, personalNote), filterNotesByTag(notes, personal.id))
        assertTrue(filterNotesByTag(notes, Long.MAX_VALUE).isEmpty())
    }

    @Test
    fun tagHexColorsParseAndFormatAsOpaqueArgb() {
        assertEquals(0xFF4F46E5L, parseTagColorHex("#4f46e5"))
        assertEquals(0xFF4F46E5L, parseTagColorHex("4F46E5"))
        assertEquals("#4F46E5", formatTagColorHex(0xFF4F46E5L))
        assertNull(parseTagColorHex("#12G456"))
        assertNull(parseTagColorHex("#123"))
    }

    @Test
    fun noteHexColorsRequireSixHexDigitsAndNormalizeToOpaqueArgb() {
        assertEquals(0xFF4F46E5L, parseOpaqueColorHex("#4f46e5"))
        assertEquals(0xFF4F46E5L, parseOpaqueColorHex("4F46E5"))
        assertEquals("#4F46E5", formatOpaqueColorHex(0xFF4F46E5L))
        assertNull(parseOpaqueColorHex("#12G456"))
        assertNull(parseOpaqueColorHex("#123"))
        assertNull(parseOpaqueColorHex("#FF4F46E5"))
    }

    @Test
    fun scrollingDownCollapsesTheNewNoteFab() {
        assertFalse(
            fabExpandedForScroll(
                previousIndex = 0,
                previousOffset = 0,
                currentIndex = 0,
                currentOffset = 24,
                currentlyExpanded = true
            )
        )
    }

    @Test
    fun scrollingUpExpandsTheNewNoteFab() {
        assertTrue(
            fabExpandedForScroll(
                previousIndex = 2,
                previousOffset = 24,
                currentIndex = 1,
                currentOffset = 12,
                currentlyExpanded = false
            )
        )
    }

    @Test
    fun latestPinOperationReplacesSnackbarAndOnlyLatestUndoRuns() = runTest {
        val hostState = SnackbarHostState()
        val controller = PinSnackbarController(this, hostState)
        val undoRevisions = mutableListOf<Long>()
        val first = PinChange(noteId = 1L, previousIsPinned = false, isPinned = true, revision = 1L)
        val latest = PinChange(noteId = 1L, previousIsPinned = true, isPinned = false, revision = 2L)

        val firstOperation = controller.beginOperation()
        controller.completeOperation(firstOperation, PinChangeResult.Changed(first)) {
            undoRevisions += it.revision
            true
        }
        runCurrent()
        assertEquals("笔记已置顶", hostState.currentSnackbarData?.visuals?.message)

        val latestOperation = controller.beginOperation()
        controller.completeOperation(latestOperation, PinChangeResult.Changed(latest)) {
            undoRevisions += it.revision
            true
        }
        runCurrent()
        assertEquals("已取消置顶", hostState.currentSnackbarData?.visuals?.message)
        assertEquals("撤销", hostState.currentSnackbarData?.visuals?.actionLabel)

        checkNotNull(hostState.currentSnackbarData).performAction()
        runCurrent()
        assertEquals(listOf(latest.revision), undoRevisions)
        assertNull(hostState.currentSnackbarData)
    }

    @Test
    fun newPinRequestCancelsAndJoinsAnInFlightUndoBeforeMutating() = runTest {
        val hostState = SnackbarHostState()
        val controller = PinSnackbarController(this, hostState)
        val undoStarted = CompletableDeferred<Unit>()
        val releaseUndo = CompletableDeferred<Unit>()
        val mutations = mutableListOf<String>()
        val oldChange = PinChange(noteId = 1L, previousIsPinned = false, isPinned = true, revision = 1L)

        val oldOperation = controller.beginOperation()
        controller.completeOperation(oldOperation, PinChangeResult.Changed(oldChange)) {
            undoStarted.complete(Unit)
            releaseUndo.await()
            mutations += "old undo"
            true
        }
        runCurrent()
        checkNotNull(hostState.currentSnackbarData).performAction()
        runCurrent()
        assertTrue(undoStarted.isCompleted)

        val newOperation = async {
            val operationId = controller.beginOperation()
            assertTrue(controller.isLatest(operationId))
            mutations += "new pin"
            controller.completeOperation(
                operationId,
                PinChangeResult.AlreadyInRequestedState(isPinned = true)
            ) { true }
        }
        runCurrent()
        newOperation.await()
        releaseUndo.complete(Unit)
        runCurrent()
        assertEquals(listOf("new pin"), mutations)
        assertEquals("笔记已置顶", hostState.currentSnackbarData?.visuals?.message)
        hostState.currentSnackbarData?.dismiss()
        runCurrent()
    }

    @Test
    fun overlappingOperationsBothWaitForTheSuspendedUndoCallerJoin() = runTest {
        val hostState = SnackbarHostState()
        val controller = PinSnackbarController(this, hostState)
        val undoStarted = CompletableDeferred<Unit>()
        val releaseUndo = CompletableDeferred<Unit>()
        val crossedBarrier = mutableListOf<String>()
        val change = PinChange(noteId = 1L, previousIsPinned = false, isPinned = true, revision = 1L)

        val oldOperation = controller.beginOperation()
        controller.completeOperation(oldOperation, PinChangeResult.Changed(change)) {
            undoStarted.complete(Unit)
            withContext(NonCancellable) { releaseUndo.await() }
            true
        }
        runCurrent()
        checkNotNull(hostState.currentSnackbarData).performAction()
        runCurrent()
        assertTrue(undoStarted.isCompleted)

        val operationA = async {
            controller.beginOperation().also { crossedBarrier += "A" }
        }
        runCurrent()
        assertFalse(operationA.isCompleted)

        val operationB = async {
            controller.beginOperation().also { crossedBarrier += "B" }
        }
        runCurrent()
        assertFalse(operationA.isCompleted)
        assertFalse(operationB.isCompleted)
        assertTrue(crossedBarrier.isEmpty())

        releaseUndo.complete(Unit)
        runCurrent()
        assertEquals(setOf("A", "B"), crossedBarrier.toSet())
        assertTrue(operationA.await() != operationB.await())
    }

    @Test
    fun alreadyPinnedIsSuccessfulNoOpWhileDatabaseFailureShowsFailure() = runTest {
        val hostState = SnackbarHostState()
        val controller = PinSnackbarController(this, hostState)
        val undo: suspend (PinChange) -> Boolean = { true }

        val noOpOperation = controller.beginOperation()
        controller.completeOperation(
            noOpOperation,
            PinChangeResult.AlreadyInRequestedState(isPinned = true),
            undo
        )
        runCurrent()
        assertEquals("笔记已置顶", hostState.currentSnackbarData?.visuals?.message)
        assertNull(hostState.currentSnackbarData?.visuals?.actionLabel)

        val failedOperation = controller.beginOperation()
        controller.completeOperation(failedOperation, PinChangeResult.Failed, undo)
        runCurrent()
        assertEquals("置顶操作失败，请重试", hostState.currentSnackbarData?.visuals?.message)
        hostState.currentSnackbarData?.dismiss()
        runCurrent()
    }

    @Test
    fun animatorDurationScaleUsesListenerFromApi33AndDisablesMotionAtZero() {
        assertFalse(usesAnimatorDurationScaleChangeListener(apiLevel = 32))
        assertTrue(usesAnimatorDurationScaleChangeListener(apiLevel = 33))
        assertTrue(animatorMotionEnabledForScale(0.5f))
        assertFalse(animatorMotionEnabledForScale(0f))
    }

    @Test
    fun animatorDurationScaleIsReadAgainWhenLifecycleResumes() {
        val owner = TestLifecycleOwner()
        var motionEnabled = true
        val observedValues = mutableListOf<Boolean>()
        val observer = AnimatorDurationScaleObserver({ motionEnabled }, observedValues::add)

        observer.onStateChanged(owner, Lifecycle.Event.ON_RESUME)
        assertEquals(listOf(true), observedValues)

        motionEnabled = false
        observer.onStateChanged(owner, Lifecycle.Event.ON_PAUSE)
        observer.onStateChanged(owner, Lifecycle.Event.ON_RESUME)
        assertEquals(listOf(true, false), observedValues)
    }

    private class TestLifecycleOwner : LifecycleOwner {
        override val lifecycle: Lifecycle
            get() = error("AnimatorDurationScaleObserver does not inspect the lifecycle owner")
    }
}
