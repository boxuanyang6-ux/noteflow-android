package com.ayato.notes.transfer

import com.ayato.notes.data.NotesBackupNote
import com.ayato.notes.data.NotesBackupAttachment
import com.ayato.notes.data.NotesBackupImageAttachment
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
import java.util.UUID
import java.util.zip.CRC32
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
                tagIds = listOf(3, 5),
                isArchived = true,
                contentFormat = "markdown"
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
                tagIds = listOf(5),
                contentFormat = "plain-text"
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
    fun manifest_declares_markdown_and_version_three_note_metadata() {
        val manifest = JSONObject(NoteBackupTransfer.encodeManifest(snapshot))
        val attachments = manifest.getJSONObject("attachmentCapability")

        assertEquals("noteflow-backup", manifest.getString("format"))
        assertEquals(3, manifest.getInt("version"))
        assertEquals("markdown", manifest.getString("contentFormat"))
        assertEquals("implemented", attachments.getString("status"))
        assertTrue(attachments.getBoolean("supported"))
        assertTrue(attachments.getBoolean("included"))
        assertEquals(0, manifest.getJSONArray("attachments").length())
        assertEquals(0, manifest.getJSONArray("imageAttachments").length())
        assertTrue(manifest.getJSONArray("notes").getJSONObject(0).getString("body").contains("- [ ]"))
        assertTrue(manifest.getJSONArray("notes").getJSONObject(0).getBoolean("isArchived"))
        assertEquals("plain-text", manifest.getJSONArray("notes").getJSONObject(1).getString("contentFormat"))
    }

    @Test
    fun imports_legacy_version_one_manifest_without_attachments() {
        val manifest = legacyManifest(1, snapshot)

        val restored = NoteBackupTransfer.decodeArchive(zip("manifest.json", manifest.toString().toByteArray(StandardCharsets.UTF_8)))

        assertEquals(snapshot.notes.map { it.copy(isArchived = false, contentFormat = "markdown") }, restored.notes)
        assertEquals(snapshot.tags, restored.tags)
        assertTrue(restored.attachments.isEmpty())
        assertTrue(restored.imageAttachments.isEmpty())
    }

    @Test
    fun old_version_two_manifest_without_image_array_remains_compatible() {
        val manifest = legacyManifest(2, snapshot)

        val restored = NoteBackupTransfer.decodeArchive(zip("manifest.json", manifest.toString().toByteArray(StandardCharsets.UTF_8)))

        assertEquals(snapshot.notes.map { it.copy(isArchived = false, contentFormat = "markdown") }, restored.notes)
        assertTrue(restored.imageAttachments.isEmpty())
    }

    @Test
    fun version_three_archive_round_trips_real_audio_bytes_and_metadata() {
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
    fun version_three_archive_round_trips_image_bytes_and_metadata() {
        val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x11, 0x22)
        val attachment = NotesBackupImageAttachment(
            id = "a942b10c-3ca8-4fd3-8ca8-4232d3db458e",
            noteId = 17,
            fileName = "白板照片.jpg",
            mimeType = "image/jpeg",
            byteCount = imageBytes.size.toLong(),
            createdAt = 1_700_000_000_777,
            sha256 = sha256(imageBytes),
            bytes = imageBytes
        )

        val restored = NoteBackupTransfer.decodeArchive(
            NoteBackupTransfer.encodeArchive(snapshot.copy(imageAttachments = listOf(attachment)))
        ).imageAttachments.single()

        assertEquals(attachment.id, restored.id)
        assertEquals(attachment.noteId, restored.noteId)
        assertEquals(attachment.fileName, restored.fileName)
        assertEquals(attachment.mimeType, restored.mimeType)
        assertEquals(attachment.byteCount, restored.byteCount)
        assertEquals(attachment.createdAt, restored.createdAt)
        assertEquals(attachment.sha256, restored.sha256)
        assertTrue(imageBytes.contentEquals(restored.bytes))
    }

    @Test
    fun old_version_two_archive_restores_audio_and_defaults_new_note_fields() {
        val audio = byteArrayOf(0, 1, 2, 3, 4, 5)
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
        val manifest = legacyManifest(2, snapshot.copy(attachments = listOf(attachment)))
        val restored = NoteBackupTransfer.decodeArchive(
            zip(
                "manifest.json" to manifest.toString().toByteArray(StandardCharsets.UTF_8),
                "attachments/${attachment.id}.m4a" to audio
            )
        )

        assertEquals(snapshot.notes.map { it.copy(isArchived = false, contentFormat = "markdown") }, restored.notes)
        assertTrue(audio.contentEquals(restored.attachments.single().bytes))
        assertTrue(restored.imageAttachments.isEmpty())
    }

    @Test
    fun rejects_image_hash_signature_mismatch_and_missing_entry() {
        val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
        val attachment = NotesBackupImageAttachment(
            id = "a942b10c-3ca8-4fd3-8ca8-4232d3db458e", noteId = 17, fileName = "photo.jpg",
            mimeType = "image/jpeg", byteCount = imageBytes.size.toLong(), createdAt = 12,
            sha256 = sha256(imageBytes), bytes = imageBytes
        )
        assertBackupFailure("SHA-256") {
            NoteBackupTransfer.encodeArchive(snapshot.copy(imageAttachments = listOf(attachment.copy(sha256 = "0".repeat(64)))))
        }
        val wrongHeader = byteArrayOf(1, 2, 3, 4)
        assertBackupFailure("MIME") {
            NoteBackupTransfer.encodeArchive(
                snapshot.copy(imageAttachments = listOf(attachment.copy(bytes = wrongHeader, byteCount = wrongHeader.size.toLong(), sha256 = sha256(wrongHeader))))
            )
        }
        val manifest = NoteBackupTransfer.encodeManifest(snapshot.copy(imageAttachments = listOf(attachment)))
        assertBackupFailure("缺少图片文件") {
            NoteBackupTransfer.decodeArchive(zip("manifest.json", manifest.toByteArray(StandardCharsets.UTF_8)))
        }
    }

    @Test
    fun rejects_image_crc_corruption_duplicate_entries_unsafe_paths_and_oversized_images() {
        val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x41, 0x42, 0x43)
        val attachment = NotesBackupImageAttachment(
            id = "a942b10c-3ca8-4fd3-8ca8-4232d3db458e", noteId = 17, fileName = "photo.jpg",
            mimeType = "image/jpeg", byteCount = imageBytes.size.toLong(), createdAt = 12,
            sha256 = sha256(imageBytes), bytes = imageBytes
        )
        val manifest = NoteBackupTransfer.encodeManifest(snapshot.copy(imageAttachments = listOf(attachment)))
            .toByteArray(StandardCharsets.UTF_8)
        val entryName = "image_attachments/${attachment.id}.jpg"
        val complete = zipStored("manifest.json" to manifest, entryName to imageBytes)
        val imageOffset = indexOfSubsequence(complete, imageBytes)
        assertTrue(imageOffset >= 0)
        val corrupted = complete.copyOf().also { it[imageOffset + 3] = (it[imageOffset + 3].toInt() xor 0x01).toByte() }
        assertBackupFailure("CRC") { NoteBackupTransfer.decodeArchive(corrupted) }
        val secondEntryName = "image_attachments/b84224fb-990f-4d17-b4a1-10e061f46d52.jpg"
        val duplicateEntryZip = zipStored(
            "manifest.json" to manifest,
            entryName to imageBytes,
            secondEntryName to imageBytes
        )
        assertBackupFailure("重复") {
            NoteBackupTransfer.decodeArchive(
                replaceAll(duplicateEntryZip, secondEntryName.toByteArray(StandardCharsets.UTF_8), entryName.toByteArray(StandardCharsets.UTF_8))
            )
        }
        assertBackupFailure("不安全的文件路径") {
            NoteBackupTransfer.decodeArchive(zipStored("manifest.json" to manifest, "../$entryName" to imageBytes))
        }

        val oversized = ByteArray(com.ayato.notes.data.ImageAttachmentFiles.MAX_ATTACHMENT_BYTES + 1).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xD8.toByte()
            it[2] = 0xFF.toByte()
        }
        assertBackupFailure("图片文件大小") {
            NoteBackupTransfer.encodeArchive(
                snapshot.copy(imageAttachments = listOf(attachment.copy(bytes = oversized, byteCount = oversized.size.toLong(), sha256 = sha256(oversized))))
            )
        }
    }

    @Test
    fun rejects_duplicate_image_ids_even_when_entries_use_different_extensions() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
        val id = "a942b10c-3ca8-4fd3-8ca8-4232d3db458e"
        val jpgAttachment = NotesBackupImageAttachment(id, 17, "photo.jpg", "image/jpeg", jpg.size.toLong(), 12, sha256(jpg), jpg)
        val pngAttachment = NotesBackupImageAttachment(id, 17, "scan.png", "image/png", png.size.toLong(), 13, sha256(png), png)

        assertBackupFailure("重复的图片附件 ID") {
            NoteBackupTransfer.encodeArchive(snapshot.copy(imageAttachments = listOf(jpgAttachment, pngAttachment)))
        }
    }

    @Test
    fun enforces_shared_audio_and_image_attachment_count_limit() {
        val audioBytes = byteArrayOf(1, 2, 3)
        val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
        val audio = (0 until 101).map { index ->
            val id = UUID.nameUUIDFromBytes("audio-$index".toByteArray()).toString()
            NotesBackupAttachment(id, 17, "clip-$index.m4a", "audio/mp4", audioBytes.size.toLong(), 1000, 12, sha256(audioBytes), audioBytes)
        }
        val images = (0 until 100).map { index ->
            val id = UUID.nameUUIDFromBytes("image-$index".toByteArray()).toString()
            NotesBackupImageAttachment(id, 17, "photo-$index.jpg", "image/jpeg", imageBytes.size.toLong(), 13, sha256(imageBytes), imageBytes)
        }

        assertBackupFailure("合计超过") {
            NoteBackupTransfer.encodeArchive(snapshot.copy(attachments = audio, imageAttachments = images))
        }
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

    private fun legacyManifest(version: Int, source: NotesBackupSnapshot): JSONObject {
        val manifest = JSONObject(NoteBackupTransfer.encodeManifest(source)).put("version", version)
        manifest.getJSONArray("notes").let { notes ->
            repeat(notes.length()) { index ->
                notes.getJSONObject(index).apply {
                    remove("isArchived")
                    remove("contentFormat")
                }
            }
        }
        if (version == 1) {
            manifest.put(
                "attachmentCapability",
                JSONObject().put("status", "not_implemented").put("supported", false).put("included", false)
            )
            manifest.remove("attachments")
            manifest.remove("imageAttachments")
        } else {
            manifest.remove("imageAttachments")
        }
        return manifest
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

    private fun zipStored(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output, StandardCharsets.UTF_8).use { archive ->
            entries.forEach { (name, contents) ->
                val crc = CRC32().apply { update(contents) }.value
                val entry = ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = contents.size.toLong()
                    compressedSize = contents.size.toLong()
                    this.crc = crc
                }
                archive.putNextEntry(entry)
                archive.write(contents)
                archive.closeEntry()
            }
        }
        output.toByteArray()
    }

    private fun replaceAll(source: ByteArray, target: ByteArray, replacement: ByteArray): ByteArray {
        require(target.size == replacement.size)
        val result = source.copyOf()
        var cursor = 0
        while (true) {
            val index = indexOfSubsequence(result, target, cursor)
            if (index < 0) return result
            replacement.copyInto(result, index)
            cursor = index + replacement.size
        }
    }

    private fun indexOfSubsequence(haystack: ByteArray, needle: ByteArray, fromIndex: Int = 0): Int =
        (fromIndex..haystack.size - needle.size).firstOrNull { start ->
            haystack.copyOfRange(start, start + needle.size).contentEquals(needle)
        } ?: -1

    private fun u16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}
