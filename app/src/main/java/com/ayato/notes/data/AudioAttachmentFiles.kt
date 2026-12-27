package com.ayato.notes.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal class AudioAttachmentFiles(private val root: File) {
    fun storeRecording(
        noteId: Long,
        source: File,
        durationMs: Long,
        fileName: String,
        createdAt: Long = System.currentTimeMillis()
    ): AudioAttachmentEntity {
        require(durationMs in 1..MAX_DURATION_MS) { "录音时长无效" }
        require(source.isFile && source.length() in 1..MAX_ATTACHMENT_BYTES) { "录音文件为空或超过 10 MB" }
        val attachmentId = UUID.randomUUID().toString()
        val safeName = normalizeFileName(fileName)
        val stored = copyToNewFile(FileInputStream(source), attachmentId)
        return AudioAttachmentEntity(
            id = attachmentId,
            noteId = noteId,
            relativePath = stored.first,
            fileName = safeName,
            mimeType = MIME_TYPE,
            byteCount = stored.second,
            durationMs = durationMs,
            createdAt = createdAt,
            sha256 = stored.third
        )
    }

    fun storeBackup(noteId: Long, attachment: NotesBackupAttachment): AudioAttachmentEntity {
        require(attachment.mimeType == MIME_TYPE) { "备份中的音频 MIME 类型不受支持" }
        require(attachment.durationMs in 1..MAX_DURATION_MS) { "备份中的录音时长无效" }
        require(attachment.bytes.size.toLong() == attachment.byteCount) { "备份中的录音大小不匹配" }
        require(attachment.bytes.size in 1..MAX_ATTACHMENT_BYTES) { "备份中的录音文件大小无效" }
        val expectedHash = sha256(attachment.bytes)
        require(expectedHash.equals(attachment.sha256, ignoreCase = true)) { "备份中的录音 SHA-256 校验失败" }
        val attachmentId = UUID.randomUUID().toString()
        val stored = copyToNewFile(ByteArrayInputStream(attachment.bytes), attachmentId)
        return AudioAttachmentEntity(
            id = attachmentId,
            noteId = noteId,
            relativePath = stored.first,
            fileName = normalizeFileName(attachment.fileName),
            mimeType = MIME_TYPE,
            byteCount = stored.second,
            durationMs = attachment.durationMs,
            createdAt = attachment.createdAt,
            sha256 = stored.third
        )
    }

    fun read(entity: AudioAttachmentEntity): ByteArray {
        val file = resolve(entity.relativePath)
        if (!file.isFile || file.length() != entity.byteCount || file.length() > MAX_ATTACHMENT_BYTES) {
            throw IOException("录音附件文件缺失或大小不匹配：${entity.fileName}")
        }
        val bytes = FileInputStream(file).use { input ->
            val output = ByteArrayOutputStream(entity.byteCount.toInt())
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_ATTACHMENT_BYTES) throw IOException("录音附件超过 10 MB")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        if (!sha256(bytes).equals(entity.sha256, ignoreCase = true)) {
            throw IOException("录音附件 SHA-256 校验失败：${entity.fileName}")
        }
        return bytes
    }

    fun resolve(relativePath: String): File {
        if (!relativePath.matches(Regex("[0-9a-fA-F-]{36}\\.m4a(?:\\.tmp)?"))) {
            throw IOException("录音附件引用了不安全的本地路径")
        }
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, relativePath).canonicalFile
        if (target.parentFile != canonicalRoot) throw IOException("录音附件路径越界")
        return target
    }

    fun delete(entity: AudioAttachmentEntity): Boolean {
        val file = resolve(entity.relativePath)
        return !file.exists() || file.delete()
    }

    fun deleteUnreferenced(referencedPaths: Set<String>) {
        if (!root.exists()) return
        root.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) {
                file.delete()
            } else if (file.isFile && file.name.endsWith(".m4a") && file.name !in referencedPaths) {
                file.delete()
            }
        }
    }

    private fun copyToNewFile(input: java.io.InputStream, attachmentId: String): Triple<String, Long, String> {
        if (!root.exists() && !root.mkdirs()) throw IOException("无法创建应用内部录音目录")
        if (!root.isDirectory) throw IOException("应用内部录音路径不可用")
        val relativePath = "$attachmentId.m4a"
        val destination = resolve(relativePath)
        val temporary = resolve("$attachmentId.m4a.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        try {
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val size = source.read(buffer)
                        if (size < 0) break
                        count += size
                        if (count > MAX_ATTACHMENT_BYTES) throw IOException("录音附件超过 10 MB")
                        digest.update(buffer, 0, size)
                        output.write(buffer, 0, size)
                    }
                    output.fd.sync()
                }
            }
            if (count == 0L) throw IOException("录音附件为空")
            if (!temporary.renameTo(destination)) throw IOException("无法完成录音文件保存")
            return Triple(relativePath, count, digest.digest().joinToString("") { byte -> "%02x".format(byte) })
        } catch (error: Exception) {
            temporary.delete()
            destination.delete()
            throw error
        }
    }

    private fun normalizeFileName(value: String): String {
        val normalized = value.substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it == '\u0000' || it.isISOControl() }
            .trim()
        require(normalized.isNotEmpty() && normalized.length <= 120 && normalized.endsWith(".m4a", true)) {
            "录音文件名无效"
        }
        return normalized
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { byte -> "%02x".format(byte) }

    companion object {
        const val MIME_TYPE = "audio/mp4"
        const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
        const val MAX_DURATION_MS = 60 * 60 * 1000L
        const val MAX_BACKUP_ATTACHMENTS = 200
        const val MAX_TOTAL_BACKUP_BYTES = 24 * 1024 * 1024
    }
}
