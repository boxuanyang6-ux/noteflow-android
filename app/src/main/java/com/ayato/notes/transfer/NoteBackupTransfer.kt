package com.ayato.notes.transfer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ayato.notes.data.NoteColor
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
    private const val FORMAT_VERSION = 1
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val MAX_NOTES = 20_000
    private const val MAX_TAGS = 5_000
    private const val MAX_TAGS_PER_NOTE = 5_000
    private const val MAX_TAG_NAME_LENGTH = 40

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
        try {
            ZipOutputStream(output.buffered(), StandardCharsets.UTF_8).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(manifest)
                zip.closeEntry()
            }
        } catch (error: IOException) {
            throw NoteBackupTransferException(
                "写入 ZIP 备份失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查存储空间后重试。"}",
                error
            )
        }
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
                "ZIP 已通过格式校验，但写入本地数据库失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查本地存储后重试。"}",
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
            val centralFile = validateZipEnvelope(bytes, maxManifestBytes)
            val manifestBytes = readManifestEntry(bytes, centralFile, maxManifestBytes)
            val manifestText = decodeUtf8(manifestBytes)
            return decodeManifest(manifestText)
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
                put(
                    JSONObject()
                        .put("id", tag.id)
                        .put("name", tag.name)
                        .put("colorArgb", tag.colorArgb)
                )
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
                        .put("tagIds", tagIds)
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
                    JSONObject()
                        .put("status", "not_implemented")
                        .put("supported", false)
                        .put("included", false)
                )
                .put("tags", tags)
                .put("notes", notes)
                .toString()
        } catch (error: JSONException) {
            throw NoteBackupTransferException("生成 ZIP manifest 失败：${error.message ?: "JSON 编码错误。"}", error)
        }
    }

    internal fun decodeManifest(jsonText: String): NotesBackupSnapshot {
        val root = try {
            JSONObject(jsonText)
        } catch (error: JSONException) {
            throw NoteBackupTransferException("ZIP manifest 的 JSON 格式损坏。", error)
        }
        requireKeys(
            root,
            setOf("format", "version", "generatedAt", "contentFormat", "attachmentCapability", "tags", "notes"),
            "manifest"
        )
        if (root.requiredString("format") != FORMAT_NAME) {
            throw NoteBackupTransferException("这不是 NoteFlow ZIP 备份包。")
        }
        val version = root.requiredLong("version")
        if (version != FORMAT_VERSION.toLong()) {
            throw NoteBackupTransferException("ZIP manifest 版本 $version 不受支持；当前支持版本 $FORMAT_VERSION。")
        }
        if (root.requiredLong("generatedAt") <= 0L) {
            throw NoteBackupTransferException("ZIP manifest 缺少有效的生成时间。")
        }
        if (root.requiredString("contentFormat") != "markdown") {
            throw NoteBackupTransferException("ZIP manifest 的正文格式不受支持。")
        }
        val attachmentCapability = root.optJSONObject("attachmentCapability")
            ?: throw NoteBackupTransferException("ZIP manifest 缺少附件能力状态。")
        requireKeys(attachmentCapability, setOf("status", "supported", "included"), "attachmentCapability")
        if (
            attachmentCapability.requiredString("status") != "not_implemented" ||
            attachmentCapability.requiredBoolean("supported") ||
            attachmentCapability.requiredBoolean("included")
        ) {
            throw NoteBackupTransferException("ZIP manifest 声明了当前版本不支持的附件数据。")
        }

        val tagsArray = root.optJSONArray("tags")
            ?: throw NoteBackupTransferException("ZIP manifest 缺少 tags 数组。")
        if (tagsArray.length() > MAX_TAGS) {
            throw NoteBackupTransferException("ZIP 备份包含超过 $MAX_TAGS 个标签，暂不支持导入。")
        }
        val tags = buildList {
            repeat(tagsArray.length()) { index ->
                val item = tagsArray.optJSONObject(index)
                    ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 个标签格式错误。")
                requireKeys(item, setOf("id", "name", "colorArgb"), "tag")
                add(
                    NotesBackupTag(
                        id = item.requiredLong("id"),
                        name = item.requiredString("name"),
                        colorArgb = item.requiredLong("colorArgb")
                    )
                )
            }
        }

        val notesArray = root.optJSONArray("notes")
            ?: throw NoteBackupTransferException("ZIP manifest 缺少 notes 数组。")
        if (notesArray.length() > MAX_NOTES) {
            throw NoteBackupTransferException("ZIP 备份包含超过 $MAX_NOTES 篇笔记，暂不支持导入。")
        }
        val notes = buildList {
            repeat(notesArray.length()) { index ->
                val item = notesArray.optJSONObject(index)
                    ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 篇笔记格式错误。")
                requireKeys(
                    item,
                    setOf("id", "title", "body", "createdAt", "updatedAt", "isPinned", "isDeleted", "colorKey", "customColorArgb", "tagIds"),
                    "note"
                )
                val customColorValue = item.opt("customColorArgb")
                val customColorArgb = if (customColorValue == JSONObject.NULL) {
                    null
                } else {
                    item.requiredLong("customColorArgb")
                }
                val tagIdsArray = item.optJSONArray("tagIds")
                    ?: throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 篇笔记缺少 tagIds 数组。")
                if (tagIdsArray.length() > MAX_TAGS_PER_NOTE) {
                    throw NoteBackupTransferException("ZIP manifest 的第 ${index + 1} 篇笔记关联了过多标签。")
                }
                val tagIds = buildList {
                    repeat(tagIdsArray.length()) { tagIndex ->
                        add(requiredArrayLong(tagIdsArray, tagIndex, "tagIds"))
                    }
                }
                add(
                    NotesBackupNote(
                        id = item.requiredLong("id"),
                        title = item.requiredString("title"),
                        body = item.requiredString("body"),
                        createdAt = item.requiredLong("createdAt"),
                        updatedAt = item.requiredLong("updatedAt"),
                        isPinned = item.requiredBoolean("isPinned"),
                        isDeleted = item.requiredBoolean("isDeleted"),
                        colorKey = item.requiredInt("colorKey"),
                        customColorArgb = customColorArgb,
                        tagIds = tagIds
                    )
                )
            }
        }
        return NotesBackupSnapshot(notes = notes, tags = tags).also(::validateSnapshot)
    }

    private fun validateSnapshot(snapshot: NotesBackupSnapshot) {
        if (snapshot.notes.size > MAX_NOTES) {
            throw NoteBackupTransferException("备份包含超过 $MAX_NOTES 篇笔记，暂不支持处理。")
        }
        if (snapshot.tags.size > MAX_TAGS) {
            throw NoteBackupTransferException("备份包含超过 $MAX_TAGS 个标签，暂不支持处理。")
        }
        val tagIds = mutableSetOf<Long>()
        val tagNames = mutableSetOf<String>()
        snapshot.tags.forEach { tag ->
            if (tag.id <= 0L) throw NoteBackupTransferException("备份标签 ID 必须是正整数。")
            if (!tagIds.add(tag.id)) throw NoteBackupTransferException("ZIP manifest 包含重复的标签 ID。")
            if (tag.name.isBlank() || tag.name.length > MAX_TAG_NAME_LENGTH) {
                throw NoteBackupTransferException("备份包含空白或过长的标签名称。")
            }
            if (!tagNames.add(tag.name.trim().lowercase(Locale.ROOT))) {
                throw NoteBackupTransferException("ZIP manifest 包含重复的标签名称。")
            }
            if (tag.colorArgb !in 0xFF000000L..0xFFFFFFFFL) {
                throw NoteBackupTransferException("ZIP manifest 包含无效的标签颜色。")
            }
        }
        val noteIds = mutableSetOf<Long>()
        snapshot.notes.forEach { note ->
            if (note.id <= 0L) throw NoteBackupTransferException("备份笔记 ID 必须是正整数。")
            if (!noteIds.add(note.id)) throw NoteBackupTransferException("ZIP manifest 包含重复的笔记 ID。")
            if (NoteColor.entries.none { it.key == note.colorKey }) {
                throw NoteBackupTransferException("ZIP manifest 包含不支持的笔记颜色。")
            }
            if (note.customColorArgb != null && note.customColorArgb !in 0xFF000000L..0xFFFFFFFFL) {
                throw NoteBackupTransferException("ZIP manifest 包含无效的自定义笔记颜色。")
            }
            if (note.tagIds.size > MAX_TAGS_PER_NOTE) {
                throw NoteBackupTransferException("备份笔记关联了过多标签。")
            }
            if (note.tagIds.size != note.tagIds.toSet().size) {
                throw NoteBackupTransferException("ZIP manifest 的笔记标签关系包含重复项。")
            }
            if (note.tagIds.any { it !in tagIds }) {
                throw NoteBackupTransferException("ZIP manifest 的笔记引用了不存在的标签。")
            }
        }
    }

    private data class CentralFile(
        val name: String,
        val crc32: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val method: Int,
        val flags: Int,
        val localHeaderOffset: Int,
        val dataOffset: Int,
        val centralDirectoryOffset: Int
    )

    private fun validateZipEnvelope(bytes: ByteArray, maxManifestBytes: Int): CentralFile {
        if (bytes.size < 22) throw NoteBackupTransferException("文件不是完整的 ZIP 备份包。")
        val endOffset = findEndOfCentralDirectory(bytes)
            ?: throw NoteBackupTransferException("ZIP 备份包损坏：缺少完整的 central directory。")
        val diskNumber = readU16(bytes, endOffset + 4)
        val centralDisk = readU16(bytes, endOffset + 6)
        val entriesOnDisk = readU16(bytes, endOffset + 8)
        val entryCount = readU16(bytes, endOffset + 10)
        val directorySize = readU32(bytes, endOffset + 12)
        val directoryOffset = readU32(bytes, endOffset + 16)
        if (diskNumber != 0 || centralDisk != 0 || entriesOnDisk != entryCount) {
            throw NoteBackupTransferException("不支持分卷 ZIP 备份。")
        }
        if (entryCount != 1) {
            throw NoteBackupTransferException("ZIP 备份必须只包含一个 manifest；当前包的文件条目数不受支持。")
        }
        if (directorySize == 0xFFFFFFFFL || directoryOffset == 0xFFFFFFFFL) {
            throw NoteBackupTransferException("暂不支持 ZIP64 备份包。")
        }
        if (directoryOffset + directorySize != endOffset.toLong()) {
            throw NoteBackupTransferException("ZIP 备份包损坏：central directory 范围无效。")
        }
        val centralOffset = directoryOffset.toInt()
        if (centralOffset < 0 || centralOffset + 46 > bytes.size || readU32(bytes, centralOffset) != CENTRAL_DIRECTORY_SIGNATURE) {
            throw NoteBackupTransferException("ZIP 备份包损坏：central directory 条目无效。")
        }
        val flags = readU16(bytes, centralOffset + 8)
        val method = readU16(bytes, centralOffset + 10)
        val crc32 = readU32(bytes, centralOffset + 16)
        val compressedSize = readU32(bytes, centralOffset + 20)
        val uncompressedSize = readU32(bytes, centralOffset + 24)
        val nameLength = readU16(bytes, centralOffset + 28)
        val extraLength = readU16(bytes, centralOffset + 30)
        val commentLength = readU16(bytes, centralOffset + 32)
        val diskStart = readU16(bytes, centralOffset + 34)
        val localHeaderOffsetValue = readU32(bytes, centralOffset + 42)
        if (
            compressedSize == 0xFFFFFFFFL || uncompressedSize == 0xFFFFFFFFL ||
            localHeaderOffsetValue == 0xFFFFFFFFL || diskStart != 0
        ) {
            throw NoteBackupTransferException("ZIP 备份包使用了当前版本不支持的 ZIP64 或分卷格式。")
        }
        val centralRecordSize = 46L + nameLength + extraLength + commentLength
        if (centralRecordSize != directorySize || centralOffset + centralRecordSize != endOffset.toLong()) {
            throw NoteBackupTransferException("ZIP 备份包损坏：central directory 长度不匹配。")
        }
        if (nameLength == 0) throw NoteBackupTransferException("ZIP 备份包含空文件名条目。")
        val nameStart = centralOffset + 46
        val name = decodeUtf8(bytes.copyOfRange(nameStart, nameStart + nameLength))
        validateEntryName(name)
        if (name != MANIFEST_ENTRY) {
            throw NoteBackupTransferException("ZIP 备份缺少根目录下的 $MANIFEST_ENTRY。")
        }
        if (flags and (ENCRYPTED_FLAG or STRONG_ENCRYPTION_FLAG) != 0) {
            throw NoteBackupTransferException("加密 ZIP 备份暂不支持导入。")
        }
        if (method != STORED_METHOD && method != DEFLATED_METHOD) {
            throw NoteBackupTransferException("ZIP manifest 使用了不支持的压缩方式。")
        }
        if (compressedSize > MAX_ARCHIVE_BYTES || uncompressedSize > maxManifestBytes) {
            throw NoteBackupTransferException("ZIP manifest 超过 ${maxManifestBytes / (1024 * 1024)} MB，暂不支持导入。")
        }

        val localOffset = localHeaderOffsetValue.toInt()
        if (localOffset != 0 || localOffset + 30 > centralOffset || readU32(bytes, localOffset) != LOCAL_FILE_SIGNATURE) {
            throw NoteBackupTransferException("ZIP 备份包损坏：本地文件头无效。")
        }
        val localFlags = readU16(bytes, localOffset + 6)
        val localMethod = readU16(bytes, localOffset + 8)
        val localCrc32 = readU32(bytes, localOffset + 14)
        val localCompressedSize = readU32(bytes, localOffset + 18)
        val localUncompressedSize = readU32(bytes, localOffset + 22)
        val localNameLength = readU16(bytes, localOffset + 26)
        val localExtraLength = readU16(bytes, localOffset + 28)
        val localNameStart = localOffset + 30
        val dataOffset = localNameStart + localNameLength + localExtraLength
        if (
            localFlags != flags || localMethod != method || localNameLength != nameLength ||
            dataOffset > centralOffset ||
            decodeUtf8(bytes.copyOfRange(localNameStart, localNameStart + localNameLength)) != name
        ) {
            throw NoteBackupTransferException("ZIP 备份包损坏：本地文件头与 manifest 目录不一致。")
        }
        val dataEnd = dataOffset.toLong() + compressedSize
        if (dataEnd > centralOffset.toLong()) {
            throw NoteBackupTransferException("ZIP 备份包损坏：manifest 数据范围无效。")
        }
        if (flags and DATA_DESCRIPTOR_FLAG == 0) {
            if (
                localCrc32 != crc32 || localCompressedSize != compressedSize ||
                localUncompressedSize != uncompressedSize || dataEnd != centralOffset.toLong()
            ) {
                throw NoteBackupTransferException("ZIP 备份包损坏：manifest 大小或校验值不匹配。")
            }
        } else {
            val gap = centralOffset.toLong() - dataEnd
            val descriptorOffset = dataEnd.toInt()
            val hasSignature = gap >= 4 && readU32(bytes, descriptorOffset) == DATA_DESCRIPTOR_SIGNATURE
            val descriptorValueOffset = descriptorOffset + if (hasSignature) 4 else 0
            val expectedGap = if (hasSignature) 16L else 12L
            if (
                gap != expectedGap || descriptorValueOffset + 12 > centralOffset ||
                readU32(bytes, descriptorValueOffset) != crc32 ||
                readU32(bytes, descriptorValueOffset + 4) != compressedSize ||
                readU32(bytes, descriptorValueOffset + 8) != uncompressedSize
            ) {
                throw NoteBackupTransferException("ZIP 备份包损坏：manifest data descriptor 无效。")
            }
        }
        return CentralFile(
            name = name,
            crc32 = crc32,
            compressedSize = compressedSize,
            uncompressedSize = uncompressedSize,
            method = method,
            flags = flags,
            localHeaderOffset = localOffset,
            dataOffset = dataOffset,
            centralDirectoryOffset = centralOffset
        )
    }

    private fun readManifestEntry(bytes: ByteArray, centralFile: CentralFile, maxManifestBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(centralFile.uncompressedSize.toInt(), 64 * 1024))
        val crc = CRC32()
        try {
            ZipInputStream(ByteArrayInputStream(bytes), StandardCharsets.UTF_8).use { zip ->
                val entry = zip.nextEntry
                    ?: throw NoteBackupTransferException("ZIP 备份包没有 manifest 条目。")
                if (entry.name != centralFile.name || entry.name != MANIFEST_ENTRY || entry.isDirectory) {
                    validateEntryName(entry.name)
                    throw NoteBackupTransferException("ZIP 备份条目与 manifest 声明不一致。")
                }
                if (entry.method != centralFile.method) {
                    throw NoteBackupTransferException("ZIP 备份包损坏：本地压缩方式与目录不一致。")
                }
                if (entry.size > maxManifestBytes) {
                    throw NoteBackupTransferException("ZIP manifest 超过 ${maxManifestBytes / (1024 * 1024)} MB，暂不支持导入。")
                }
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxManifestBytes) {
                        throw NoteBackupTransferException("ZIP manifest 解压后超过 ${maxManifestBytes / (1024 * 1024)} MB。")
                    }
                    output.write(buffer, 0, count)
                    crc.update(buffer, 0, count)
                }
                zip.closeEntry()
                if (zip.nextEntry != null) {
                    throw NoteBackupTransferException("ZIP 备份包含额外文件；当前版本只支持单个 manifest。")
                }
                if (total.toLong() != centralFile.uncompressedSize || crc.value != centralFile.crc32) {
                    throw NoteBackupTransferException("ZIP manifest 大小或 CRC 校验失败，备份包可能已损坏。")
                }
            }
        } catch (error: NoteBackupTransferException) {
            throw error
        } catch (error: ZipException) {
            throw NoteBackupTransferException("ZIP manifest 解压或 CRC 校验失败，备份包可能已损坏。", error)
        }
        return output.toByteArray()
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
                if (total > maxBytes) {
                    throw NoteBackupTransferException("ZIP 文件超过 ${maxBytes / (1024 * 1024)} MB，暂不支持导入。")
                }
                output.write(buffer, 0, count)
            }
        } catch (error: NoteBackupTransferException) {
            throw error
        } catch (error: IOException) {
            throw NoteBackupTransferException("读取 ZIP 文件失败：${error.message ?: "请检查文件后重试。"}", error)
        }
        return output.toByteArray()
    }

    private fun findEndOfCentralDirectory(bytes: ByteArray): Int? {
        val firstCandidate = (bytes.size - 22 - MAX_ZIP_COMMENT_BYTES).coerceAtLeast(0)
        for (offset in bytes.size - 22 downTo firstCandidate) {
            if (readU32(bytes, offset) != END_OF_CENTRAL_DIRECTORY_SIGNATURE) continue
            val commentLength = readU16(bytes, offset + 20)
            if (offset + 22 + commentLength == bytes.size) return offset
        }
        return null
    }

    private fun validateEntryName(name: String) {
        val normalizedSeparators = name.replace('\\', '/')
        val segments = normalizedSeparators.split('/')
        if (
            name.isBlank() ||
            name.startsWith('/') ||
            name.startsWith('\\') ||
            Regex("^[A-Za-z]:").containsMatchIn(name) ||
            '\u0000' in name ||
            segments.any { it == ".." || it == "." } ||
            name.contains('\\')
        ) {
            throw NoteBackupTransferException("ZIP 包含不安全的文件路径，已拒绝导入。")
        }
    }

    private fun decodeUtf8(bytes: ByteArray): String = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (error: CharacterCodingException) {
        throw NoteBackupTransferException("ZIP manifest 或条目名称不是有效的 UTF-8。", error)
    }

    private fun requireKeys(json: JSONObject, expected: Set<String>, label: String) {
        val actual = json.keys().asSequence().toSet()
        if (actual != expected) {
            throw NoteBackupTransferException("ZIP manifest 的 $label 字段缺失或含有当前版本不支持的字段。")
        }
    }

    private fun JSONObject.requiredString(key: String): String =
        opt(key) as? String ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是字符串。")

    private fun JSONObject.requiredBoolean(key: String): Boolean =
        opt(key) as? Boolean ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是布尔值。")

    private fun JSONObject.requiredLong(key: String): Long {
        val number = opt(key) as? Number
            ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是整数。")
        return number.toString().toLongOrNull()
            ?: throw NoteBackupTransferException("ZIP manifest 的 $key 字段必须是有效的 64 位整数。")
    }

    private fun JSONObject.requiredInt(key: String): Int {
        val value = requiredLong(key)
        if (value !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            throw NoteBackupTransferException("ZIP manifest 的 $key 字段超出有效范围。")
        }
        return value.toInt()
    }

    private fun requiredArrayLong(array: JSONArray, index: Int, field: String): Long {
        val number = array.opt(index) as? Number
            ?: throw NoteBackupTransferException("ZIP manifest 的 $field[$index] 必须是整数。")
        return number.toString().toLongOrNull()
            ?: throw NoteBackupTransferException("ZIP manifest 的 $field[$index] 不是有效的 64 位整数。")
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readU32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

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
    append("。附件模块尚未实现，本次备份不含附件。")
}
