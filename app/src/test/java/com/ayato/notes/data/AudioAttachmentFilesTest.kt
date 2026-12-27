package com.ayato.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest

class AudioAttachmentFilesTest {
    @Test
    fun stores_and_reads_audio_using_private_relative_path_and_sha256() {
        val root = Files.createTempDirectory("noteflow-audio-store-").toFile()
        val source = File.createTempFile("noteflow-audio-source-", ".m4a")
        val bytes = byteArrayOf(0, 1, 2, 3, 0x7F)
        source.writeBytes(bytes)
        try {
            val store = AudioAttachmentFiles(root)
            val attachment = store.storeRecording(41, source, 9_876, "会议录音.m4a", createdAt = 123)

            assertEquals(41L, attachment.noteId)
            assertEquals("会议录音.m4a", attachment.fileName)
            assertEquals("audio/mp4", attachment.mimeType)
            assertEquals(bytes.size.toLong(), attachment.byteCount)
            assertEquals(9_876L, attachment.durationMs)
            assertEquals(123L, attachment.createdAt)
            assertEquals(sha256(bytes), attachment.sha256)
            assertTrue(attachment.relativePath.matches(Regex("[0-9a-f-]{36}\\.m4a")))
            assertTrue(store.read(attachment).contentEquals(bytes))
            assertEquals(root.canonicalFile, store.resolve(attachment.relativePath).parentFile)
        } finally {
            root.deleteRecursively()
            source.delete()
        }
    }

    @Test
    fun rejects_unsafe_paths_oversized_recordings_and_bad_import_hashes() {
        val root = Files.createTempDirectory("noteflow-audio-boundaries-").toFile()
        val source = File.createTempFile("noteflow-audio-large-", ".m4a")
        try {
            val store = AudioAttachmentFiles(root)
            assertIOException { store.resolve("../outside.m4a") }
            assertIOException { store.resolve("/absolute.m4a") }
            RandomAccessFile(source, "rw").use { it.setLength(AudioAttachmentFiles.MAX_ATTACHMENT_BYTES + 1L) }
            try {
                store.storeRecording(1, source, 1_000, "too-large.m4a")
                throw AssertionError("Expected size limit failure")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("超过 10 MB"))
            }

            val bytes = byteArrayOf(2, 4, 6)
            val broken = NotesBackupAttachment(
                id = "7a44a990-9063-4f3e-9189-9d152d61cbef",
                noteId = 1,
                fileName = "broken.m4a",
                mimeType = AudioAttachmentFiles.MIME_TYPE,
                byteCount = bytes.size.toLong(),
                durationMs = 1_000,
                createdAt = 1,
                sha256 = "0".repeat(64),
                bytes = bytes
            )
            try {
                store.storeBackup(1, broken)
                throw AssertionError("Expected checksum validation failure")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("SHA-256"))
            }
            assertTrue(root.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
            source.delete()
        }
    }

    private fun assertIOException(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IOException")
        } catch (_: IOException) {
            // Expected validation failure.
        }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { byte -> "%02x".format(byte) }
}
