package com.ayato.notes.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

internal class ImageAttachmentFiles(private val root: File) {
    fun store(
        noteId: Long,
        source: InputStream,
        fileName: String,
        mimeType: String,
        createdAt: Long = System.currentTimeMillis()
    ): ImageAttachmentEntity {
        require(noteId > 0L) { "图片附件所属笔记 ID 无效" }
        val normalizedMime = normalizeMimeType(mimeType)
        val extension = extensionForMime(normalizedMime)
        val id = UUID.randomUUID().toString()
        val safeName = normalizeFileName(fileName, extension)
        val stored = copyToNewFile(source, id, extension, normalizedMime)
        return ImageAttachmentEntity(
            id = id,
            noteId = noteId,
            relativePath = stored.first,
            fileName = safeName,
            mimeType = normalizedMime,
            byteCount = stored.second,
            createdAt = createdAt,
            sha256 = stored.third
        )
    }

    fun storeBackup(noteId: Long, attachment: NotesBackupImageAttachment): ImageAttachmentEntity {
        require(attachment.bytes.size.toLong() == attachment.byteCount) { "备份中的图片大小不匹配" }
        require(attachment.bytes.size in 1..MAX_ATTACHMENT_BYTES) { "备份中的图片文件大小无效" }
        val expectedHash = sha256(attachment.bytes)
        require(expectedHash.equals(attachment.sha256, ignoreCase = true)) { "备份中的图片 SHA-256 校验失败" }
        return store(
            noteId = noteId,
            source = ByteArrayInputStream(attachment.bytes),
            fileName = attachment.fileName,
            mimeType = attachment.mimeType,
            createdAt = attachment.createdAt
        )
    }

    fun read(entity: ImageAttachmentEntity): ByteArray {
        val file = resolve(entity.relativePath)
        if (!file.isFile || file.length() != entity.byteCount || file.length() !in 1..MAX_ATTACHMENT_BYTES.toLong()) {
            throw IOException("图片附件文件缺失或大小不匹配：${entity.fileName}")
        }
        val bytes = FileInputStream(file).use { input ->
            val output = ByteArrayOutputStream(entity.byteCount.toInt())
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_ATTACHMENT_BYTES) throw IOException("图片附件超过 10 MB")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        if (!sha256(bytes).equals(entity.sha256, ignoreCase = true)) {
            throw IOException("图片附件 SHA-256 校验失败：${entity.fileName}")
        }
        return bytes
    }

    fun resolve(relativePath: String): File {
        if (!relativePath.matches(Regex("[0-9a-fA-F-]{36}\\.(?:jpg|png|webp)(?:\\.tmp)?"))) {
            throw IOException("图片附件引用了不安全的本地路径")
        }
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, relativePath).canonicalFile
        if (target.parentFile != canonicalRoot) throw IOException("图片附件路径越界")
        return target
    }

    fun delete(entity: ImageAttachmentEntity): Boolean {
        val file = resolve(entity.relativePath)
        return !file.exists() || file.delete()
    }

    fun deleteUnreferenced(referencedPaths: Set<String>) {
        if (!root.exists()) return
        root.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.name.endsWith(".tmp") ||
                (file.extension.lowercase() in setOf("jpg", "png", "webp") && file.name !in referencedPaths)
            ) file.delete()
        }
    }

    private fun copyToNewFile(
        source: InputStream,
        id: String,
        extension: String,
        mimeType: String
    ): Triple<String, Long, String> {
        if (!root.exists() && !root.mkdirs()) throw IOException("无法创建应用内部图片目录")
        if (!root.isDirectory) throw IOException("应用内部图片路径不可用")
        val relativePath = "$id.$extension"
        val destination = resolve(relativePath)
        val temporary = resolve("$id.$extension.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        try {
            source.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) break
                        count += size
                        if (count > MAX_ATTACHMENT_BYTES) throw IOException("图片附件超过 10 MB")
                        digest.update(buffer, 0, size)
                        output.write(buffer, 0, size)
                    }
                    output.fd.sync()
                }
            }
            if (count == 0L) throw IOException("图片附件为空")
            if (!matchesImageHeader(temporary, mimeType)) throw IOException("图片内容与 MIME 类型不匹配或格式不受支持")
            if (!temporary.renameTo(destination)) throw IOException("无法完成图片文件保存")
            return Triple(relativePath, count, digest.digest().joinToString("") { byte -> "%02x".format(byte) })
        } catch (error: Exception) {
            temporary.delete()
            destination.delete()
            throw error
        }
    }

    private fun normalizeFileName(value: String, extension: String): String {
        val leaf = value.substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it == '\u0000' || it.isISOControl() }
            .trim()
        val withoutExtension = leaf.substringBeforeLast('.', leaf).ifBlank { "图片" }
        val safeBase = withoutExtension.take((120 - extension.length - 1).coerceAtLeast(1)).trim().ifBlank { "图片" }
        return "$safeBase.$extension"
    }

    private fun matchesImageHeader(file: File, mimeType: String): Boolean {
        val header = ByteArray(12)
        val count = FileInputStream(file).use { it.read(header) }
        return when (mimeType) {
            MIME_JPEG -> count >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
            MIME_PNG -> count >= 8 && header.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)
            MIME_WEBP -> count >= 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"
            else -> false
        }
    }

    private fun extensionForMime(mimeType: String): String = when (mimeType) {
        MIME_JPEG -> "jpg"
        MIME_PNG -> "png"
        MIME_WEBP -> "webp"
        else -> throw IllegalArgumentException("图片格式不受支持：$mimeType")
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { byte -> "%02x".format(byte) }

    companion object {
        const val MIME_JPEG = "image/jpeg"
        const val MIME_PNG = "image/png"
        const val MIME_WEBP = "image/webp"
        const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
        const val MAX_BACKUP_ATTACHMENTS = 200
        const val MAX_TOTAL_BACKUP_BYTES = 24 * 1024 * 1024
        private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        fun normalizeMimeType(mimeType: String): String = mimeType.substringBefore(';').trim().lowercase(java.util.Locale.ROOT)

        fun hasValidImageHeader(bytes: ByteArray, mimeType: String): Boolean = when (normalizeMimeType(mimeType)) {
            MIME_JPEG -> bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
            MIME_PNG -> bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)
            MIME_WEBP -> bytes.size >= 12 && bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"
            else -> false
        }

        fun archiveExtension(mimeType: String): String = when (normalizeMimeType(mimeType)) {
            MIME_JPEG -> "jpg"
            MIME_PNG -> "png"
            MIME_WEBP -> "webp"
            else -> throw IllegalArgumentException("图片格式不受支持：$mimeType")
        }

        fun mimeForExtension(extension: String): String = when (extension.lowercase(java.util.Locale.ROOT)) {
            "jpg", "jpeg" -> MIME_JPEG
            "png" -> MIME_PNG
            "webp" -> MIME_WEBP
            else -> throw IllegalArgumentException("图片扩展名不受支持：$extension")
        }
    }
}
