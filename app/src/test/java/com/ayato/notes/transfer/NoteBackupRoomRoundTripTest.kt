package com.ayato.notes.transfer

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.ayato.notes.data.Note
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.NoteEntity
import com.ayato.notes.data.NotesBackupNote
import com.ayato.notes.data.NotesDatabase
import com.ayato.notes.data.NotesRepository
import com.ayato.notes.data.RoomNotesRepository
import com.ayato.notes.data.Tag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class NoteBackupRoomRoundTripTest {
    @Test
    fun actual_room_export_import_into_clean_database_preserves_every_note_field_and_tag_link() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val work = sourceRepository.createTag("工作", 0xFF6750A4L)
            val personal = sourceRepository.createTag("个人", 0xFF008577L)
            val active = sourceRepository.upsert(
                Note(
                    title = "发布清单",
                    body = "## 本周\n- [ ] 备份实现\n- [x] 保留 Markdown\n",
                    createdAt = 1_700_000_000_001,
                    updatedAt = 1_700_000_000_099,
                    isPinned = true,
                    colorKey = NoteColor.TERTIARY.key,
                    tags = listOf(work, personal),
                    customColorArgb = 0xFF4F46E5L
                )
            )
            val deleted = sourceRepository.upsert(
                Note(
                    title = "已删除笔记",
                    body = "回收站状态也要恢复",
                    createdAt = 1_600_000_000_111,
                    updatedAt = 1_600_000_000_222,
                    isPinned = false,
                    colorKey = NoteColor.WARM.key,
                    tags = listOf(personal)
                )
            )
            assertTrue(sourceRepository.softDelete(requireNotNull(deleted.id)))
            val sourceSnapshot = sourceRepository.createBackupSnapshot()

            val output = ByteArrayOutputStream()
            NoteBackupTransfer.writeArchive(output, sourceRepository)
            val actualZipFromRoom = output.toByteArray()
            assertTrue(actualZipFromRoom.isNotEmpty())
            assertTrue(targetRepository.createBackupSnapshot().notes.isEmpty())
            assertTrue(targetRepository.createBackupSnapshot().tags.isEmpty())

            val result = NoteBackupTransfer.restoreArchive(actualZipFromRoom, targetRepository)
            assertEquals(2, result.importedNotes)
            assertEquals(0, result.duplicateNotesSkipped)
            assertEquals(0, result.reassignedNoteIds)
            assertEquals(2, result.importedTags)
            assertEquals(0, result.renamedTags)

            val restoredSnapshot = targetRepository.createBackupSnapshot()
            assertEquals(sourceSnapshot, restoredSnapshot)
            val restoredActive = restoredSnapshot.notes.single { !it.isDeleted }
            val restoredDeleted = restoredSnapshot.notes.single { it.isDeleted }
            assertEquals(active.title, restoredActive.title)
            assertEquals(active.body, restoredActive.body)
            assertTrue(restoredActive.body.contains("- [ ]"))
            assertTrue(restoredActive.body.contains("- [x]"))
            assertEquals(active.createdAt, restoredActive.createdAt)
            assertEquals(active.updatedAt, restoredActive.updatedAt)
            assertEquals(active.isPinned, restoredActive.isPinned)
            assertEquals(active.colorKey, restoredActive.colorKey)
            assertEquals(active.customColorArgb, restoredActive.customColorArgb)
            assertEquals(setOf(work.id, personal.id), restoredActive.tagIds.map { it.toLong() }.toSet())
            assertEquals(deleted.title, restoredDeleted.title)
            assertEquals(deleted.body, restoredDeleted.body)
            assertEquals(deleted.createdAt, restoredDeleted.createdAt)
            assertEquals(deleted.updatedAt, restoredDeleted.updatedAt)
            assertEquals(deleted.isPinned, restoredDeleted.isPinned)
            assertEquals(NoteColor.WARM.key, restoredDeleted.colorKey)
            assertEquals(null, restoredDeleted.customColorArgb)
            assertTrue(restoredDeleted.isDeleted)
            assertEquals(listOf(personal.id), restoredDeleted.tagIds.map { it.toLong() })

            assertTrue(targetRepository.setPinned(requireNotNull(active.id), false))
            val secondImport = NoteBackupTransfer.restoreArchive(actualZipFromRoom, targetRepository)
            assertEquals(0, secondImport.importedNotes)
            assertEquals(2, secondImport.duplicateNotesSkipped)
            assertEquals(2, secondImport.reusedTags)
            val stillLocal = targetRepository.createBackupSnapshot()
            assertFalse(stillLocal.notes.single { it.id == active.id }.isPinned)
            assertEquals(2, stillLocal.notes.size)
        } finally {
            sourceDb.close()
            targetDb.close()
        }
    }

    @Test
    fun id_conflict_allocates_new_note_and_tag_ids_without_overwriting_local_rows() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val sourceTag = sourceRepository.createTag("源标签", 0xFF6750A4L)
            val sourceNote = sourceRepository.upsert(
                Note(
                    title = "外部内容",
                    body = "- [ ] 完整迁入",
                    createdAt = 31,
                    updatedAt = 47,
                    isPinned = true,
                    colorKey = NoteColor.PRIMARY.key,
                    tags = listOf(sourceTag),
                    customColorArgb = 0xFF123456L
                )
            )
            assertEquals(1L, sourceNote.id)
            assertEquals(1L, sourceTag.id)
            val output = ByteArrayOutputStream()
            NoteBackupTransfer.writeArchive(output, sourceRepository)

            val localTag = targetRepository.createTag("本地标签", 0xFF008577L)
            val localNote = targetRepository.upsert(
                Note(
                    title = "本地原稿",
                    body = "不要覆盖",
                    createdAt = 5,
                    updatedAt = 9,
                    isPinned = false,
                    colorKey = NoteColor.WARM.key
                )
            )
            assertEquals(sourceTag.id, localTag.id)
            assertEquals(sourceNote.id, localNote.id)

            val result = NoteBackupTransfer.restoreArchive(output.toByteArray(), targetRepository)
            assertEquals(1, result.importedNotes)
            assertEquals(0, result.duplicateNotesSkipped)
            assertEquals(1, result.reassignedNoteIds)
            assertEquals(1, result.importedTags)

            assertEquals(localNote, targetRepository.getById(requireNotNull(localNote.id)))
            val restored = targetRepository.createBackupSnapshot().notes.single { it.title == sourceNote.title }
            assertNotEquals(sourceNote.id, restored.id)
            assertEquals(sourceNote.title, restored.title)
            assertEquals(sourceNote.body, restored.body)
            assertEquals(sourceNote.createdAt, restored.createdAt)
            assertEquals(sourceNote.updatedAt, restored.updatedAt)
            assertEquals(sourceNote.isPinned, restored.isPinned)
            assertEquals(sourceNote.colorKey, restored.colorKey)
            assertEquals(sourceNote.customColorArgb, restored.customColorArgb)
            val tagMap = targetRepository.createBackupSnapshot().tags.associateBy { it.id }
            val restoredTag = tagMap[restored.tagIds.single()]
            assertNotNull(restoredTag)
            assertEquals("源标签", restoredTag?.name)
            assertEquals(0xFF6750A4L, restoredTag?.colorArgb)
            assertEquals("本地标签", targetRepository.createBackupSnapshot().tags.single { it.id == localTag.id }.name)
        } finally {
            sourceDb.close()
            targetDb.close()
        }
    }

    private fun newRepository(): Pair<NotesDatabase, NotesRepository> {
        val database = Room.inMemoryDatabaseBuilder<NotesDatabase>()
            .setDriver(BundledSQLiteDriver())
            .build()
        return database to RoomNotesRepository(database.noteDao())
    }
}
