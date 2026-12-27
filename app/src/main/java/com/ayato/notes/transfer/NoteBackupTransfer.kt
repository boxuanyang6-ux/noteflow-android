package com.ayato.notes.transfer

import android.content.Context
import android.net.Uri
import com.ayato.notes.data.AudioAttachmentFiles
import com.ayato.notes.data.ImageAttachmentFiles
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.NotesBackupAttachment
import com.ayato.notes.data.NotesBackupImageAttachment
import com.ayato.notes.data.NotesBackupImportSummary
import com.ayato.notes.data.NotesBackupNote
import com.ayato.notes.data.NotesBackupSnapshot
import com.ayato.notes.data.NotesBackupTag
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal class NoteBackupTransferException(
    val userMessage: String,
    cause: Throwable? = null
) : Exception(userMessage, cause)

internal object NoteBackupTransfer {
    const val MIME_TYPE = "application/zip"
    const val MAX_ARCHIVE_BYTES = 25 * 1024 * 1024
    const val MAX_MANIFEST_BYTES = 20 * 1024 * 1024
    private const val FORMAT_NAME = "noteflow-backup"
    private const val FORMAT_VERSION = 3
    private const val ATTACHMENT_FORMAT_VERSION = 2
    private const val LEGACY_FORMAT_VERSION = 1
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val MAX_NOTES = 20_000
    private const val MAX_TAGS = 5_000
    private const val MAX_TAGS_PER_NOTE = 5_000
    private const val MAX_TAG_NAME_LENGTH = 40
    private const val MAX_ATTACHMENTS = 200
    private const val MAX_IMAGE_ATTACHMENTS = 200
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 24 * 1024 * 1024
    private const val UUID_PATTERN = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"

    suspend fun exportBackup(context: Context, uri: Uri, repository: NotesRepository) =
        withContext(Dispatchers.IO) {
            try {
                val output = context.contentResolver.openOutputStream(uri, "w")
                    ?: throw NoteBackupTransferException("无法打开所选保存位置进行写入。")
                output.use { writeArchive(it, repository.createBackupSnapshot()) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: NoteBackupTransferException) {
                throw error
            } catch (error: SecurityException) {
                throw NoteBackupTransferException("无法写入所选位置：文件访问权限已失效。", error)
            } catch (error: IOException) {
                throw NoteBackupTransferException(
                    "写入 ZIP 备份失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查存储空间和所选位置后重试。"}",
                    error
                )
            } catch (error: Exception) {
                throw NoteBackupTransferException(
                    "生成 ZIP 备份失败：${error.message?.takeIf(String::isNotBlank) ?: "请重试。"}",
                    error
                )
            }
        }

    suspend fun importBackup(
        context: Context,
        uri: Uri,
        repository: NotesRepository
    ): NotesBackupImportSummary = withContext(Dispatchers.IO) {
        val bytes = try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw NoteBackupTransferException("无法打开所选 ZIP 文件进行读取。")
            input.use { readArchiveBytes(it, MAX_ARCHIVE_BYTES) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: NoteBackupTransferException) {
            throw error
        } catch (error: SecurityException) {
            throw NoteBackupTransferException("无法读取所选 ZIP：文件访问权限已失效。", error)
        } catch (error: IOException) {
            throw NoteBackupTransferException(
                "读取 ZIP 备份失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查文件后重试。"}",
                error
            )
        }
        restoreArchive(bytes, repository)
    }

    internal suspend fun writeArchive(output: OutputStream, repository: NotesRepository) =
        withContext(Dispatchers.IO) {
            writeArchive(output, repository.createBackupSnapshot())
        }

    internal fun writeArchive(output: OutputStream, snapshot: NotesBackupSnapshot) {
        validateSnapshot(snapshot)
        val manifest = encodeManifest(snapshot).toByteArray(StandardCharsets.UTF_8)
        if (manifest.size > MAX_MANIFEST_BYTES) {
            throw NoteBackupTransferException("备份 manifest 超过 20 MB，暂不支持导出。")
        }
        val totalBytes = manifest.size.toLong() + snapshot.attachments.sumOf { it.bytes.size.toLong() } +
            snapshot.imageAttachments.sumOf { it.bytes.size.toLong() }
        if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
            throw NoteBackupTransferException("备份解压后内容超过 24 MB，暂不支持导出。")
        }
        try {
            ZipOutputStream(output.buffered(), StandardCharsets.UTF_8).use { zip ->
                putEntry(zip, MANIFEST_ENTRY, manifest)
                snapshot.attachments.sortedBy(NotesBackupAttachment::id).forEach { attachment ->
                    putEntry(zip, attachmentEntryName(attachment.id), attachment.bytes)
                }
                snapshot.imageAttachments.sortedBy(NotesBackupImageAttachment::id).forEach { attachment ->
                    putEntry(zip, imageEntryName(attachment), attachment.bytes)
                }
            }
        } catch (error: IOException) {
            throw NoteBackupTransferException(
                "写入 ZIP 备份失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查存储空间后重试。"}",
                error
            )
        }
    }

    private fun putEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    internal suspend fun restoreArchive(
        input: InputStream,
        repository: NotesRepository
    ): NotesBackupImportSummary = withContext(Dispatchers.IO) {
        val bytes = input.use { readArchiveBytes(it, MAX_ARCHIVE_BYTES) }
        restoreArchive(bytes, repository)
    }

    internal suspend fun restoreArchive(
        bytes: ByteArray,
        repository: NotesRepository
    ): NotesBackupImportSummary = withContext(Dispatchers.IO) {
        val snapshot = decodeArchive(bytes)
        try {
            repository.importBackup(snapshot)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw NoteBackupTransferException(
                "ZIP 已通过格式校验，但写入本地数据库或附件文件失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查本地存储后重试。"}",
                error
            )
        }
    }

    internal fun encodeArchive(snapshot: NotesBackupSnapshot): ByteArray =
        ByteArrayOutputStream().use { output ->
            writeArchive(output, snapshot)
            output.toByteArray()
        }

    internal fun decodeArchive(
        bytes: ByteArray,
        maxArchiveBytes: Int = MAX_ARCHIVE_BYTES,
        maxManifestBytes: Int = MAX_MANIFEST_BYTES
    ): NotesBackupSnapshot {
        if (bytes.size > maxArchiveBytes) {
            throw NoteBackupTransferException("ZIP 备份超过 ${maxArchiveBytes / (1024 * 1024)} MB，暂不支持导入。")
        }
        try {
            val entries = readValidatedEntries(bytes, maxManifestBytes)
            val manifest = entries[MANIFEST_ENTRY]
                ?: throw NoteBackupTransferException("ZIP 备份包没有 manifest 条目。")
            return decodeManifest(decodeUtf8(manifest), entries - MANIFEST_ENTRY)
        } catch (error: NoteBackupTransferException) {
            throw error
        } catch (error: ZipException) {
            throw NoteBackupTransferException("ZIP 备份包损坏或校验失败。", error)
        } catch (error: IOException) {
            throw NoteBackupTransferException("ZIP 备份包损坏或无法读取。", error)
        } catch (error: Exception) {
            throw NoteBackupTransferException(
                "ZIP 备份解析失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查文件后重试。"}",
                error
            )
        }
    }

    internal fun encodeManifest(snapshot: NotesBackupSnapshot): String {
        validateSnapshot(snapshot)
        val tags = JSONArray().apply {
            snapshot.tags.sortedBy(NotesBackupTag::id).forEach { tag ->
                put(JSONObject().put("id", tag.id).put("name", tag.name).put("colorArgb", tag.colorArgb))
            }
        }
        val notes = JSONArray().apply {
            snapshot.notes.sortedBy(NotesBackupNote::id).forEach { note ->
                val tagIds = JSONArray().apply { note.tagIds.sorted().forEach(::put) }
                put(
                    JSONObject()
                        .put("id", note.id)
                        .put("title", note.title)
                        .put("body", note.body)
                        .put("createdAt", note.createdAt)
                        .put("updatedAt", note.updatedAt)
                        .put("isPinned", note.isPinned)
                        .put("isDeleted", note.isDeleted)
                        .put("colorKey", note.colorKey)
                        .put("customColorArgb", note.customColorArgb ?: JSONObject.NULL)
                        .put("isArchived", note.isArchived)
                        .put("contentFormat", note.contentFormat)
                        .put("tagIds", tagIds)
                )
            }
        }
        val attachments = JSONArray().apply {
            snapshot.attachments.sortedBy(NotesBackupAttachment::id).forEach { attachment ->
                put(
                    JSONObject()
                        .put("id", attachment.id)
                        .put("noteId", attachment.noteId)
                        .put("fileName", attachment.fileName)
                        .put("mimeType", attachment.mimeType)
                        .put("byteCount", attachment.byteCount)
                        .put("durationMs", attachment.durationMs)
                        .put("createdAt", attachment.createdAt)
                        .put("sha256", attachment.sha256)
                        .put("entryName", attachmentEntryName(attachment.id))
                )
            }
        }
        val imageAttachments = JSONArray().apply {
            snapshot.imageAttachments.sortedBy(NotesBackupImageAttachment::id).forEach { attachment ->
                put(
                    JSONObject()
                        .put("id", attachment.id)
                        .put("noteId", attachment.noteId)
                        .put("fileName", attachment.fileName)
                        .put("mimeType", attachment.mimeType)
                        .put("byteCount", attachment.byteCount)
                        .put("createdAt", attachment.createdAt)
                        .put("sha256", attachment.sha256)
                        .put("entryName", imageEntryName(attachment))
                )
            }
        }
        return try {
            JSONObject()
                .put("format", FORMAT_NAME)
                .put("version", FORMAT_VERSION)
                .put("generatedAt", System.currentTimeMillis())
                .put("contentFormat", "markdown")
                .put(
                    "attachmentCapability",
                    JSONObject().put("status", "implemented").put("supported", true).put("included", true)
                )
                .put("tags", tags)
                .put("notes", notes)
                .put("attachments", attachments)
                .put("imageAttachments", imageAttachments)
                .toString()
        } catch (error: JSONException) {
            throw NoteBackupTransferException("生成 ZIP manifest 失败：${error.message ?: "JSON 编码错误。"}", error)
        }
    }

    internal fun decodeManifest(
        jsonText: String,
        archiveAttachments: Map<String, ByteArray> = emptyMap()
    ): NotesBackupSnapshot {
        val root = try {
            JSONObject(jsonText)
        } catch (error: JSONException) {
            throw NoteBackupTransferException("ZIP manifest 的 JSON 格式损坏。", error)
        }
        val version = root.requiredLong("version")
        val baseKeys = setOf("format", "version", "generatedAt", "contentFormat", "attachmentCapability", "tags", "notes")
        if (version == LEGACY_FORMAT_VERSION.toLong()) {
            requireKeys(root, baseKeys, "manifest")
        } else if (version == ATTACHMENT_FORMAT_VERSION.toLong()) {
            val v2Keys = baseKeys + "attachments"
            val v2ImageKeys = v2Keys + "imageAttachments"
            if (root.keys().asSequence().toSet() !in setOf(v2Keys, v2ImageKeys)) {
                throw NoteBackupTransferException("ZIP manifest 的字段缺失或含有当前版本不支持的字段。")
            }
        } else if (version == FORMAT_VERSION.toLong()) {
            val v3Keys = baseKeys + setOf("attachments", "imageAttachments")
            if (root.keys().asSequence().toSet() != v3Keys) {
                throw NoteBackupTransferException("ZIP manifest 的字段缺失或含有当前版本不支持的字段。")
            }
        } else {
            throw NoteBackupTransferException("ZIP manifest 版本 $version 不受支持；当前支持版本 1、2 和 $FORMAT_VERSION。")
        }
        if (root.requiredString("format") != FORMAT_NAME) throw NoteBackupTransferException("这不是 NoteFlow ZIP 备份包。")
        if (root.requiredLong("generatedAt") <= 0L) throw NoteBackupTransferException("ZIP manifest 缺少有效的生成时间。")
        if (root.requiredString("contentFormat") != "markdown") throw NoteBackupTransferException("ZIP manifest 的正文格式不受支持。")

        val capability = root.optJSONObject("attachmentCapability")
            ?: throw NoteBackupTransferException("ZIP manifest 缺少附件能力状态。")
        requireKeys(capability, setOf("status", "supported", "included"), "attachmentCapability")
        if (version == LEGACY_FORMAT_VERSION.toLong()) {
            if (
                capability.requiredString("status") != "not_implemented" ||
                capability.requiredBoolean("supported") || capability.requiredBoolean("included") ||
                archiveAttachments.isNotEmpty()
            ) throw NoteBackupTransferException("旧版 ZIP 声明了不受支持的附件数据。")
        } else if (
            capability.requiredString("status") != "implemented" ||
            !capability.requiredBoolean("supported") || !capability.requiredBoolean("included")
        ) {
            throw NoteBackupTransferException("ZIP manifest 的附件能力声明无效。")
        }

        val tagsArray = root.optJSONArray("tags") ?: throw NoteBackupTransferException("ZIP manifest 缺少 tags 数组。")
        if (tagsArray.length() > MAX_TAGS) throw NoteBackupTransferException("ZIP 备份包含超过 $MAX_TAGS 个标签，暂不支持导入。")
        val tags = buildList {
            repeat(tagsArray.length()) { index ->
                val item = tagsArray.optJSONObject(index)
                    ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 个标签格式错误。")
                requireKeys(item, setOf("id", "name", "colorArgb"), "tag")
                add(NotesBackupTag(item.requiredLong("id"), item.requiredString("name"), item.requiredLong("colorArgb")))
            }
        }

        val notesArray = root.optJSONArray("notes") ?: throw NoteBackupTransferException("ZIP manifest 缺少 notes 数组。")
        if (notesArray.length() > MAX_NOTES) throw NoteBackupTransferException("ZIP 备份包含超过 $MAX_NOTES 篇笔记，暂不支持导入。")
        val notes = buildList {
            repeat(notesArray.length()) { index ->
                val item = notesArray.optJSONObject(index)
                    ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 篇笔记格式错误。")
                val legacyNoteKeys = setOf("id", "title", "body", "createdAt", "updatedAt", "isPinned", "isDeleted", "colorKey", "customColorArgb", "tagIds")
                val currentNoteKeys = legacyNoteKeys + setOf("isArchived", "contentFormat")
                requireKeys(item, if (version == FORMAT_VERSION.toLong()) currentNoteKeys else legacyNoteKeys, "note")
                val customColorValue = item.opt("customColorArgb")
                val customColor = if (customColorValue == JSONObject.NULL) null else item.requiredLong("customColorArgb")
                val tagIdsArray = item.optJSONArray("tagIds")
                    ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 篇笔记缺少 tagIds 数组。")
                if (tagIdsArray.length() > MAX_TAGS_PER_NOTE) throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 篇笔记关联了过多标签。")
                val tagIds = buildList { repeat(tagIdsArray.length()) { tagIndex -> add(requiredArrayLong(tagIdsArray, tagIndex, "tagIds")) } }
                add(
                    NotesBackupNote(
                        id = item.requiredLong("id"), title = item.requiredString("title"), body = item.requiredString("body"),
                        createdAt = item.requiredLong("createdAt"), updatedAt = item.requiredLong("updatedAt"),
                        isPinned = item.requiredBoolean("isPinned"), isDeleted = item.requiredBoolean("isDeleted"),
                        colorKey = item.requiredInt("colorKey"), customColorArgb = customColor, tagIds = tagIds,
                        isArchived = if (version == FORMAT_VERSION.toLong()) item.requiredBoolean("isArchived") else false,
                        contentFormat = if (version == FORMAT_VERSION.toLong()) item.requiredString("contentFormat") else "markdown"
                    )
                )
            }
        }

        val attachments = if (version == LEGACY_FORMAT_VERSION.toLong()) {
            emptyList()
        } else {
            val array = root.optJSONArray("attachments") ?: throw NoteBackupTransferException("ZIP manifest 缺少 attachments 数组。")
            if (array.length() > MAX_ATTACHMENTS) throw NoteBackupTransferException("ZIP 包含超过 $MAX_ATTACHMENTS 个录音附件。")
            buildList {
                repeat(array.length()) { index ->
                    val item = array.optJSONObject(index)
                        ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 个附件格式错误。")
                    requireKeys(item, setOf("id", "noteId", "fileName", "mimeType", "byteCount", "durationMs", "createdAt", "sha256", "entryName"), "attachment")
                    val id = item.requiredString("id")
                    val entryName = item.requiredString("entryName")
                    if (entryName != attachmentEntryName(id)) throw NoteBackupTransferException("附件条目名称与 manifest 不一致。")
                    val contents = archiveAttachments[entryName]
                        ?: throw NoteBackupTransferException("ZIP 缺少附件文件：${item.requiredString("fileName")}")
                    val byteCount = item.requiredLong("byteCount")
                    if (byteCount != contents.size.toLong()) throw NoteBackupTransferException("ZIP 附件大小与 manifest 不匹配。")
                    val attachment = NotesBackupAttachment(
                        id = id,
                        noteId = item.requiredLong("noteId"),
                        fileName = item.requiredString("fileName"),
                        mimeType = item.requiredString("mimeType"),
                        byteCount = byteCount,
                        durationMs = item.requiredLong("durationMs"),
                        createdAt = item.requiredLong("createdAt"),
                        sha256 = item.requiredString("sha256"),
                        bytes = contents
                    )
                    add(attachment)
                }
            }
        }
        val imageAttachments = if (version < ATTACHMENT_FORMAT_VERSION.toLong() || !root.has("imageAttachments")) {
            emptyList()
        } else {
            val array = root.optJSONArray("imageAttachments")
                ?: throw NoteBackupTransferException("ZIP manifest 的 imageAttachments 字段必须是数组。")
            if (array.length() > MAX_IMAGE_ATTACHMENTS) throw NoteBackupTransferException("ZIP 包含超过 $MAX_IMAGE_ATTACHMENTS 个图片附件。")
            buildList {
                repeat(array.length()) { index ->
                    val item = array.optJSONObject(index)
                        ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 个图片附件格式错误。")
                    requireKeys(item, setOf("id", "noteId", "fileName", "mimeType", "byteCount", "createdAt", "sha256", "entryName"), "imageAttachment")
                    val id = item.requiredString("id")
                    val mimeType = item.requiredString("mimeType")
                    val entryName = item.requiredString("entryName")
                    if (entryName != imageEntryName(id, mimeType)) throw NoteBackupTransferException("图片附件条目名称与 manifest 不一致。")
                    val contents = archiveAttachments[entryName]
                        ?: throw NoteBackupTransferException("ZIP 缺少图片文件：${item.requiredString("fileName")}")
                    val byteCount = item.requiredLong("byteCount")
                    if (byteCount != contents.size.toLong()) throw NoteBackupTransferException("ZIP 图片大小与 manifest 不匹配。")
                    add(
                        NotesBackupImageAttachment(
                            id = id,
                            noteId = item.requiredLong("noteId"),
                            fileName = item.requiredString("fileName"),
                            mimeType = mimeType,
                            byteCount = byteCount,
                            createdAt = item.requiredLong("createdAt"),
                            sha256 = item.requiredString("sha256"),
                            bytes = contents
                        )
                    )
                }
            }
        }
        val declaredEntries = attachments.mapTo(mutableSetOf()) { attachmentEntryName(it.id) }
        declaredEntries += imageAttachments.map { imageEntryName(it.id, it.mimeType) }
        if (archiveAttachments.keys != declaredEntries) throw NoteBackupTransferException("ZIP 包含未声明或重复的附件条目。")
        return NotesBackupSnapshot(notes = notes, tags = tags, attachments = attachments, imageAttachments = imageAttachments).also(::validateSnapshot)
    }

    private fun validateSnapshot(snapshot: NotesBackupSnapshot) {
        if (snapshot.notes.size > MAX_NOTES) throw NoteBackupTransferException("备份包含超过 $MAX_NOTES 篇笔记，暂不支持处理。")
        if (snapshot.tags.size > MAX_TAGS) throw NoteBackupTransferException("备份包含超过 $MAX_TAGS 个标签，暂不支持处理。")
        if (snapshot.attachments.size > MAX_ATTACHMENTS) throw NoteBackupTransferException("备份包含超过 $MAX_ATTACHMENTS 个录音附件。")
        if (snapshot.imageAttachments.size > MAX_IMAGE_ATTACHMENTS) throw NoteBackupTransferException("备份包含超过 $MAX_IMAGE_ATTACHMENTS 个图片附件。")
        if (snapshot.attachments.size + snapshot.imageAttachments.size > AudioAttachmentFiles.MAX_BACKUP_ATTACHMENTS) {
            throw NoteBackupTransferException("备份中的音频与图片附件合计超过 ${AudioAttachmentFiles.MAX_BACKUP_ATTACHMENTS} 个。")
        }
        val tagIds = mutableSetOf<Long>()
        val tagNames = mutableSetOf<String>()
        snapshot.tags.forEach { tag ->
            if (tag.id <= 0L) throw NoteBackupTransferException("备份标签 ID 必须是正整数。")
            if (!tagIds.add(tag.id)) throw NoteBackupTransferException("ZIP manifest 包含重复的标签 ID。")
            if (tag.name.isBlank() || tag.name.length > MAX_TAG_NAME_LENGTH) throw NoteBackupTransferException("备份包含空白或过长的标签名称。")
            if (!tagNames.add(tag.name.trim().lowercase(Locale.ROOT))) throw NoteBackupTransferException("ZIP manifest 包含重复的标签名称。")
            if (tag.colorArgb !in 0xFF000000L..0xFFFFFFFFL) throw NoteBackupTransferException("ZIP manifest 包含无效的标签颜色。")
        }
        val noteIds = mutableSetOf<Long>()
        snapshot.notes.forEach { note ->
            if (note.id <= 0L) throw NoteBackupTransferException("备份笔记 ID 必须是正整数。")
            if (!noteIds.add(note.id)) throw NoteBackupTransferException("ZIP manifest 包含重复的笔记 ID。")
            if (NoteColor.entries.none { it.key == note.colorKey }) throw NoteBackupTransferException("ZIP manifest 包含不支持的笔记颜色。")
            if (note.customColorArgb != null && note.customColorArgb !in 0xFF000000L..0xFFFFFFFFL) throw NoteBackupTransferException("ZIP manifest 包含无效的自定义笔记颜色。")
            if (note.contentFormat.isBlank() || note.contentFormat.length > 40 || note.contentFormat.any(Char::isISOControl)) {
                throw NoteBackupTransferException("ZIP manifest 包含无效的笔记内容格式。")
            }
            if (note.tagIds.size > MAX_TAGS_PER_NOTE) throw NoteBackupTransferException("备份笔记关联了过多标签。")
            if (note.tagIds.size != note.tagIds.toSet().size) throw NoteBackupTransferException("ZIP manifest 的笔记标签关系包含重复项。")
            if (note.tagIds.any { it !in tagIds }) throw NoteBackupTransferException("ZIP manifest 的笔记引用了不存在的标签。")
        }
        val attachmentIds = mutableSetOf<String>()
        var totalAttachmentBytes = 0L
        snapshot.attachments.forEach { attachment ->
            if (!attachment.id.matches(Regex(UUID_PATTERN))) throw NoteBackupTransferException("ZIP manifest 包含无效的附件 ID。")
            if (!attachmentIds.add(attachment.id)) throw NoteBackupTransferException("ZIP manifest 包含重复的附件 ID。")
            if (attachment.noteId !in noteIds) throw NoteBackupTransferException("ZIP 附件引用了不存在的笔记。")
            if (attachment.fileName.isBlank() || attachment.fileName.length > 120 || '/' in attachment.fileName || '\\' in attachment.fileName || attachment.fileName.any(Char::isISOControl) || !attachment.fileName.endsWith(".m4a", true)) {
                throw NoteBackupTransferException("ZIP manifest 包含不安全或无效的录音文件名。")
            }
            if (attachment.mimeType != AudioAttachmentFiles.MIME_TYPE) throw NoteBackupTransferException("ZIP manifest 包含不支持的录音 MIME 类型。")
            if (attachment.byteCount !in 1..AudioAttachmentFiles.MAX_ATTACHMENT_BYTES.toLong() || attachment.byteCount != attachment.bytes.size.toLong()) {
                throw NoteBackupTransferException("ZIP manifest 包含无效的录音文件大小。")
            }
            if (attachment.durationMs !in 1..AudioAttachmentFiles.MAX_DURATION_MS) throw NoteBackupTransferException("ZIP manifest 包含无效的录音时长。")
            if (!attachment.sha256.matches(Regex("[a-fA-F0-9]{64}")) || sha256(attachment.bytes) != attachment.sha256.lowercase(Locale.ROOT)) {
                throw NoteBackupTransferException("ZIP 附件 SHA-256 校验失败：${attachment.fileName}")
            }
            totalAttachmentBytes += attachment.bytes.size
            if (totalAttachmentBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) throw NoteBackupTransferException("ZIP 附件解压总大小超过 24 MB。")
        }
        val imageIds = mutableSetOf<String>()
        snapshot.imageAttachments.forEach { attachment ->
            if (!attachment.id.matches(Regex(UUID_PATTERN))) throw NoteBackupTransferException("ZIP manifest 包含无效的图片附件 ID。")
            if (!imageIds.add(attachment.id)) throw NoteBackupTransferException("ZIP manifest 包含重复的图片附件 ID。")
            if (attachment.noteId !in noteIds) throw NoteBackupTransferException("ZIP 图片附件引用了不存在的笔记。")
            if (attachment.fileName.isBlank() || attachment.fileName.length > 120 || '/' in attachment.fileName || '\\' in attachment.fileName || attachment.fileName.any(Char::isISOControl)) {
                throw NoteBackupTransferException("ZIP manifest 包含不安全或无效的图片文件名。")
            }
            if (attachment.mimeType !in setOf(ImageAttachmentFiles.MIME_JPEG, ImageAttachmentFiles.MIME_PNG, ImageAttachmentFiles.MIME_WEBP)) {
                throw NoteBackupTransferException("ZIP manifest 包含不支持的图片 MIME 类型。")
            }
            if (attachment.byteCount !in 1..ImageAttachmentFiles.MAX_ATTACHMENT_BYTES.toLong() || attachment.byteCount != attachment.bytes.size.toLong()) {
                throw NoteBackupTransferException("ZIP manifest 包含无效的图片文件大小。")
            }
            val extension = ImageAttachmentFiles.archiveExtension(attachment.mimeType)
            if (!attachment.fileName.endsWith(".$extension", ignoreCase = true)) throw NoteBackupTransferException("ZIP 图片文件名扩展名与 MIME 类型不一致。")
            if (!attachment.sha256.matches(Regex("[a-fA-F0-9]{64}")) || sha256(attachment.bytes) != attachment.sha256.lowercase(Locale.ROOT)) {
                throw NoteBackupTransferException("ZIP 图片 SHA-256 校验失败：${attachment.fileName}")
            }
            if (!ImageAttachmentFiles.hasValidImageHeader(attachment.bytes, attachment.mimeType)) {
                throw NoteBackupTransferException("ZIP 图片内容与 MIME 类型不匹配：${attachment.fileName}")
            }
            totalAttachmentBytes += attachment.bytes.size
            if (totalAttachmentBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) throw NoteBackupTransferException("ZIP 附件解压总大小超过 24 MB。")
        }
        if (snapshot.attachments.isNotEmpty() && snapshot.attachments.any { it.noteId !in noteIds }) {
            throw NoteBackupTransferException("ZIP 附件引用了不存在的笔记。")
        }
    }

    private data class CentralEntry(
        val name: String,
        val crc32: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val method: Int,
        val flags: Int,
        val localOffset: Int
    )

    private fun readValidatedEntries(bytes: ByteArray, maxManifestBytes: Int): Map<String, ByteArray> {
        val entries = parseCentralDirectory(bytes, maxManifestBytes)
        val localOrder = entries.sortedBy(CentralEntry::localOffset)
        if (localOrder.firstOrNull()?.localOffset != 0 || localOrder.map(CentralEntry::localOffset).toSet().size != entries.size) {
            throw NoteBackupTransferException("ZIP 备份包损坏：本地文件头顺序无效。")
        }
        val expected = localOrder.associateBy(CentralEntry::name)
        val result = linkedMapOf<String, ByteArray>()
        var totalUncompressed = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes), StandardCharsets.UTF_8).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    validateEntryName(entry.name)
                    val meta = expected[entry.name]
                        ?: throw NoteBackupTransferException("ZIP 本地条目与 central directory 不匹配。")
                    if (entry.isDirectory || entry.name in result || entry.method != meta.method) {
                        throw NoteBackupTransferException("ZIP 包含重复或不一致的条目。")
                    }
                    val limit = if (entry.name == MANIFEST_ENTRY) maxManifestBytes else AudioAttachmentFiles.MAX_ATTACHMENT_BYTES
                    if (meta.uncompressedSize > limit || entry.size > limit) {
                        throw NoteBackupTransferException(if (entry.name == MANIFEST_ENTRY) "ZIP manifest 超过 ${maxManifestBytes / (1024 * 1024)} MB。" else "ZIP 单个录音附件超过 10 MB。")
                    }
                    val output = ByteArrayOutputStream(minOf(meta.uncompressedSize.toInt(), 64 * 1024))
                    val crc = CRC32()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var countTotal = 0L
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        countTotal += count
                        totalUncompressed += count
                        if (countTotal > limit || totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            throw NoteBackupTransferException("ZIP 解压后内容超过允许大小。")
                        }
                        output.write(buffer, 0, count)
                        crc.update(buffer, 0, count)
                    }
                    zip.closeEntry()
                    if (countTotal != meta.uncompressedSize || crc.value != meta.crc32) {
                        throw NoteBackupTransferException("ZIP 条目大小或 CRC 校验失败，备份包可能已损坏。")
                    }
                    result[entry.name] = output.toByteArray()
                }
            }
        } catch (error: NoteBackupTransferException) {
            throw error
        } catch (error: ZipException) {
            throw NoteBackupTransferException("ZIP 条目解压或 CRC 校验失败，备份包可能已损坏。", error)
        }
        if (result.keys != expected.keys) throw NoteBackupTransferException("ZIP central directory 与本地文件条目数量不一致。")
        return result
    }

    private fun parseCentralDirectory(bytes: ByteArray, maxManifestBytes: Int): List<CentralEntry> {
        if (bytes.size < 22) throw NoteBackupTransferException("文件不是完整的 ZIP 备份包。")
        val endOffset = findEndOfCentralDirectory(bytes)
            ?: throw NoteBackupTransferException("ZIP 备份包损坏：缺少完整的 central directory。")
        val disk = readU16(bytes, endOffset + 4)
        val centralDisk = readU16(bytes, endOffset + 6)
        val entriesOnDisk = readU16(bytes, endOffset + 8)
        val entryCount = readU16(bytes, endOffset + 10)
        val directorySize = readU32(bytes, endOffset + 12)
        val directoryOffset = readU32(bytes, endOffset + 16)
        if (disk != 0 || centralDisk != 0 || entriesOnDisk != entryCount) throw NoteBackupTransferException("不支持分卷 ZIP 备份。")
        if (entryCount !in 1..(MAX_ATTACHMENTS + MAX_IMAGE_ATTACHMENTS + 1)) throw NoteBackupTransferException("ZIP 备份条目数量超出允许范围。")
        if (directorySize == 0xFFFFFFFFL || directoryOffset == 0xFFFFFFFFL) throw NoteBackupTransferException("暂不支持 ZIP64 备份包。")
        if (directoryOffset + directorySize != endOffset.toLong()) throw NoteBackupTransferException("ZIP 备份包损坏：central directory 范围无效。")
        var cursor = directoryOffset.toInt()
        val entries = mutableListOf<CentralEntry>()
        repeat(entryCount) {
            if (cursor < 0 || cursor + 46 > endOffset || readU32(bytes, cursor) != CENTRAL_DIRECTORY_SIGNATURE) {
                throw NoteBackupTransferException("ZIP 备份包损坏：central directory 条目无效。")
            }
            val flags = readU16(bytes, cursor + 8)
            val method = readU16(bytes, cursor + 10)
            val crc = readU32(bytes, cursor + 16)
            val compressed = readU32(bytes, cursor + 20)
            val uncompressed = readU32(bytes, cursor + 24)
            val nameLength = readU16(bytes, cursor + 28)
            val extraLength = readU16(bytes, cursor + 30)
            val commentLength = readU16(bytes, cursor + 32)
            val diskStart = readU16(bytes, cursor + 34)
            val localOffset = readU32(bytes, cursor + 42)
            if (compressed == 0xFFFFFFFFL || uncompressed == 0xFFFFFFFFL || localOffset == 0xFFFFFFFFL || diskStart != 0) {
                throw NoteBackupTransferException("ZIP 备份包使用了当前版本不支持的 ZIP64 或分卷格式。")
            }
            if (flags and (ENCRYPTED_FLAG or STRONG_ENCRYPTION_FLAG) != 0) throw NoteBackupTransferException("加密 ZIP 备份暂不支持导入。")
            if (method != STORED_METHOD && method != DEFLATED_METHOD) throw NoteBackupTransferException("ZIP 条目使用了不支持的压缩方式。")
            val recordSize = 46L + nameLength + extraLength + commentLength
            if (recordSize <= 46 || cursor + recordSize > endOffset) throw NoteBackupTransferException("ZIP central directory 长度无效。")
            val nameStart = cursor + 46
            val name = decodeUtf8(bytes.copyOfRange(nameStart, nameStart + nameLength))
            validateEntryName(name)
            if (name != MANIFEST_ENTRY && !name.matches(Regex("attachments/$UUID_PATTERN\\.m4a")) &&
                !name.matches(Regex("image_attachments/$UUID_PATTERN\\.(?:jpg|png|webp)"))) {
                throw NoteBackupTransferException("ZIP 包含未支持的文件条目。")
            }
            if (entries.any { it.name == name }) throw NoteBackupTransferException("ZIP 包含重复的文件条目。")
            val sizeLimit = if (name == MANIFEST_ENTRY) maxManifestBytes.toLong() else AudioAttachmentFiles.MAX_ATTACHMENT_BYTES.toLong()
            if (uncompressed > sizeLimit) throw NoteBackupTransferException(if (name == MANIFEST_ENTRY) "ZIP manifest 超过 ${maxManifestBytes / (1024 * 1024)} MB。" else "ZIP 单个附件超过 10 MB。")
            if (uncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) throw NoteBackupTransferException("ZIP 解压后内容超过允许大小。")
            if (uncompressed > 1_000_000 && (compressed == 0L || uncompressed / compressed.coerceAtLeast(1) > 1_000)) {
                throw NoteBackupTransferException("ZIP 条目压缩比例异常，已拒绝导入。")
            }
            val local = localOffset.toInt()
            if (local < 0 || local + 30 > directoryOffset || readU32(bytes, local) != LOCAL_FILE_SIGNATURE) {
                throw NoteBackupTransferException("ZIP 本地文件头无效。")
            }
            val localFlags = readU16(bytes, local + 6)
            val localMethod = readU16(bytes, local + 8)
            val localCrc = readU32(bytes, local + 14)
            val localCompressed = readU32(bytes, local + 18)
            val localUncompressed = readU32(bytes, local + 22)
            val localNameLength = readU16(bytes, local + 26)
            val localExtraLength = readU16(bytes, local + 28)
            val dataOffset = local + 30 + localNameLength + localExtraLength
            if (localFlags != flags || localMethod != method || localNameLength != nameLength || dataOffset > directoryOffset ||
                decodeUtf8(bytes.copyOfRange(local + 30, local + 30 + localNameLength)) != name
            ) throw NoteBackupTransferException("ZIP 本地文件头与 central directory 不一致。")
            val dataEnd = dataOffset.toLong() + compressed
            if (dataEnd > directoryOffset) throw NoteBackupTransferException("ZIP 条目数据范围无效。")
            if (flags and DATA_DESCRIPTOR_FLAG == 0 &&
                (localCrc != crc || localCompressed != compressed || localUncompressed != uncompressed)
            ) throw NoteBackupTransferException("ZIP 本地文件大小或校验值与 central directory 不一致。")
            if (flags and DATA_DESCRIPTOR_FLAG != 0) {
                val descriptor = dataEnd.toInt()
                val hasSignature = descriptor + 4 <= directoryOffset && readU32(bytes, descriptor) == DATA_DESCRIPTOR_SIGNATURE
                val value = descriptor + if (hasSignature) 4 else 0
                val expectedLength = if (hasSignature) 16 else 12
                if (dataEnd + expectedLength > directoryOffset || readU32(bytes, value) != crc ||
                    readU32(bytes, value + 4) != compressed || readU32(bytes, value + 8) != uncompressed
                ) throw NoteBackupTransferException("ZIP data descriptor 无效。")
            }
            entries += CentralEntry(name, crc, compressed, uncompressed, method, flags, local)
            cursor += recordSize.toInt()
        }
        if (cursor.toLong() != directoryOffset + directorySize) throw NoteBackupTransferException("ZIP central directory 长度不匹配。")
        if (entries.count { it.name == MANIFEST_ENTRY } != 1) throw NoteBackupTransferException("ZIP 备份必须恰好包含一个 manifest.json。")
        val localOrder = entries.sortedBy(CentralEntry::localOffset)
        var previousDataEnd = 0L
        localOrder.forEach { entry ->
            if (entry.localOffset.toLong() < previousDataEnd) throw NoteBackupTransferException("ZIP 条目数据范围重叠。")
            val localNameLength = readU16(bytes, entry.localOffset + 26)
            val localExtraLength = readU16(bytes, entry.localOffset + 28)
            val start = entry.localOffset + 30 + localNameLength + localExtraLength
            previousDataEnd = start + entry.compressedSize
            if (entry.flags and DATA_DESCRIPTOR_FLAG != 0) {
                val descriptorOffset = previousDataEnd.toInt()
                previousDataEnd += if (readU32(bytes, descriptorOffset) == DATA_DESCRIPTOR_SIGNATURE) 16 else 12
            }
            if (previousDataEnd > directoryOffset) throw NoteBackupTransferException("ZIP 条目超出 central directory 范围。")
        }
        return entries
    }

    private fun findEndOfCentralDirectory(bytes: ByteArray): Int? {
        val first = (bytes.size - 22 - MAX_ZIP_COMMENT_BYTES).coerceAtLeast(0)
        for (offset in bytes.size - 22 downTo first) {
            if (readU32(bytes, offset) == END_OF_CENTRAL_DIRECTORY_SIGNATURE) {
                val commentLength = readU16(bytes, offset + 20)
                if (offset + 22 + commentLength == bytes.size) return offset
            }
        }
        return null
    }

    private fun readArchiveBytes(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) throw NoteBackupTransferException("ZIP 文件超过 ${maxBytes / (1024 * 1024)} MB，暂不支持导入。")
                output.write(buffer, 0, count)
            }
        } catch (error: NoteBackupTransferException) {
            throw error
        } catch (error: IOException) {
            throw NoteBackupTransferException("读取 ZIP 文件失败：${error.message ?: "请检查文件后重试。"}", error)
        }
        return output.toByteArray()
    }

    private fun validateEntryName(name: String) {
        val separators = name.replace('\\', '/')
        val segments = separators.split('/')
        if (name.isBlank() || name.startsWith('/') || name.startsWith('\\') || Regex("^[A-Za-z]:").containsMatchIn(name) ||
            '\u0000' in name || segments.any { it == ".." || it == "." } || name.contains('\\')
        ) throw NoteBackupTransferException("ZIP 包含不安全的文件路径，已拒绝导入。")
    }

    private fun attachmentEntryName(id: String) = "attachments/$id.m4a"

    private fun imageEntryName(attachment: NotesBackupImageAttachment): String =
        imageEntryName(attachment.id, attachment.mimeType)

    private fun imageEntryName(id: String, mimeType: String): String =
        "image_attachments/$id.${ImageAttachmentFiles.archiveExtension(mimeType)}"

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { byte -> "%02x".format(byte) }

    private fun decodeUtf8(bytes: ByteArray): String = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (error: CharacterCodingException) {
        throw NoteBackupTransferException("ZIP manifest 或条目名称不是有效的 UTF-8。", error)
    }

    private fun requireKeys(json: JSONObject, expected: Set<String>, label: String) {
        if (json.keys().asSequence().toSet() != expected) {
            throw NoteBackupTransferException("ZIP manifest 的 $label 字段缺失或含有当前版本不支持的字段。")
        }
    }

    private fun JSONObject.requiredString(key: String): String =
        opt(key) as? String ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是字符串。")

    private fun JSONObject.requiredBoolean(key: String): Boolean =
        opt(key) as? Boolean ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是布尔值。")

    private fun JSONObject.requiredLong(key: String): Long {
        val number = opt(key) as? Number ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是整数。")
        return number.toString().toLongOrNull() ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是有效的 64 位整数。")
    }

    private fun JSONObject.requiredInt(key: String): Int {
        val value = requiredLong(key)
        if (value !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) throw NoteBackupTransferException("ZIP manifest 的 $key 字段超出有效范围。")
        return value.toInt()
    }

    private fun requiredArrayLong(array: JSONArray, index: Int, field: String): Long {
        val number = array.opt(index) as? Number ?: throw NoteBackupTransferException("ZIP manifest 的 $field[$index] 必须是整数。")
        return number.toString().toLongOrNull() ?: throw NoteBackupTransferException("ZIP manifest 的 $field[$index] 不是有效的 64 位整数。")
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 2 > bytes.size) throw NoteBackupTransferException("ZIP 结构长度越界。")
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readU32(bytes: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 4 > bytes.size) throw NoteBackupTransferException("ZIP 结构长度越界。")
        return (bytes[offset].toLong() and 0xFF) or ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or ((bytes[offset + 3].toLong() and 0xFF) shl 24)
    }

    private const val LOCAL_FILE_SIGNATURE = 0x04034B50L
    private const val CENTRAL_DIRECTORY_SIGNATURE = 0x02014B50L
    private const val END_OF_CENTRAL_DIRECTORY_SIGNATURE = 0x06054B50L
    private const val DATA_DESCRIPTOR_SIGNATURE = 0x08074B50L
    private const val STORED_METHOD = ZipEntry.STORED
    private const val DEFLATED_METHOD = ZipEntry.DEFLATED
    private const val DATA_DESCRIPTOR_FLAG = 0x0008
    private const val ENCRYPTED_FLAG = 0x0001
    private const val STRONG_ENCRYPTION_FLAG = 0x0040
    private const val MAX_ZIP_COMMENT_BYTES = 65_535
}

internal fun backupRestoreMessage(summary: NotesBackupImportSummary): String = buildString {
    append("ZIP 恢复完成：导入 ${summary.importedNotes} 篇，重复内容跳过 ${summary.duplicateNotesSkipped} 篇")
    if (summary.reassignedNoteIds > 0) append("，ID 冲突后另分配 ${summary.reassignedNoteIds} 个新 ID")
    append("；新增标签 ${summary.importedTags} 个，复用 ${summary.reusedTags} 个")
    if (summary.renamedTags > 0) append("，同名异色标签重命名 ${summary.renamedTags} 个")
    append("；恢复录音附件 ${summary.importedAttachments} 个")
    if (summary.skippedAttachments > 0) append("，因重复笔记跳过附件 ${summary.skippedAttachments} 个")
    append("；恢复图片附件 ${summary.importedImageAttachments} 个")
    if (summary.skippedImageAttachments > 0) append("，因重复笔记跳过图片 ${summary.skippedImageAttachments} 个")
    append("。")
}
