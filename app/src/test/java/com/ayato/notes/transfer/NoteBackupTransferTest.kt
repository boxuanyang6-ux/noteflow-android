package com.ayato.notes.transfer

import com.ayato.notes.data.NotesBackupNote
import com.ayato.notes.data.NotesBackupAttachment
import com.ayato.notes.data.NotesBackupSnapshot
import com.ayato.notes.data.NotesBackupTag
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NoteBackupTransferTest {
    private val snapshot = NotesBackupSnapshot(
        tags = listOf(
            NotesBackupTag(id = 3, name = "工作", colorArgb = 0xFF6750A4L),
            NotesBackupTag(id = 5, name = "个人", colorArgb = 0xFF008577L)
        ),
        notes = listOf(
            NotesBackupNote(
                id = 17,
                title = "备份测试",
                body = "## 待办\n- [ ] 未完成\n- [x] 已完成\n",
                createdAt = 100,
                updatedAt = 900,
                isPinned = true,
                isDeleted = false,
                colorKey = 3,
                customColorArgb = 0xFF4F46E5L,
                tagIds = listOf(3, 5)
            ),
            NotesBackupNote(
                id = 21,
                title = "回收站笔记",
                body = "保留原始时间",
                createdAt = 200,
                updatedAt = 800,
                isPinned = false,
                isDeleted = true,
                colorKey = 4,
                customColorArgb = null,
                tagIds = listOf(5)
            )
        )
    )

    @Test
    fun exported_zip_round_trips_versioned_manifest_and_all_note_fields() {
        val zipBytes = NoteBackupTransfer.encodeArchive(snapshot)
        val restored = NoteBackupTransfer.decodeArchive(zipBytes)

        assertEquals(snapshot, restored)
        assertTrue(zipBytes.take(2).toByteArray().contentEquals(byteArrayOf(0x50, 0x4B)))
    }

    @Test
    fun manifest_declares_markdown_and_version_two_attachment_support() {
        val manifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
        val attachments = manifest.getJSONObject("attachmentCapability")

        assertEquals("noteflow-backup", manifest.getString("format"))
        assertEquals(2, manifest.getInt("version"))
        assertEquals("markdown", manifest.getString("contentFormat"))
        assertEquals("implemented", attachments.getString("status"))
        assertTrue(attachments.getBoolean("supported"))
        assertTrue(attachments.getBoolean("included"))
        assertEquals(0, manifest.getJSONArray("attachments").length())
        assertTrue(manifest.getJSONArray("notes").getJSONObject(0).getString("body").contains("- [ ]"))
    }

    @Test
    fun imports_legacy_version_one_manifest_without_attachments() {
        val manifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
            .put("version", 1)
            .put("attachmentCapability", JSONObject().put("status", "not_implemented").put("supported", false).put("included", false))
        manifest.remove("attachments")

        val restored = NoteBackupTransfer.decodeArchive(zip("manifest.json", manifest.toString().toByteArray(StandardCharsets.UTF_8)))

        assertEquals(snapshot.notes, restored.notes)
        assertEquals(snapshot.tags, restored.tags)
        assertTrue(restored.attachments.isEmpty())
    }

    @Test
    fun version_two_archive_round_trips_real_audio_bytes_and_metadata() {
        val audio = byteArrayOf(0, 1, 2, 3, 4, 5, 0x7F)
        val attachment = NotesBackupAttachment(
            id = "7a44a990-9063-4f3e-9189-9d152d61cbef",
            noteId = 17,
            fileName = "现场录音.m4a",
            mimeType = "audio/mp4",
            byteCount = audio.size.toLong(),
            durationMs = 12_345,
            createdAt = 1_700_000_000_777,
            sha256 = sha256(audio),
            bytes = audio
        )

        val restored = NoteBackupTransfer.decodeArchive(NoteBackupTransfer.encodeArchive(snapshot.copy(attachments = listOf(attachment))))

        val actual = restored.attachments.single()
        assertEquals(attachment.id, actual.id)
        assertEquals(attachment.noteId, actual.noteId)
        assertEquals(attachment.fileName, actual.fileName)
        assertEquals(attachment.mimeType, actual.mimeType)
        assertEquals(attachment.byteCount, actual.byteCount)
        assertEquals(attachment.durationMs, actual.durationMs)
        assertEquals(attachment.createdAt, actual.createdAt)
        assertEquals(attachment.sha256, actual.sha256)
        assertTrue(audio.contentEquals(actual.bytes))
    }

    @Test
    fun rejects_manifest_that_declares_missing_audio_entry() {
        val audio = byteArrayOf(1, 2, 3, 4)
        val attachment = NotesBackupAttachment(
            id = "7a44a990-9063-4f3e-9189-9d152d61cbef", noteId = 17, fileName = "录音.m4a",
            mimeType = "audio/mp4", byteCount = audio.size.toLong(), durationMs = 1000, createdAt = 5,
            sha256 = sha256(audio), bytes = audio
        )
        val manifest = NoteBackupTransfer.encodeManifest(snapshot.copy(attachments = listOf(attachment)))

        assertBackupFailure("缺少附件文件") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json", manifest.toByteArray(StandardCharsets.UTF_8)))
        }
    }

    @Test
    fun rejects_truncated_or_random_corrupt_zip() {
        assertBackupFailure("ZIP") {
            NoteBackupTransfer.decodeArchive("not a zip".toByteArray())
        }

        val complete = NoteBackupTransfer.encodeArchive(snapshot)
        assertBackupFailure("central directory") {
            NoteBackupTransfer.decodeArchive(complete.copyOf(complete.size - 10))
        }
    }

    @Test
    fun rejects_bad_manifest_crc() {
        val complete = NoteBackupTransfer.encodeArchive(snapshot)
        val manifestNameLength = u16(complete, 26)
        val localExtraLength = u16(complete, 28)
        val dataOffset = 30 + manifestNameLength + localExtraLength
        val corrupted = complete.copyOf().also { bytes ->
            bytes[dataOffset] = (bytes[dataOffset].toInt() xor 0x40).toByte()
        }

        assertBackupFailure("损坏") {
            NoteBackupTransfer.decodeArchive(corrupted)
        }
    }

    @Test
    fun rejects_unsupported_manifest_version_before_database_import() {
        val manifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
            .put("version", 99)
            .toString()

        assertBackupFailure("版本 99 不受支持") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json", manifest.toByteArray(StandardCharsets.UTF_8)))
        }
    }

    @Test
    fun rejects_path_traversal_manifest_entry() {
        val manifest = NoteBackupTransfer.encodeManifest(snapshot).toByteArray(StandardCharsets.UTF_8)

        assertBackupFailure("不安全的文件路径") {
            NoteBackupTransfer.decodeArchive(zip("../manifest.json", manifest))
        }
    }

    @Test
    fun rejects_oversized_manifest_and_extra_archive_entries() {
        val complete = NoteBackupTransfer.encodeArchive(snapshot)
        assertBackupFailure("超过") {
            NoteBackupTransfer.decodeArchive(complete, maxManifestBytes = 64)
        }

        val manifest = NoteBackupTransfer.encodeManifest(snapshot).toByteArray(StandardCharsets.UTF_8)
        assertBackupFailure("未支持的文件条目") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json" to manifest, "attachment.bin" to byteArrayOf(1, 2, 3)))
        }
    }

    @Test
    fun rejects_false_attachment_claims_and_missing_tag_relationships() {
        val attachmentManifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
        attachmentManifest.getJSONObject("attachmentCapability").put("included", false)
        assertBackupFailure("附件能力声明无效") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json", attachmentManifest.toString().toByteArray(StandardCharsets.UTF_8)))
        }

        val brokenRelation = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
        brokenRelation.getJSONArray("notes").getJSONObject(0).put("tagIds", JSONArray().put(999))
        assertBackupFailure("不存在的标签") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json", brokenRelation.toString().toByteArray(StandardCharsets.UTF_8)))
        }
    }

    private fun assertBackupFailure(message: String, block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected NoteBackupTransferException containing '$message'")
        } catch (error: NoteBackupTransferException) {
            assertTrue("Actual error: ${error.userMessage}", error.userMessage.contains(message, ignoreCase = true))
        }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { byte -> "%02x".format(byte) }

    private fun zip(name: String, manifest: ByteArray): ByteArray = zip(name to manifest)

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output, StandardCharsets.UTF_8).use { archive ->
            entries.forEach { (name, contents) ->
                archive.putNextEntry(ZipEntry(name))
                archive.write(contents)
                archive.closeEntry()
            }
        }
        output.toByteArray()
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}
