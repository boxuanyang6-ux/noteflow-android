package com.ayato.notes.transfer

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Locale

internal enum class NoteFileFormat(
    val extension: String,
    val mimeType: String,
    val label: String
) {
    MARKDOWN("md", "text/markdown", "Markdown"),
    TEXT("txt", "text/plain", "TXT"),
    JSON("json", "application/json", "JSON");

    companion object {
        val supportedMimeTypes: Array<String> = arrayOf(
            "text/markdown",
            "text/x-markdown",
            "text/plain",
            "application/json"
        )

        fun fromNameAndMimeType(fileName: String?, mimeType: String?): NoteFileFormat {
            val rawName = fileName?.substringAfterLast('/').orEmpty()
            val extension = rawName
                .substringAfterLast('.', missingDelimiterValue = "")
                .lowercase(Locale.ROOT)
            if (extension.isNotEmpty()) {
                return when (extension) {
                    "md", "markdown" -> MARKDOWN
                    "txt" -> TEXT
                    "json" -> JSON
                    else -> throw NoteTransferException(
                        "不支持“.$extension”文件；请选择 Markdown、TXT 或 JSON。"
                    )
                }
            }

            val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            return when (normalizedMime) {
                "text/markdown", "text/x-markdown" -> MARKDOWN
                "text/plain" -> TEXT
                "application/json", "text/json" -> JSON
                else -> throw NoteTransferException(
                    "无法识别所选文件格式；请选择 Markdown、TXT 或 JSON 文件。"
                )
            }
        }
    }
}

internal data class NoteTransferDocument(
    val title: String,
    val body: String
)

internal class NoteTransferException(
    val userMessage: String,
    cause: Throwable? = null
) : Exception(userMessage, cause)

internal sealed interface NoteImportResult {
    data class Imported(val note: Note) : NoteImportResult
    data class DuplicateSkipped(val existingTitle: String) : NoteImportResult
}

internal object NoteFileTransfer {
    const val MAX_FILE_BYTES = 5 * 1024 * 1024
    private const val JSON_FORMAT_NAME = "noteflow-note"
    private const val JSON_FORMAT_VERSION = 1

    fun suggestedFileName(title: String, format: NoteFileFormat): String {
        val safeBase = title
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .replace(Regex("\\p{Cntrl}+"), " ")
            .trim()
            .trimEnd('.')
            .take(80)
            .ifBlank { "noteflow-note" }
        return "$safeBase.${format.extension}"
    }

    fun encode(document: NoteTransferDocument, format: NoteFileFormat): String {
        return when (format) {
            NoteFileFormat.MARKDOWN -> "# ${document.title}\n\n${document.body}"
            NoteFileFormat.TEXT -> "Title: ${document.title}\n\n${document.body}"
            NoteFileFormat.JSON -> JSONObject()
                .put("format", JSON_FORMAT_NAME)
                .put("version", JSON_FORMAT_VERSION)
                .put("title", document.title)
                .put("body", document.body)
                .toString(2)
        }
    }

    fun parse(
        input: String,
        format: NoteFileFormat,
        fallbackTitle: String
    ): NoteTransferDocument {
        val content = input.removePrefix("\uFEFF")
        val fallback = fallbackTitle.takeIf(String::isNotBlank) ?: "导入笔记"
        val parsed = when (format) {
            NoteFileFormat.MARKDOWN -> parseMarkdown(content, fallback)
            NoteFileFormat.TEXT -> parseText(content, fallback)
            NoteFileFormat.JSON -> parseJson(content, fallback)
        }
        if (parsed.title.isBlank() && parsed.body.isBlank()) {
            throw NoteTransferException("文件没有可导入的标题或正文。")
        }
        return parsed.copy(title = parsed.title.takeIf(String::isNotBlank) ?: fallback)
    }

    fun isDuplicate(first: NoteTransferDocument, second: NoteTransferDocument): Boolean =
        normalizeTitle(first.title) == normalizeTitle(second.title) &&
            normalizeBody(first.body) == normalizeBody(second.body)

    suspend fun importDocument(
        context: Context,
        uri: Uri,
        repository: NotesRepository
    ): NoteImportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = queryDisplayName(resolver, uri)
        val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
        val format = NoteFileFormat.fromNameAndMimeType(fileName, mimeType)
        val text = readUtf8(resolver, uri)
        val rawName = fileName?.substringAfterLast('/').orEmpty()
        val fallbackTitle = rawName
            .substringBeforeLast('.', missingDelimiterValue = rawName)
            .takeIf(String::isNotBlank)
            ?: "导入笔记"
        val document = parse(text, format, fallbackTitle)
        importValidatedDocument(document, repository)
    }

    suspend fun importValidatedDocument(
        document: NoteTransferDocument,
        repository: NotesRepository
    ): NoteImportResult = withContext(Dispatchers.IO) {
        val existingNotes = repository.observeAll().first()
        val deletedNotes = repository.observeDeleted().first()
        val duplicate = (existingNotes + deletedNotes).firstOrNull { existing ->
            isDuplicate(
                NoteTransferDocument(existing.title, existing.body),
                document
            )
        }
        if (duplicate != null) {
            NoteImportResult.DuplicateSkipped(duplicate.title)
        } else {
            try {
                val now = System.currentTimeMillis()
                val imported = repository.upsert(
                    Note(
                        id = null,
                        title = document.title,
                        body = document.body,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                NoteImportResult.Imported(imported)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                throw NoteTransferException(
                    "文件格式正确，但保存到本地笔记失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查本地存储后重试。"}",
                    error
                )
            }
        }
    }

    suspend fun exportDocument(
        context: Context,
        uri: Uri,
        format: NoteFileFormat,
        document: NoteTransferDocument
    ) = withContext(Dispatchers.IO) {
        val content = encode(document, format)
        try {
            val output = context.contentResolver.openOutputStream(uri, "w")
                ?: throw NoteTransferException("无法打开所选保存位置进行写入。")
            output.bufferedWriter(StandardCharsets.UTF_8).use { writer -> writer.write(content) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: NoteTransferException) {
            throw error
        } catch (error: SecurityException) {
            throw NoteTransferException("无法写入所选位置：文件访问权限已失效。", error)
        } catch (error: IOException) {
            throw NoteTransferException(
                "写入文件失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查存储空间和所选位置后重试。"}",
                error
            )
        } catch (error: Exception) {
            throw NoteTransferException("导出失败：${error.message?.takeIf(String::isNotBlank) ?: "请重试。"}", error)
        }
    }

    private fun parseMarkdown(content: String, fallbackTitle: String): NoteTransferDocument {
        val normalized = normalizeLineEndings(content)
        if (normalized.isBlank()) throw NoteTransferException("Markdown 文件内容为空。")
        val firstLine = normalized.substringBefore('\n')
        val heading = Regex("^#{1,6} +(.+)$").matchEntire(firstLine)
        if (heading == null) return NoteTransferDocument(fallbackTitle, normalized)

        val afterHeading = normalized.substringAfter('\n', missingDelimiterValue = "")
        val body = if (afterHeading.startsWith('\n')) afterHeading.substring(1) else afterHeading
        return NoteTransferDocument(heading.groupValues[1], body)
    }

    private fun parseText(content: String, fallbackTitle: String): NoteTransferDocument {
        val normalized = normalizeLineEndings(content)
        if (normalized.isBlank()) throw NoteTransferException("TXT 文件内容为空。")
        val firstLine = normalized.substringBefore('\n')
        if (!firstLine.startsWith("Title: ")) return NoteTransferDocument(fallbackTitle, normalized)
        val afterTitle = normalized.substringAfter('\n', missingDelimiterValue = "")
        if (!afterTitle.startsWith('\n')) return NoteTransferDocument(fallbackTitle, normalized)
        return NoteTransferDocument(firstLine.removePrefix("Title: "), afterTitle.substring(1))
    }

    private fun parseJson(content: String, fallbackTitle: String): NoteTransferDocument {
        val json = try {
            JSONObject(content)
        } catch (error: JSONException) {
            throw NoteTransferException("JSON 格式错误：请检查括号、引号和逗号。", error)
        }
        val format = json.opt("format")
        if (format != null && format != JSONObject.NULL && format != JSON_FORMAT_NAME) {
            throw NoteTransferException("JSON 文件的 format 字段不受支持。")
        }
        if (json.has("version")) {
            val version = json.opt("version") as? Number
            if (version == null || version.toDouble() != JSON_FORMAT_VERSION.toDouble()) {
                throw NoteTransferException("JSON 笔记版本不受支持。")
            }
        }
        val title = json.opt("title") as? String
            ?: throw NoteTransferException("JSON 文件缺少字符串类型的 title 字段。")
        val body = json.opt("body") as? String
            ?: throw NoteTransferException("JSON 文件缺少字符串类型的 body 字段。")
        if (title.isBlank() && body.isBlank()) {
            throw NoteTransferException("JSON 文件的标题和正文都是空内容。")
        }
        return NoteTransferDocument(
            title = title.takeIf(String::isNotBlank) ?: fallbackTitle,
            body = body
        )
    }

    private fun readUtf8(resolver: ContentResolver, uri: Uri): String {
        val bytes = try {
            val input = resolver.openInputStream(uri)
                ?: throw NoteTransferException("无法打开所选文件进行读取。")
            input.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_FILE_BYTES) {
                        throw NoteTransferException("文件超过 5 MB，暂不支持导入。")
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } catch (error: NoteTransferException) {
            throw error
        } catch (error: SecurityException) {
            throw NoteTransferException("无法读取所选文件：文件访问权限已失效。", error)
        } catch (error: IOException) {
            throw NoteTransferException(
                "读取文件失败：${error.message?.takeIf(String::isNotBlank) ?: "请检查文件后重试。"}",
                error
            )
        }

        return try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (error: CharacterCodingException) {
            throw NoteTransferException("文件不是有效的 UTF-8 文本，无法导入。", error)
        }
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        uri.lastPathSegment
    }

    private fun normalizeTitle(value: String): String = value.trim()

    private fun normalizeBody(value: String): String = normalizeLineEndings(value).trimEnd()

    private fun normalizeLineEndings(value: String): String =
        value.replace("\r\n", "\n").replace('\r', '\n')
}
