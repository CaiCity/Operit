package com.ai.assistance.operit.core.chat.hooks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptCacheSessionTest {
    @Test
    fun `same chat keeps identity after history rebuild and compaction`() {
        val original = listOf(PromptTurn(PromptTurnKind.SYSTEM, "rules"), PromptTurn(PromptTurnKind.USER, "first"))
        val compacted = listOf(PromptTurn(PromptTurnKind.SYSTEM, "updated rules"), PromptTurn(PromptTurnKind.SUMMARY, "summary"))
        val first = PromptCacheSession.attach(original, "chat-private-id")
        val rebuilt = PromptCacheSession.attach(compacted, "chat-private-id")

        assertEquals(PromptCacheSession.key(first), PromptCacheSession.key(rebuilt))
        assertEquals(original.toRoleContentPairs(), first.toRoleContentPairs())
        assertTrue(PromptCacheSession.key(first)!!.length <= 64)
        assertFalse(PromptCacheSession.key(first)!!.contains("chat-private-id"))
    }

    @Test
    fun `identical prompts in different chats have independent identities`() {
        val turns = listOf(PromptTurn(PromptTurnKind.USER, "hello", metadata = mapOf("hook" to true)))
        val first = PromptCacheSession.attach(turns, "chat-a")
        val second = PromptCacheSession.attach(first, "chat-b")

        assertNotEquals(PromptCacheSession.key(first), PromptCacheSession.key(second))
        assertEquals(true, second.first().metadata["hook"])
        assertNull(PromptCacheSession.key(turns))
    }

    @Test
    fun `tool continuation and content normalization preserve identity`() {
        val history = PromptCacheSession.attach(listOf(PromptTurn(PromptTurnKind.SYSTEM, "rules")), "chat-a")
        val continued = history + PromptTurn(PromptTurnKind.TOOL_RESULT, "result", toolName = "read_file")
        val normalized = continued.map { it.withContent(it.content.trim()) }

        assertEquals(PromptCacheSession.key(history), PromptCacheSession.key(normalized))
    }

    @Test
    fun `request without chat identity does not invent one`() {
        val history = listOf(PromptTurn(PromptTurnKind.USER, "hello"))
        assertSame(history, PromptCacheSession.attach(history, null))
        assertSame(history, PromptCacheSession.attach(history, " "))
        assertNull(PromptCacheSession.key(emptyList()))
        assertEquals(emptyList<PromptTurn>(), PromptCacheSession.attach(emptyList(), "chat-a"))
    }

    @Test
    fun `independent request removes inherited identity without changing other metadata`() {
        val original = PromptCacheSession.attach(
            listOf(PromptTurn(PromptTurnKind.USER, "hello", metadata = mapOf("hook" to true))),
            "chat-a",
        )
        for (chatId in listOf(null, "", " ")) {
            val independent = PromptCacheSession.attach(original, chatId)
            assertNull(PromptCacheSession.key(independent))
            assertEquals(mapOf("hook" to true), independent.first().metadata)
        }
        assertTrue(PromptCacheSession.key(original) != null)
    }

    @Test
    fun `joined histories carry identity only on the current first turn`() {
        val first = PromptCacheSession.attach(listOf(PromptTurn(PromptTurnKind.SYSTEM, "rules")), "chat-a")
        val second = PromptCacheSession.attach(
            listOf(PromptTurn(PromptTurnKind.USER, "question", metadata = mapOf("hook" to true))),
            "chat-b",
        )
        val joined = PromptCacheSession.attach(first + second, "chat-c")
        assertNotEquals(PromptCacheSession.key(first), PromptCacheSession.key(joined))
        assertNotEquals(PromptCacheSession.key(second), PromptCacheSession.key(joined))
        assertNull(PromptCacheSession.key(joined.drop(1)))
        assertEquals(mapOf("hook" to true), joined[1].metadata)
        assertEquals(2, joined.size)
    }
}
