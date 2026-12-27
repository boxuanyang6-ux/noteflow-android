package com.ayato.notes.transfer

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.ayato.notes.data.Note
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.NoteEntity
import com.ayato.notes.data.NoteLinkSyntax
import com.ayato.notes.data.NotesBackupNote
import com.ayato.notes.data.NotesDatabase
import com.ayato.notes.data.NotesRepository
import com.ayato.notes.data.RoomNotesRepository
import com.ayato.notes.data.Tag
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class NoteBackupRoomRoundTripTest {
    private val attachmentRoots = mutableListOf<File>()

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
                    customColorArgb = 0xFF4F46E5L,
                    isArchived = true,
                    contentFormat = "markdown"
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
                    tags = listOf(personal),
                    contentFormat = "plain-text"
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
            assertEquals(active.isArchived, restoredActive.isArchived)
            assertEquals(active.contentFormat, restoredActive.contentFormat)
            assertEquals(setOf(work.id, personal.id), restoredActive.tagIds.map { it.toLong() }.toSet())
            assertEquals(deleted.title, restoredDeleted.title)
            assertEquals(deleted.body, restoredDeleted.body)
            assertEquals(deleted.createdAt, restoredDeleted.createdAt)
            assertEquals(deleted.updatedAt, restoredDeleted.updatedAt)
            assertEquals(deleted.isPinned, restoredDeleted.isPinned)
            assertEquals(NoteColor.WARM.key, restoredDeleted.colorKey)
            assertEquals(null, restoredDeleted.customColorArgb)
            assertEquals(deleted.isArchived, restoredDeleted.isArchived)
            assertEquals(deleted.contentFormat, restoredDeleted.contentFormat)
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

    @Test
    fun stable_note_links_keep_forward_backlinks_through_rename_delete_restore_and_permanent_delete() = runBlocking {
        val (database, repository) = newRepository()
        try {
            val source = repository.upsert(Note(title = "Source", body = "Draft", createdAt = 10, updatedAt = 20))
            val target = repository.upsert(Note(title = "Original title", body = "Target body", createdAt = 11, updatedAt = 21))
            val sourceId = requireNotNull(source.id)
            val targetId = requireNotNull(target.id)
            val stableBody = "Related: ${NoteLinkSyntax.format(targetId, target.title)}"
            repository.upsert(source.copy(body = stableBody))

            var outgoing = repository.observeOutgoingNoteLinks(sourceId).first().single()
            assertEquals(targetId, outgoing.targetNoteId)
            assertEquals("Original title", outgoing.resolvedTargetTitle)
            assertEquals(sourceId, repository.observeNoteBacklinks(targetId).first().single().sourceNoteId)

            repository.upsert(target.copy(title = "Renamed title"))
            outgoing = repository.observeOutgoingNoteLinks(sourceId).first().single()
            assertEquals("Renamed title", outgoing.resolvedTargetTitle)
            assertEquals(stableBody, repository.getById(sourceId)?.body)
            assertEquals(targetId, repository.resolveNoteLinkTarget(targetId)?.id)

            assertTrue(repository.softDelete(targetId))
            outgoing = repository.observeOutgoingNoteLinks(sourceId).first().single()
            assertEquals(true, outgoing.targetIsDeleted)
            assertEquals(true, repository.resolveNoteLinkTarget(targetId)?.isDeleted)

            assertTrue(repository.restoreDeleted(targetId))
            outgoing = repository.observeOutgoingNoteLinks(sourceId).first().single()
            assertEquals(false, outgoing.targetIsDeleted)
            assertEquals(false, repository.resolveNoteLinkTarget(targetId)?.isDeleted)

            assertTrue(repository.softDelete(targetId))
            assertTrue(repository.permanentlyDelete(targetId))
            outgoing = repository.observeOutgoingNoteLinks(sourceId).first().single()
            assertNull(outgoing.resolvedTargetTitle)
            assertNull(outgoing.targetIsDeleted)
            assertNull(repository.resolveNoteLinkTarget(targetId))
            assertEquals(sourceId, repository.observeNoteBacklinks(targetId).first().single().sourceNoteId)
        } finally {
            database.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun room_repository_auto_links_only_unique_existing_titles() = runBlocking {
        val (database, repository) = newRepository()
        try {
            val unique = repository.upsert(Note(title = "Unique", body = "Target", createdAt = 1, updatedAt = 2))
            repository.upsert(Note(title = "Repeated", body = "First", createdAt = 3, updatedAt = 4))
            repository.upsert(Note(title = "repeated", body = "Second", createdAt = 5, updatedAt = 6))
            val source = repository.upsert(
                Note(title = "Source", body = "See [[Unique]] and [[Repeated]]", createdAt = 7, updatedAt = 8)
            )

            assertEquals(
                "See ${NoteLinkSyntax.format(requireNotNull(unique.id), "Unique")} and [[Repeated]]",
                source.body
            )
            assertEquals(
                listOf(unique.id),
                repository.observeOutgoingNoteLinks(requireNotNull(source.id)).first().map { it.targetNoteId }
            )
        } finally {
            database.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun actual_zip_restore_remaps_stable_target_ids_when_both_note_ids_conflict() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val sourceTarget = sourceRepository.upsert(Note(title = "Linked target", body = "Target body", createdAt = 1, updatedAt = 2))
            val sourceNote = sourceRepository.upsert(Note(title = "Source note", body = "Draft", createdAt = 3, updatedAt = 4))
            sourceRepository.upsert(
                sourceNote.copy(body = NoteLinkSyntax.format(requireNotNull(sourceTarget.id), sourceTarget.title))
            )
            val zip = ByteArrayOutputStream().also { NoteBackupTransfer.writeArchive(it, sourceRepository) }.toByteArray()

            val localConflict = targetRepository.upsert(Note(title = "Local conflict", body = "Keep this", createdAt = 5, updatedAt = 6))
            assertEquals(sourceTarget.id, localConflict.id)
            val result = NoteBackupTransfer.restoreArchive(zip, targetRepository)

            assertEquals(2, result.importedNotes)
            assertEquals(2, result.reassignedNoteIds)
            assertEquals("Local conflict", targetRepository.getById(requireNotNull(localConflict.id))?.title)
            val imported = targetRepository.createBackupSnapshot().notes
            val importedTarget = imported.single { it.title == "Linked target" }
            val importedSource = imported.single { it.title == "Source note" }
            assertEquals(2L, importedTarget.id)
            assertEquals(3L, importedSource.id)
            assertEquals(NoteLinkSyntax.format(importedTarget.id, "Linked target"), importedSource.body)
            val outgoing = targetRepository.observeOutgoingNoteLinks(importedSource.id).first().single()
            assertEquals(importedTarget.id, outgoing.targetNoteId)
            assertEquals("Linked target", outgoing.resolvedTargetTitle)
        } finally {
            sourceDb.close()
            targetDb.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun zip_restore_maps_link_targets_to_existing_duplicate_notes_instead_of_a_conflicting_id() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val sourceTarget = sourceRepository.upsert(Note(title = "Same target", body = "Same body", createdAt = 1, updatedAt = 2))
            val source = sourceRepository.upsert(Note(title = "Source", body = "Draft", createdAt = 3, updatedAt = 4))
            sourceRepository.upsert(source.copy(body = NoteLinkSyntax.format(requireNotNull(sourceTarget.id), sourceTarget.title)))
            val zip = ByteArrayOutputStream().also { NoteBackupTransfer.writeArchive(it, sourceRepository) }.toByteArray()

            val existingDuplicate = targetRepository.upsert(Note(title = "Same target", body = "Same body", createdAt = 90, updatedAt = 91))
            val result = NoteBackupTransfer.restoreArchive(zip, targetRepository)

            assertEquals(1, result.importedNotes)
            assertEquals(1, result.duplicateNotesSkipped)
            val restoredSource = targetRepository.createBackupSnapshot().notes.single { it.title == "Source" }
            assertEquals(NoteLinkSyntax.format(requireNotNull(existingDuplicate.id), "Same target"), restoredSource.body)
            val outgoing = targetRepository.observeOutgoingNoteLinks(restoredSource.id).first().single()
            assertEquals(existingDuplicate.id, outgoing.targetNoteId)
            assertEquals("Same target", outgoing.resolvedTargetTitle)
        } finally {
            sourceDb.close()
            targetDb.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun zip_restore_keeps_permanently_broken_link_from_binding_to_local_id_collision() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val sourceNote = sourceRepository.upsert(Note(title = "Source", body = "Draft", createdAt = 1, updatedAt = 2))
            val deletedTarget = sourceRepository.upsert(Note(title = "Deleted target", body = "Gone", createdAt = 3, updatedAt = 4))
            sourceRepository.upsert(
                sourceNote.copy(body = NoteLinkSyntax.format(requireNotNull(deletedTarget.id), deletedTarget.title))
            )
            assertTrue(sourceRepository.softDelete(requireNotNull(deletedTarget.id)))
            assertTrue(sourceRepository.permanentlyDelete(requireNotNull(deletedTarget.id)))
            val zip = ByteArrayOutputStream().also { NoteBackupTransfer.writeArchive(it, sourceRepository) }.toByteArray()

            targetRepository.upsert(Note(title = "Local one", body = "Keep one", createdAt = 5, updatedAt = 6))
            val collision = targetRepository.upsert(Note(title = "Unrelated local", body = "Keep two", createdAt = 7, updatedAt = 8))
            assertEquals(deletedTarget.id, collision.id)

            val result = NoteBackupTransfer.restoreArchive(zip, targetRepository)
            assertEquals(1, result.importedNotes)
            assertEquals(1, result.reassignedNoteIds)
            val restored = targetRepository.createBackupSnapshot().notes.single { it.title == "Source" }
            val remappedLink = NoteLinkSyntax.extract(restored.body).single()
            assertNotEquals(collision.id, remappedLink.targetNoteId)
            assertTrue(remappedLink.targetNoteId > requireNotNull(collision.id))

            val outgoing = targetRepository.observeOutgoingNoteLinks(requireNotNull(restored.id)).first().single()
            assertEquals(remappedLink.targetNoteId, outgoing.targetNoteId)
            assertEquals("Deleted target", outgoing.targetTitleAtLink)
            assertNull(outgoing.resolvedTargetTitle)
            assertNull(outgoing.targetIsDeleted)

            val future = targetRepository.upsert(Note(title = "Future note", body = "New ID", createdAt = 9, updatedAt = 10))
            assertTrue(requireNotNull(future.id) > remappedLink.targetNoteId)
        } finally {
            sourceDb.close()
            targetDb.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun actual_zip_audio_backup_restores_bytes_and_metadata_into_clean_room_and_file_directory() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val tag = sourceRepository.createTag("语音", 0xFF6750A4L)
            val note = sourceRepository.upsert(
                Note(
                    title = "采访记录",
                    body = "逐字稿稍后整理",
                    createdAt = 1_700_000_010_001,
                    updatedAt = 1_700_000_010_099,
                    isPinned = true,
                    tags = listOf(tag)
                )
            )
            val audioBytes = byteArrayOf(0, 9, 18, 27, 36, 45, 54, 63, 0x7F)
            val sourceFile = File.createTempFile("noteflow-test-audio-", ".m4a")
            sourceFile.writeBytes(audioBytes)
            val savedAttachment = sourceRepository.saveAudioAttachment(
                requireNotNull(note.id), sourceFile, durationMs = 12_345, fileName = "采访.m4a"
            )
            sourceFile.delete()
            assertEquals(audioBytes.size.toLong(), savedAttachment.byteCount)

            val exported = ByteArrayOutputStream().also { NoteBackupTransfer.writeArchive(it, sourceRepository) }.toByteArray()
            assertTrue(targetRepository.createBackupSnapshot().notes.isEmpty())
            assertTrue(targetRepository.createBackupSnapshot().attachments.isEmpty())
            val result = NoteBackupTransfer.restoreArchive(exported, targetRepository)

            assertEquals(1, result.importedNotes)
            assertEquals(1, result.importedAttachments)
            assertEquals(0, result.skippedAttachments)
            val restoredNote = targetRepository.createBackupSnapshot().notes.single()
            assertEquals(note.title, restoredNote.title)
            assertEquals(note.body, restoredNote.body)
            assertEquals(note.createdAt, restoredNote.createdAt)
            assertEquals(note.updatedAt, restoredNote.updatedAt)
            assertEquals(note.isPinned, restoredNote.isPinned)
            assertEquals(listOf(tag.id), restoredNote.tagIds)
            val restoredAttachment = targetRepository.audioAttachments(restoredNote.id).single()
            assertNotEquals(savedAttachment.id, restoredAttachment.id)
            assertEquals(restoredNote.id, restoredAttachment.noteId)
            assertEquals(savedAttachment.fileName, restoredAttachment.fileName)
            assertEquals(savedAttachment.mimeType, restoredAttachment.mimeType)
            assertEquals(savedAttachment.byteCount, restoredAttachment.byteCount)
            assertEquals(savedAttachment.durationMs, restoredAttachment.durationMs)
            assertEquals(savedAttachment.createdAt, restoredAttachment.createdAt)
            assertTrue(requireNotNull(targetRepository.audioAttachmentFile(restoredAttachment.id)).readBytes().contentEquals(audioBytes))
            val reExported = targetRepository.createBackupSnapshot().attachments.single()
            assertTrue(reExported.bytes.contentEquals(audioBytes))
        } finally {
            sourceDb.close()
            targetDb.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun attachment_follows_reassigned_note_id_and_duplicate_note_skips_its_audio() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val sourceNote = sourceRepository.upsert(Note(title = "来源", body = "内容", createdAt = 1, updatedAt = 2))
            val bytes = byteArrayOf(7, 6, 5, 4)
            val temp = File.createTempFile("noteflow-test-audio-", ".m4a").apply { writeBytes(bytes) }
            sourceRepository.saveAudioAttachment(requireNotNull(sourceNote.id), temp, 2_000, "来源.m4a")
            temp.delete()
            val zip = ByteArrayOutputStream().also { NoteBackupTransfer.writeArchive(it, sourceRepository) }.toByteArray()
            val conflictingLocal = targetRepository.upsert(Note(title = "本地", body = "不同内容", createdAt = 3, updatedAt = 4))
            assertEquals(sourceNote.id, conflictingLocal.id)

            val imported = NoteBackupTransfer.restoreArchive(zip, targetRepository)
            assertEquals(1, imported.reassignedNoteIds)
            val importedNote = targetRepository.createBackupSnapshot().notes.single { it.title == "来源" }
            val linked = targetRepository.audioAttachments(importedNote.id).single()
            assertNotEquals(sourceNote.id, linked.noteId)
            assertTrue(requireNotNull(targetRepository.audioAttachmentFile(linked.id)).readBytes().contentEquals(bytes))

            val duplicateDbPair = newRepository()
            val (duplicateDb, duplicateRepository) = duplicateDbPair
            try {
                duplicateRepository.upsert(Note(title = "来源", body = "内容", createdAt = 90, updatedAt = 91))
                val duplicateResult = NoteBackupTransfer.restoreArchive(zip, duplicateRepository)
                assertEquals(1, duplicateResult.duplicateNotesSkipped)
                assertEquals(1, duplicateResult.skippedAttachments)
                assertTrue(duplicateRepository.createBackupSnapshot().attachments.isEmpty())
            } finally {
                duplicateDb.close()
            }
        } finally {
            sourceDb.close()
            targetDb.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun soft_delete_keeps_audio_and_permanent_delete_removes_metadata_and_private_file() = runBlocking {
        val (database, repository) = newRepository()
        try {
            val note = repository.upsert(Note(title = "保留录音", body = "内容", createdAt = 10, updatedAt = 20))
            val bytes = byteArrayOf(1, 3, 3, 7, 9)
            val temp = File.createTempFile("noteflow-test-audio-", ".m4a").apply { writeBytes(bytes) }
            val attachment = repository.saveAudioAttachment(requireNotNull(note.id), temp, 3_000, "保留.m4a")
            temp.delete()
            val file = requireNotNull(repository.audioAttachmentFile(attachment.id))

            assertTrue(repository.softDelete(requireNotNull(note.id)))
            assertEquals(1, repository.audioAttachments(requireNotNull(note.id)).size)
            assertTrue(file.exists())
            assertTrue(repository.restoreDeleted(requireNotNull(note.id)))
            assertTrue(file.readBytes().contentEquals(bytes))
            assertTrue(repository.softDelete(requireNotNull(note.id)))
            assertTrue(repository.permanentlyDelete(requireNotNull(note.id)))

            assertTrue(repository.audioAttachments(requireNotNull(note.id)).isEmpty())
            assertFalse(file.exists())
        } finally {
            database.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun deleting_one_audio_and_emptying_recycle_bin_remove_only_their_private_files() = runBlocking {
        val (database, repository) = newRepository()
        try {
            suspend fun addAudio(note: Note, bytes: ByteArray, name: String) = run {
                val savedNote = repository.upsert(note)
                val temp = File.createTempFile("noteflow-test-audio-", ".m4a").apply { writeBytes(bytes) }
                val attachment = repository.saveAudioAttachment(requireNotNull(savedNote.id), temp, 1_500, name)
                temp.delete()
                savedNote to (attachment to requireNotNull(repository.audioAttachmentFile(attachment.id)))
            }
            val active = addAudio(Note(title = "活动", body = "保留", createdAt = 1, updatedAt = 1), byteArrayOf(1, 2), "active.m4a")
            val deleted = addAudio(Note(title = "回收站", body = "清空", createdAt = 2, updatedAt = 2), byteArrayOf(3, 4), "deleted.m4a")
            val deletedId = requireNotNull(deleted.first.id)
            assertTrue(repository.softDelete(deletedId))

            val activeAttachment = active.second.first
            val activeFile = active.second.second
            assertTrue(repository.deleteAudioAttachment(activeAttachment.id))
            assertFalse(activeFile.exists())
            assertTrue(repository.audioAttachments(requireNotNull(active.first.id)).isEmpty())

            val kept = addAudio(active.first, byteArrayOf(5, 6, 7), "keep.m4a")
            val keptFile = kept.second.second
            val deletedFile = deleted.second.second
            assertEquals(1, repository.emptyRecycleBin())
            assertFalse(deletedFile.exists())
            assertTrue(keptFile.exists())
            assertEquals(1, repository.audioAttachments(requireNotNull(active.first.id)).size)
        } finally {
            database.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    @Test
    fun actual_zip_image_backup_restores_bytes_and_metadata_into_clean_room_then_respects_soft_and_permanent_delete() = runBlocking {
        val (sourceDb, sourceRepository) = newRepository()
        val (targetDb, targetRepository) = newRepository()
        try {
            val tag = sourceRepository.createTag("图片", 0xFF6750A4L)
            val note = sourceRepository.upsert(
                Note(
                    title = "白板记录",
                    body = "确认后的 OCR 正文",
                    createdAt = 1_700_000_020_001,
                    updatedAt = 1_700_000_020_099,
                    isPinned = true,
                    colorKey = NoteColor.SECONDARY.key,
                    tags = listOf(tag)
                )
            )
            val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x31, 0x32, 0x33)
            val sourceAttachment = sourceRepository.saveImageAttachment(
                requireNotNull(note.id),
                ByteArrayInputStream(imageBytes),
                "白板照片.jpeg",
                "IMAGE/JPEG; charset=binary"
            )
            val sourceImageFile = requireNotNull(sourceRepository.imageAttachmentFile(sourceAttachment.id))
            val sourceSnapshot = sourceRepository.createBackupSnapshot()
            assertTrue(sourceSnapshot.imageAttachments.single().bytes.contentEquals(imageBytes))

            val actualZip = ByteArrayOutputStream().also { NoteBackupTransfer.writeArchive(it, sourceRepository) }.toByteArray()
            assertTrue(targetRepository.createBackupSnapshot().notes.isEmpty())
            assertTrue(targetRepository.createBackupSnapshot().imageAttachments.isEmpty())
            val imported = NoteBackupTransfer.restoreArchive(actualZip, targetRepository)

            assertEquals(1, imported.importedNotes)
            assertEquals(1, imported.importedImageAttachments)
            assertEquals(0, imported.skippedImageAttachments)
            val restoredNote = targetRepository.createBackupSnapshot().notes.single()
            assertEquals(note.title, restoredNote.title)
            assertEquals(note.body, restoredNote.body)
            assertEquals(note.createdAt, restoredNote.createdAt)
            assertEquals(note.updatedAt, restoredNote.updatedAt)
            assertEquals(note.isPinned, restoredNote.isPinned)
            assertEquals(note.colorKey, restoredNote.colorKey)
            assertEquals(listOf(tag.id), restoredNote.tagIds)
            val restoredAttachment = targetRepository.imageAttachments(restoredNote.id).single()
            assertNotEquals(sourceAttachment.id, restoredAttachment.id)
            assertEquals(restoredNote.id, restoredAttachment.noteId)
            assertEquals("白板照片.jpg", restoredAttachment.fileName)
            assertEquals("image/jpeg", restoredAttachment.mimeType)
            assertEquals(imageBytes.size.toLong(), restoredAttachment.byteCount)
            assertEquals(sourceAttachment.createdAt, restoredAttachment.createdAt)
            val restoredFile = requireNotNull(targetRepository.imageAttachmentFile(restoredAttachment.id))
            assertTrue(restoredFile.readBytes().contentEquals(imageBytes))
            assertNotEquals(sourceImageFile.canonicalPath, restoredFile.canonicalPath)
            assertTrue(targetRepository.createBackupSnapshot().imageAttachments.single().bytes.contentEquals(imageBytes))

            val duplicate = NoteBackupTransfer.restoreArchive(actualZip, targetRepository)
            assertEquals(1, duplicate.duplicateNotesSkipped)
            assertEquals(0, duplicate.importedImageAttachments)
            assertEquals(1, duplicate.skippedImageAttachments)
            assertEquals(1, targetRepository.imageAttachments(restoredNote.id).size)

            assertTrue(targetRepository.softDelete(requireNotNull(restoredNote.id)))
            assertEquals(1, targetRepository.imageAttachments(restoredNote.id).size)
            assertTrue(restoredFile.exists())
            assertTrue(targetRepository.restoreDeleted(requireNotNull(restoredNote.id)))
            assertTrue(targetRepository.softDelete(requireNotNull(restoredNote.id)))
            assertTrue(targetRepository.permanentlyDelete(requireNotNull(restoredNote.id)))
            assertTrue(targetRepository.imageAttachments(restoredNote.id).isEmpty())
            assertFalse(restoredFile.exists())
        } finally {
            sourceDb.close()
            targetDb.close()
            attachmentRoots.forEach(File::deleteRecursively)
            attachmentRoots.clear()
        }
    }

    private fun newRepository(): Pair<NotesDatabase, NotesRepository> {
        val database = Room.inMemoryDatabaseBuilder<NotesDatabase>()
            .setDriver(BundledSQLiteDriver())
            .build()
        val root = Files.createTempDirectory("noteflow-attachments-").toFile()
        attachmentRoots += root
        return database to RoomNotesRepository(database.noteDao(), root)
    }
}
