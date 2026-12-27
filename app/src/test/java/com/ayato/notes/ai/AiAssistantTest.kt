package com.ayato.notes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAssistantTest {
    @Test
    fun providesEveryPrdSummaryAndRewriteOperation() {
        assertEquals(5, AiOperation.entries.count { it.group == AiOperationGroup.SUMMARY })
        assertEquals(6, AiOperation.entries.count { it.group == AiOperationGroup.REWRITE })
        listOf(
            "总结长笔记", "提炼核心观点", "生成重点列表", "生成摘要", "整理结构",
            "优化表达", "调整文字结构", "纠正语句问题", "转换为条目", "精简内容", "扩展内容"
        ).forEach { label -> assertTrue(AiOperation.entries.any { it.label == label }) }
    }

    @Test
    fun promptContainsOnlySelectedOperationAndSuppliedNoteText() {
        val prompt = AiPromptBuilder.build(AiOperation.KEY_POINTS, "我的标题", "正文第一行\n正文第二行")

        assertTrue(prompt.systemMessage.contains("不补造"))
        assertTrue(prompt.userMessage.contains("操作：把笔记整理成简明的重点列表。"))
        assertTrue(prompt.userMessage.contains("笔记标题：我的标题"))
        assertTrue(prompt.userMessage.contains("正文第一行\n正文第二行"))
    }

    @Test
    fun rejectsBlankBodyWithoutCreatingAnAiPrompt() {
        val error = runCatching { AiPromptBuilder.build(AiOperation.ABSTRACT, "Title", " \n") }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertEquals("笔记正文为空，暂时无法执行 AI 操作。", error?.message)
    }

    @Test
    fun providerConfigAcceptsAnyUserSelectedHttpsEndpointAndModel() {
        val config = AiProviderConfig("https://provider.example/v1/chat/completions", "custom-model")

        assertEquals(null, config.validationError())
        assertTrue(config.isConfigured)
    }

    @Test
    fun providerConfigRequiresHttpsModelAndSecretFreeUrl() {
        assertFalse(AiProviderConfig("http://provider.example/chat", "model").isConfigured)
        assertFalse(AiProviderConfig("https://provider.example/chat", "").isConfigured)
        assertFalse(AiProviderConfig("https://user:pass@provider.example/chat", "model").isConfigured)
        assertFalse(AiProviderConfig("https://provider.example/chat?token=secret", "model").isConfigured)
    }

    @Test
    fun genericProviderBuildsChatCompletionsRequestWithUserSuppliedModel() {
        val provider = OpenAiCompatibleProvider()
        val request = provider.buildRequestJson(
            AiProviderConfig("https://custom.example/v1/chat/completions", "local-model-7b"),
            AiPrompt("system instruction", "user note body")
        )
        val json = org.json.JSONObject(request)
        val messages = json.getJSONArray("messages")

        assertEquals("local-model-7b", json.getString("model"))
        assertEquals(false, json.getBoolean("stream"))
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("system instruction", messages.getJSONObject(0).getString("content"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals("user note body", messages.getJSONObject(1).getString("content"))
    }

    @Test
    fun parsesStringAndMultipartTextResponses() {
        val provider = OpenAiCompatibleProvider()
        val stringContent = """{"choices":[{"message":{"content":"  short result  "}}]}"""
        val multipartContent = """{"choices":[{"message":{"content":[{"type":"text","text":"first "},{"type":"image","text":"ignored"},{"type":"text","text":"second"}]}}]}"""

        assertEquals("short result", provider.parseResponse(stringContent))
        assertEquals("first second", provider.parseResponse(multipartContent))
    }

    @Test
    fun rejectsMalformedAndEmptyProviderResponses() {
        val provider = OpenAiCompatibleProvider()
        val malformed = runCatching { provider.parseResponse("not-json") }.exceptionOrNull()
        val empty = runCatching { provider.parseResponse("""{"choices":[{"message":{"content":" "}}]}""") }
            .exceptionOrNull()

        assertTrue(malformed is AiProviderException)
        assertTrue(empty is AiProviderException)
    }
}
