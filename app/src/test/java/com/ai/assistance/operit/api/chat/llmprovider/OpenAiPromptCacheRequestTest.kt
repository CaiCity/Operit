package com.ai.assistance.operit.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.core.chat.hooks.PromptCacheSession
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ParameterValueType
import com.ai.assistance.operit.data.model.ToolPrompt
import com.ai.assistance.operit.data.stats.ProviderUsageSnapshot
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock

class OpenAiPromptCacheRequestTest {
    private var systemLog = true
    private var fileLog = true
    private val context = mock<Context>()
    private val supportedTypes = listOf(
        ApiProviderType.OPENAI, ApiProviderType.OPENAI_GENERIC,
        ApiProviderType.OPENAI_RESPONSES, ApiProviderType.OPENAI_RESPONSES_GENERIC,
    )
    private val baseHistory = listOf(
        PromptTurn(PromptTurnKind.SYSTEM, "fixed rules"),
        PromptTurn(PromptTurnKind.USER, "question"),
    )

    @Before
    fun disableAndroidLogging() {
        systemLog = AppLogger.enableSystemLog
        fileLog = AppLogger.enableFileLogging
        AppLogger.enableSystemLog = false
        AppLogger.enableFileLogging = false
    }

    @After
    fun restoreAndroidLogging() {
        AppLogger.enableSystemLog = systemLog
        AppLogger.enableFileLogging = fileLog
    }

    @Test
    fun `serialized requests keep chat identity across turns and protocol conversion`() = runBlocking {
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            val provider = provider(type, captured)
            val first = PromptCacheSession.attach(baseHistory, "chat-a")
            send(provider, first)
            send(provider, first + PromptTurn(PromptTurnKind.ASSISTANT, "answer") + PromptTurn(PromptTurnKind.USER, "next"))
            send(provider, PromptCacheSession.attach(baseHistory, "chat-b"))

            val bodies = captured.map(::jsonBody)
            assertEquals(bodies[0].getString("prompt_cache_key"), bodies[1].getString("prompt_cache_key"))
            assertNotEquals(bodies[0].getString("prompt_cache_key"), bodies[2].getString("prompt_cache_key"))
            captured.forEachIndexed { index, request ->
                assertEquals(bodies[index].getString("prompt_cache_key"), request.header("X-Session-Id"))
            }
            if (type == ApiProviderType.OPENAI_RESPONSES || type == ApiProviderType.OPENAI_RESPONSES_GENERIC) {
                assertFalse(bodies[0].has("messages"))
                assertEquals("developer", bodies[0].getJSONArray("input").getJSONObject(0).getString("role"))
            }
            assertEquals(1024L, provider.cachedInputTokenCount)
            assertEquals(1200L, provider.inputTokenCount)
        }
    }

    @Test
    fun `final body and custom header retain explicit configuration`() = runBlocking {
        val captured = mutableListOf<Request>()
        val provider = provider(ApiProviderType.OPENAI_RESPONSES_GENERIC, captured, mapOf("x-session-id" to "configured-session"))
        val parameter = ModelParameter(
            id = "cache-key", name = "cache-key", apiName = "prompt_cache_key",
            defaultValue = "", currentValue = "manual-key", isEnabled = true, valueType = ParameterValueType.STRING,
        )
        send(provider, PromptCacheSession.attach(baseHistory, "chat-a"), listOf(parameter))
        assertEquals("manual-key", jsonBody(captured.single()).getString("prompt_cache_key"))
        assertEquals(listOf("configured-session"), captured.single().headers.values("X-Session-Id"))
    }

    @Test
    fun `custom cache key is encoded for automatic header without changing JSON`() = runBlocking {
        val cacheKey = "会话 key+%\r\n"
        val parameter = ModelParameter(
            id = "cache-key", name = "cache-key", apiName = "prompt_cache_key",
            defaultValue = "", currentValue = cacheKey, isEnabled = true, valueType = ParameterValueType.STRING,
        )
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            send(provider(type, captured), PromptCacheSession.attach(baseHistory, "chat-a"), listOf(parameter))
            assertEquals(cacheKey, jsonBody(captured.single()).getString("prompt_cache_key"))
            assertEquals("%E4%BC%9A%E8%AF%9D+key%2B%25%0D%0A", captured.single().header("X-Session-Id"))
        }
    }

    @Test
    fun `stream requests include usage and consume reported cache tokens`() = runBlocking {
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            val provider = provider(type, captured)
            val usage = send(provider, PromptCacheSession.attach(baseHistory, "chat-a"), stream = true).single()
            val body = jsonBody(captured.single())
            if (type == ApiProviderType.OPENAI || type == ApiProviderType.OPENAI_GENERIC) {
                assertEquals(true, body.getJSONObject("stream_options").getBoolean("include_usage"))
            } else {
                assertFalse(body.has("stream_options"))
                assertFalse(body.has("messages"))
            }
            assertEquals(body.getString("prompt_cache_key"), captured.single().header("X-Session-Id"))
            assertEquals(1200L, usage.totalInputTokens)
            assertEquals(1024L, usage.cachedInputTokens)
            assertEquals(176L, usage.uncachedInputTokens)
            assertEquals(1L, usage.outputTokens)
            assertEquals(1024L, provider.cachedInputTokenCount)
        }
    }

    @Test
    fun `disabled optional fields are absent from final requests`() = runBlocking {
        val parameters = listOf(
            ModelParameter(
                id = "cache-key", name = "cache-key", apiName = "prompt_cache_key",
                defaultValue = "", currentValue = "unused", isEnabled = false, valueType = ParameterValueType.STRING,
            ),
            ModelParameter(
                id = "stream-options", name = "stream-options", apiName = "stream_options",
                defaultValue = "{}", currentValue = "{}", isEnabled = false, valueType = ParameterValueType.OBJECT,
            ),
        )
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            send(provider(type, captured), PromptCacheSession.attach(baseHistory, "chat-a"), parameters, stream = true)
            val body = jsonBody(captured.single())
            assertFalse(body.has("prompt_cache_key"))
            assertFalse(body.has("stream_options"))
            assertNull(captured.single().header("X-Session-Id"))
        }
    }

    @Test
    fun `independent requests and unsupported providers do not inherit routing`() = runBlocking {
        val inherited = PromptCacheSession.attach(baseHistory, "chat-a")
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            val provider = provider(type, captured)
            send(provider, baseHistory)
            send(provider, PromptCacheSession.attach(inherited, null))
            captured.forEach { request ->
                assertFalse(jsonBody(request).has("prompt_cache_key"))
                assertNull(request.header("X-Session-Id"))
            }
        }
        for (type in listOf(ApiProviderType.OPENAI_LOCAL, ApiProviderType.DEEPSEEK, ApiProviderType.OPENAI_CODEX)) {
            val captured = mutableListOf<Request>()
            val provider = provider(type, captured)
            send(provider, inherited)
            assertFalse(jsonBody(captured.single()).has("prompt_cache_key"))
            assertNull(captured.single().header("X-Session-Id"))
            val tools = provider.buildToolDefinitions(listOf(ToolPrompt("z_tool", "z"), ToolPrompt("a_tool", "a")))
            assertEquals("z_tool", tools.getJSONObject(0).getJSONObject("function").getString("name"))
        }
    }

    @Test
    fun `session header follows cache key rewritten by final thinking configuration`() = runBlocking {
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            val provider = provider(
                type, captured,
                thinkingConfigurations = """[{"control":"toggle","disabledActions":[{"path":"prompt_cache_key","value":"final-key","overwrite":true}]}]""",
            )
            send(provider, PromptCacheSession.attach(baseHistory, "chat-a"))
            assertEquals("final-key", jsonBody(captured.single()).getString("prompt_cache_key"))
            assertEquals("final-key", captured.single().header("X-Session-Id"))
        }
    }

    @Test
    fun `missing cache breakdown remains unknown in reported usage`() = runBlocking {
        for (type in supportedTypes) {
            val provider = provider(type, mutableListOf(), includeCacheDetails = false)
            for (stream in listOf(false, true)) {
                val usage = send(provider, baseHistory, stream = stream).single()
                assertEquals(1200L, usage.totalInputTokens)
                assertNull(usage.cachedInputTokens)
                assertNull(usage.uncachedInputTokens)
            }
        }
    }

    @Test
    fun `reordered tool discovery keeps the same serialized definitions`() {
        val provider = provider(ApiProviderType.OPENAI_GENERIC, mutableListOf())
        val tools = listOf(ToolPrompt("z_tool", "z"), ToolPrompt("a_tool", "a"))
        assertEquals(provider.buildToolDefinitions(tools).toString(), provider.buildToolDefinitions(tools.reversed()).toString())
    }

    @Test
    fun `tool continuation keeps session identity and call result pairing`() = runBlocking {
        val tools = listOf(ToolPrompt("z_tool", "z"), ToolPrompt("a_tool", "a"))
        for (type in supportedTypes) {
            val captured = mutableListOf<Request>()
            val provider = provider(type, captured, enableToolCall = true)
            val history = PromptCacheSession.attach(baseHistory, "chat-a")
            send(provider, history, tools = tools)
            val continued = history + listOf(
                PromptTurn(PromptTurnKind.ASSISTANT, "<tool name=\"a_tool\"></tool>"),
                PromptTurn(PromptTurnKind.TOOL_RESULT, "<tool_result name=\"a_tool\" status=\"success\"><content>done</content></tool_result>"),
            )
            send(provider, continued, tools = tools.reversed())
            val first = jsonBody(captured[0])
            val second = jsonBody(captured[1])
            assertEquals(first.getString("prompt_cache_key"), second.getString("prompt_cache_key"))
            assertEquals(first.getJSONArray("tools").toString(), second.getJSONArray("tools").toString())
            assertEquals(first.getString("prompt_cache_key"), captured[1].header("X-Session-Id"))
            if (type == ApiProviderType.OPENAI || type == ApiProviderType.OPENAI_GENERIC) {
                val messages = second.getJSONArray("messages")
                val call = messages.getJSONObject(2).getJSONArray("tool_calls").getJSONObject(0)
                assertEquals("a_tool", call.getJSONObject("function").getString("name"))
                assertEquals(call.getString("id"), messages.getJSONObject(3).getString("tool_call_id"))
            } else {
                val input = second.getJSONArray("input")
                assertEquals("function_call", input.getJSONObject(2).getString("type"))
                assertEquals("function_call_output", input.getJSONObject(3).getString("type"))
                assertEquals(input.getJSONObject(2).getString("call_id"), input.getJSONObject(3).getString("call_id"))
            }
        }
    }

    private suspend fun send(
        provider: OpenAIProvider, history: List<PromptTurn>,
        parameters: List<ModelParameter<*>> = emptyList(), stream: Boolean = false,
        tools: List<ToolPrompt>? = null,
    ): List<ProviderUsageSnapshot> {
        val usage = mutableListOf<ProviderUsageSnapshot>()
        provider.sendMessage(
            context = context, chatHistory = history, modelParameters = parameters,
            stream = stream, enableRetry = false, recordTokenUsage = false,
            availableTools = tools,
            onUsageReported = { snapshot, _ -> usage.add(snapshot) },
        ).collect { }
        return usage
    }

    private fun jsonBody(request: Request): JSONObject {
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        return JSONObject(buffer.readUtf8())
    }

    private fun provider(
        type: ApiProviderType, captured: MutableList<Request>, headers: Map<String, String> = emptyMap(),
        thinkingConfigurations: String = "", includeCacheDetails: Boolean = true,
        enableToolCall: Boolean = false,
    ): OpenAIProvider {
        val responses = type == ApiProviderType.OPENAI_RESPONSES || type == ApiProviderType.OPENAI_RESPONSES_GENERIC
        val usage = JSONObject().apply {
            put(if (responses) "input_tokens" else "prompt_tokens", 1200)
            put(if (responses) "output_tokens" else "completion_tokens", 1)
            if (includeCacheDetails) {
                put(if (responses) "input_tokens_details" else "prompt_tokens_details", JSONObject().put("cached_tokens", 1024))
            }
        }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            captured.add(request)
            val streaming = jsonBody(request).getBoolean("stream")
            val content = when {
                streaming && responses -> "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\n\n" +
                    "data: {\"type\":\"response.completed\",\"response\":{\"id\":\"resp_test\",\"output\":[],\"usage\":$usage}}\n\n"
                streaming -> "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}\n\n" +
                    "data: {\"choices\":[],\"usage\":$usage}\n\n" +
                    "data: [DONE]\n\n"
                responses -> """{"output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"ok"}]}],"usage":$usage}"""
                else -> """{"choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],"usage":$usage}"""
            }
            val contentType = if (streaming) "text/event-stream" else "application/json"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(content.toResponseBody(contentType.toMediaType())).build()
        }.build()
        return if (responses) OpenAIResponsesProvider(
            responsesApiEndpoint = "https://example.test/v1/responses", apiKeyProvider = SingleApiKeyProvider("test"),
            modelName = "gpt-4.1", client = client, customHeaders = headers, responsesProviderType = type,
            thinkingConfigurations = thinkingConfigurations,
            enableToolCall = enableToolCall,
        ) else OpenAIProvider(
            apiEndpoint = "https://example.test/v1/chat/completions", apiKeyProvider = SingleApiKeyProvider("test"),
            modelName = "gpt-4.1", client = client, customHeaders = headers, providerType = type,
            includeUsageInStream = type == ApiProviderType.OPENAI || type == ApiProviderType.OPENAI_GENERIC,
            thinkingConfigurations = thinkingConfigurations,
            enableToolCall = enableToolCall,
        )
    }
}
