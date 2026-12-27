package com.ayato.notes.transfer

import com.ayato.notes.data.NotesBackupNote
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
    fun manifest_declares_markdown_and_explicitly_marks_attachments_unimplemented() {
        val manifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
        val attachments = manifest.getJSONObject("attachmentCapability")

        assertEquals("noteflow-backup", manifest.getString("format"))
        assertEquals(1, manifest.getInt("version"))
        assertEquals("markdown", manifest.getString("contentFormat"))
        assertEquals("not_implemented", attachments.getString("status"))
        assertFalse(attachments.getBoolean("supported"))
        assertFalse(attachments.getBoolean("included"))
        assertTrue(manifest.getJSONArray("notes").getJSONObject(0).getString("body").contains("- [ ]"))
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
            .put("version", 2)
            .toString()

        assertBackupFailure("版本 2 不受支持") {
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
        assertBackupFailure("只包含一个 manifest") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json" to manifest, "attachment.bin" to byteArrayOf(1, 2, 3)))
        }
    }

    @Test
    fun rejects_false_attachment_claims_and_missing_tag_relationships() {
        val attachmentManifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
        attachmentManifest.getJSONObject("attachmentCapability").put("supported", true)
        assertBackupFailure("附件数据") {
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
