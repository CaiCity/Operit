package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.core.chat.hooks.PromptCacheSession
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ParameterValueType
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OpenAiPromptCachePolicyTest {
    private val history = PromptCacheSession.attach(
        listOf(PromptTurn(PromptTurnKind.SYSTEM, "rules"), PromptTurn(PromptTurnKind.USER, "question")),
        "chat-a",
    )

    @Test
    fun `both OpenAI protocols and their custom endpoints share stable identity`() {
        for (type in listOf(ApiProviderType.OPENAI, ApiProviderType.OPENAI_GENERIC,
            ApiProviderType.OPENAI_RESPONSES, ApiProviderType.OPENAI_RESPONSES_GENERIC)) {
            val request = JSONObject().put("model", "test-model")
            OpenAiPromptCachePolicy.applyToRequest(request, history, type)
            assertEquals(PromptCacheSession.key(history), request.getString("prompt_cache_key"))

            val converted = OpenAIResponsesPayloadAdapter.toResponsesRequest(request)
            assertEquals(request.getString("prompt_cache_key"), converted.getString("prompt_cache_key"))
        }
    }

    @Test
    fun `explicit cache options remain unchanged`() {
        val request = JSONObject().put("prompt_cache_key", "manual-key")
            .put("prompt_cache_options", JSONObject().put("mode", "explicit"))
        OpenAiPromptCachePolicy.applyToRequest(request, history, ApiProviderType.OPENAI_RESPONSES)
        assertEquals("manual-key", request.getString("prompt_cache_key"))
        assertEquals("explicit", request.getJSONObject("prompt_cache_options").getString("mode"))
    }

    @Test
    fun `disabled cache key prevents automatic injection`() {
        val request = JSONObject()
        val disabled = ModelParameter(
            id = "cache-key", name = "cache-key", apiName = "prompt_cache_key",
            defaultValue = "", currentValue = "manual-key", isEnabled = false, valueType = ParameterValueType.STRING,
        )
        OpenAiPromptCachePolicy.applyToRequest(request, history, ApiProviderType.OPENAI_GENERIC, listOf(disabled))
        assertFalse(request.has("prompt_cache_key"))
    }

    @Test
    fun `requests without chat identity and other providers are not modified`() {
        for (type in ApiProviderType.values().filterNot(OpenAiPromptCachePolicy::supports)) {
            val request = JSONObject()
            OpenAiPromptCachePolicy.applyToRequest(request, history, type)
            assertFalse(type.name, request.has("prompt_cache_key"))
        }
        val request = JSONObject()
        OpenAiPromptCachePolicy.applyToRequest(request, emptyList(), ApiProviderType.OPENAI)
        assertFalse(request.has("prompt_cache_key"))
    }

    @Test
    fun `header uses request key and preserves case insensitive custom header`() {
        val builder = Request.Builder().url("https://example.test/v1/responses")
        OpenAiPromptCachePolicy.applySessionHeader(builder, "body-key")
        assertEquals("body-key", builder.build().header("X-Session-Id"))

        val configured = Request.Builder().url("https://example.test/v1/responses")
            .header("x-session-id", "configured-session")
        OpenAiPromptCachePolicy.applySessionHeader(configured, "body-key")
        assertEquals(listOf("configured-session"), configured.build().headers.values("X-Session-Id"))

        val noKey = Request.Builder().url("https://example.test/v1/responses")
        OpenAiPromptCachePolicy.applySessionHeader(noKey, null)
        assertNull(noKey.build().header("X-Session-Id"))
    }

    @Test
    fun `derived session headers preserve key identity through reversible encoding`() {
        val keys = listOf("会话 key+%\r\n", "%E4%BC%9A", "key", " key ")
        val headers = keys.map { key ->
            val builder = Request.Builder().url("https://example.test/v1/responses")
            OpenAiPromptCachePolicy.applySessionHeader(builder, key)
            val header = builder.build().header("X-Session-Id")!!
            assertEquals(key, java.net.URLDecoder.decode(header, Charsets.UTF_8.name()))
            header
        }
        assertEquals(keys.size, headers.toSet().size)
    }
}
