package com.ayato.notes.ai

/** Operations are deliberately independent of any model vendor or transport protocol. */
enum class AiOperation(
    val label: String,
    val group: AiOperationGroup,
    val instruction: String
) {
    SUMMARIZE_LONG("总结长笔记", AiOperationGroup.SUMMARY, "为这篇较长笔记写一份结构清楚、保留关键信息的总结。"),
    EXTRACT_CORE_IDEAS("提炼核心观点", AiOperationGroup.SUMMARY, "提炼这篇笔记的核心观点，按重要程度列出。"),
    KEY_POINTS("生成重点列表", AiOperationGroup.SUMMARY, "把笔记整理成简明的重点列表。"),
    ABSTRACT("生成摘要", AiOperationGroup.SUMMARY, "写一段简短摘要，概括笔记主题和结论。"),
    ORGANIZE_STRUCTURE("整理结构", AiOperationGroup.SUMMARY, "在不改变事实的前提下，按主题整理笔记结构。"),
    REFINE_EXPRESSION("优化表达", AiOperationGroup.REWRITE, "优化用词和表达，使文字清楚自然，同时保留原意。"),
    RESTRUCTURE_TEXT("调整文字结构", AiOperationGroup.REWRITE, "调整段落次序和文字结构，使内容更连贯，不改变原意。"),
    CORRECT_SENTENCES("纠正语句问题", AiOperationGroup.REWRITE, "纠正错字、语病和标点问题，尽量保留原有语气与事实。"),
    CONVERT_TO_BULLETS("转换为条目", AiOperationGroup.REWRITE, "把正文转换成层次清楚的条目列表。"),
    SHORTEN("精简内容", AiOperationGroup.REWRITE, "精简重复和冗余表达，保留核心信息。"),
    EXPAND("扩展内容", AiOperationGroup.REWRITE, "在不编造事实的前提下扩展说明；只根据原文已有信息展开。")
}

enum class AiOperationGroup(val label: String) {
    SUMMARY("总结与整理"),
    REWRITE("改写")
}

data class AiPrompt(val systemMessage: String, val userMessage: String)

object AiPromptBuilder {
    fun build(operation: AiOperation, title: String, body: String): AiPrompt {
        require(body.isNotBlank()) { "笔记正文为空，暂时无法执行 AI 操作。" }
        return AiPrompt(
            systemMessage = "你是笔记编辑助手。严格遵守用户所选操作；保留原文事实，不补造人物、日期、数字或结论。只输出可直接预览的结果，不要解释你如何处理。",
            userMessage = buildString {
                appendLine("操作：${operation.instruction}")
                appendLine("笔记标题：${title.ifBlank { "（无标题）" }}")
                appendLine("以下是笔记完整正文：")
                append(body)
            }
        )
    }
}

data class AiProviderConfig(
    val endpoint: String = "",
    val model: String = ""
) {
    fun validationError(): String? {
        val normalizedEndpoint = endpoint.trim()
        val normalizedModel = model.trim()
        if (normalizedEndpoint.isEmpty()) return "请填写 AI 服务的 HTTPS API 地址。"
        if (normalizedEndpoint.length > MAX_ENDPOINT_LENGTH) return "API 地址过长。"
        if (normalizedModel.isEmpty()) return "请填写模型名称。"
        if (normalizedModel.length > MAX_MODEL_LENGTH) return "模型名称过长。"
        val uri = runCatching { java.net.URI(normalizedEndpoint) }.getOrNull()
            ?: return "API 地址格式无效。"
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
            return "为保护传输内容，API 地址必须使用有效的 HTTPS 地址。"
        }
        if (uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return "API 地址不能包含用户名、密码、查询参数或片段。"
        }
        return null
    }

    val isConfigured: Boolean get() = validationError() == null

    companion object {
        const val MAX_ENDPOINT_LENGTH = 2_048
        const val MAX_MODEL_LENGTH = 256
    }
}

interface AiProvider {
    suspend fun generate(config: AiProviderConfig, apiKey: String?, prompt: AiPrompt): String
}

enum class AiAssistantStatus { IDLE, DISCLOSURE_REQUIRED, GENERATING, PREVIEW, FAILED }

data class AiAssistantUiState(
    val status: AiAssistantStatus = AiAssistantStatus.IDLE,
    val operation: AiOperation? = null,
    val sourceTitle: String = "",
    val sourceBody: String = "",
    val result: String = "",
    val error: String? = null,
    val config: AiProviderConfig = AiProviderConfig(),
    val hasSavedApiKey: Boolean = false
)

enum class AiResultPlacement { REPLACE, APPEND }

enum class AiApplyResult { APPLIED, SOURCE_CHANGED, NO_PREVIEW }

interface AiSettingsStore {
    fun loadConfig(): AiProviderConfig
    fun saveConfig(config: AiProviderConfig)
    fun hasApiKey(): Boolean
    fun loadApiKey(): String?
    fun saveApiKey(apiKey: String)
    fun clearApiKey()
}

object EmptyAiSettingsStore : AiSettingsStore {
    override fun loadConfig() = AiProviderConfig()
    override fun saveConfig(config: AiProviderConfig) = Unit
    override fun hasApiKey() = false
    override fun loadApiKey(): String? = null
    override fun saveApiKey(apiKey: String) = Unit
    override fun clearApiKey() = Unit
}
