package com.ai.assistance.operit.core.chat.hooks

import java.security.MessageDigest

/** Request-only metadata: never insert the routing identity into model-visible content. */
internal object PromptCacheSession {
    private const val METADATA_KEY = "operit.prompt_cache_session"

    fun attach(history: List<PromptTurn>, chatId: String?): List<PromptTurn> {
        if (history.isEmpty()) return history

        // Hash the persisted chat ID, not prompt content: rebuilding/compacting history must not
        // change the gateway's conversation routing identity. No Provider-level mutable state.
        val key = if (chatId.isNullOrBlank()) {
            null
        } else {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(chatId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            "operit_chat_${digest.take(48)}"
        }
        if (key == null && history.none { METADATA_KEY in it.metadata }) return history

        // History can be reused by an independent request or joined with another history.
        // Remove old routing metadata everywhere so only this request's first turn owns it.
        return history.mapIndexed { index, turn ->
            val metadata = if (index == 0 && key != null) {
                turn.metadata + (METADATA_KEY to key)
            } else {
                turn.metadata - METADATA_KEY
            }
            if (metadata == turn.metadata) turn else turn.copy(metadata = metadata)
        }
    }

    fun key(history: List<PromptTurn>): String? =
        history.firstOrNull()?.metadata?.get(METADATA_KEY) as? String
}
