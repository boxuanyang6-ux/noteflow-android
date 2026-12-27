package com.ayato.notes.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Generic Chat Completions-compatible transport; the endpoint and model are user supplied. */
class OpenAiCompatibleProvider : AiProvider {
    override suspend fun generate(config: AiProviderConfig, apiKey: String?, prompt: AiPrompt): String {
        config.validationError()?.let { throw AiProviderException(it) }
        return withContext(Dispatchers.IO) {
            val connection = (URL(config.endpoint.trim()).openConnection() as? HttpsURLConnection)
                ?: throw AiProviderException("AI 服务地址不是 HTTPS。")
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "application/json")
                apiKey?.trim()?.takeIf(String::isNotEmpty)?.let {
                    connection.setRequestProperty("Authorization", "Bearer $it")
                }
                connection.outputStream.use { output ->
                    output.write(buildRequestJson(config, prompt).toByteArray(Charsets.UTF_8))
                }

                val statusCode = connection.responseCode
                val responseStream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                val responseBody = responseStream?.use { readLimited(it, MAX_RESPONSE_BYTES) }.orEmpty()
                if (statusCode !in 200..299) {
                    throw AiProviderException(serviceError(statusCode, responseBody))
                }
                parseResponse(responseBody)
            } catch (error: AiProviderException) {
                throw error
            } catch (error: Exception) {
                throw AiProviderException(
                    error.message?.takeIf(String::isNotBlank)?.let { "连接 AI 服务失败：$it" }
                        ?: "连接 AI 服务失败，请检查网络和服务地址。",
                    error
                )
            } finally {
                connection.disconnect()
            }
        }
    }

    internal fun buildRequestJson(config: AiProviderConfig, prompt: AiPrompt): String = JSONObject()
        .put("model", config.model.trim())
        .put("stream", false)
        .put("temperature", 0.3)
        .put(
            "messages",
            JSONArray()
                .put(JSONObject().put("role", "system").put("content", prompt.systemMessage))
                .put(JSONObject().put("role", "user").put("content", prompt.userMessage))
        )
        .toString()

    internal fun parseResponse(responseBody: String): String {
        if (responseBody.isBlank()) throw AiProviderException("AI 服务返回了空响应。")
        try {
            val root = JSONObject(responseBody)
            val choices = root.optJSONArray("choices")
                ?: throw AiProviderException("AI 服务响应缺少 choices 字段。")
            if (choices.length() == 0) throw AiProviderException("AI 服务没有生成结果，请重试。")
            val message = choices.optJSONObject(0)?.optJSONObject("message")
                ?: throw AiProviderException("AI 服务响应缺少生成内容。")
            val content = message.opt("content")
            val result = when (content) {
                is String -> content
                is JSONArray -> buildString {
                    for (index in 0 until content.length()) {
                        val part = content.optJSONObject(index) ?: continue
                        if (part.optString("type") == "text") append(part.optString("text"))
                    }
                }
                null -> ""
                else -> ""
            }.trim()
            if (result.isEmpty()) throw AiProviderException("AI 服务返回了空结果。")
            return result
        } catch (error: AiProviderException) {
            throw error
        } catch (error: Exception) {
            throw AiProviderException("无法识别 AI 服务响应格式。", error)
        }
    }

    private fun serviceError(statusCode: Int, responseBody: String): String {
        val providerMessage = runCatching {
            JSONObject(responseBody).optJSONObject("error")?.optString("message")
                ?.takeIf(String::isNotBlank)
        }.getOrNull()
        val detail = providerMessage?.take(240)
        return if (detail == null) "AI 服务返回 HTTP $statusCode。"
        else "AI 服务返回 HTTP $statusCode：$detail"
    }

    private fun readLimited(input: InputStream, maximumBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maximumBytes) throw AiProviderException("AI 服务响应过大，已停止读取。")
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 45_000
        const val MAX_RESPONSE_BYTES = 512 * 1024
        const val BUFFER_SIZE = 4 * 1024
    }
}

class AiProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)
