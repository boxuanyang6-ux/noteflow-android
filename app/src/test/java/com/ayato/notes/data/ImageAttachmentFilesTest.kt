package com.ayato.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

class ImageAttachmentFilesTest {
    @Test
    fun stores_private_image_with_normalized_mime_and_verified_sha256() {
        val root = Files.createTempDirectory("noteflow-image-store-").toFile()
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
        try {
            val store = ImageAttachmentFiles(root)
            val attachment = store.store(
                noteId = 41,
                source = ByteArrayInputStream(bytes),
                fileName = "../../展板照片.jpeg",
                mimeType = " IMAGE/JPEG; charset=binary ",
                createdAt = 123
            )

            assertEquals(41L, attachment.noteId)
            assertEquals("展板照片.jpg", attachment.fileName)
            assertEquals(ImageAttachmentFiles.MIME_JPEG, attachment.mimeType)
            assertEquals(bytes.size.toLong(), attachment.byteCount)
            assertEquals(123L, attachment.createdAt)
            assertEquals(sha256(bytes), attachment.sha256)
            assertTrue(attachment.relativePath.matches(Regex("[0-9a-f-]{36}\\.jpg")))
            assertEquals(root.canonicalFile, store.resolve(attachment.relativePath).parentFile)
            assertTrue(store.read(attachment).contentEquals(bytes))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejects_unsafe_paths_unsupported_signatures_and_invalid_backup_hashes() {
        val root = Files.createTempDirectory("noteflow-image-boundaries-").toFile()
        try {
            val store = ImageAttachmentFiles(root)
            assertIOException { store.resolve("../outside.jpg") }
            assertIOException { store.resolve("/absolute.jpg") }
            try {
                store.store(1, ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), "wrong.jpg", "image/jpeg")
                throw AssertionError("Expected image signature validation failure")
            } catch (expected: IOException) {
                assertTrue(expected.message.orEmpty().contains("MIME"))
            }

            val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 9)
            val badBackup = NotesBackupImageAttachment(
                id = "a942b10c-3ca8-4fd3-8ca8-4232d3db458e",
                noteId = 1,
                fileName = "invalid.jpg",
                mimeType = ImageAttachmentFiles.MIME_JPEG,
                byteCount = bytes.size.toLong(),
                createdAt = 1,
                sha256 = "0".repeat(64),
                bytes = bytes
            )
            try {
                store.storeBackup(1, badBackup)
                throw AssertionError("Expected checksum validation failure")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("SHA-256"))
            }
            assertTrue(root.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejects_image_larger_than_ten_megabytes() {
        val root = Files.createTempDirectory("noteflow-image-size-").toFile()
        try {
            val bytes = ByteArray(ImageAttachmentFiles.MAX_ATTACHMENT_BYTES + 1).also {
                it[0] = 0xFF.toByte()
                it[1] = 0xD8.toByte()
                it[2] = 0xFF.toByte()
            }
            try {
                ImageAttachmentFiles(root).store(1, ByteArrayInputStream(bytes), "large.jpg", "image/jpeg")
                throw AssertionError("Expected image size limit failure")
            } catch (expected: IOException) {
                assertTrue(expected.message.orEmpty().contains("10 MB"))
            }
            assertTrue(root.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun assertIOException(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IOException")
        } catch (_: IOException) {
            // Expected path validation failure.
        }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { byte -> "%02x".format(byte) }
}
