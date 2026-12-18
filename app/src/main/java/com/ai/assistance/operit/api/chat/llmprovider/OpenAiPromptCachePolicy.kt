package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.core.chat.hooks.PromptCacheSession
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import java.net.URLEncoder
import okhttp3.Request
import org.json.JSONObject

internal object OpenAiPromptCachePolicy {
    fun supports(providerType: ApiProviderType): Boolean =
        when (providerType) {
            ApiProviderType.OPENAI,
            ApiProviderType.OPENAI_GENERIC,
            ApiProviderType.OPENAI_RESPONSES,
            ApiProviderType.OPENAI_RESPONSES_GENERIC -> true
            else -> false
        }

    fun applyToRequest(
        request: JSONObject,
        history: List<PromptTurn>,
        providerType: ApiProviderType,
        modelParameters: List<ModelParameter<*>> = emptyList(),
    ) {
        if (!supports(providerType) || request.has("prompt_cache_key")) return
        // Explicitly disabling this parameter must also disable automatic injection.
        // Generic endpoints may implement the protocol without this optional field.
        if (modelParameters.any { it.apiName == "prompt_cache_key" && !it.isEnabled }) return
        val sessionKey = PromptCacheSession.key(history) ?: return
        request.put("prompt_cache_key", sessionKey)
    }

    fun applySessionHeader(builder: Request.Builder, promptCacheKey: String?) {
        if (promptCacheKey.isNullOrBlank()) return
        // Use the actual serialized request's key; a configured header is authoritative.
        // OkHttp's header lookup is case-insensitive, preventing duplicate session identities.
        if (builder.build().header("X-Session-Id") == null) {
            builder.header("X-Session-Id", sessionHeaderValue(promptCacheKey))
        }
    }

    // JSON keys may contain Unicode or control characters that HTTP headers reject.
    // Encode every derived header deterministically while preserving the configured JSON key.
    fun sessionHeaderValue(promptCacheKey: String): String =
        URLEncoder.encode(promptCacheKey, Charsets.UTF_8.name())
}
