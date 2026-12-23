package com.mdx.ai.ui

import com.mdx.ai.data.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ChatRepositoryTest {
    @Test fun sendsConversationWithoutMemoryWhenConsentIsOff() = runBlocking {
        val api = FakeApi()
        val repository = ChatRepository(api, FakeMessageDao(), FakeMemoryDao())
        val answer = repository.reply(
            listOf(ChatMessage(role = "user", content = "مرحباً")),
            persona = "comprehensive",
            memoryConsent = false
        )
        assertEquals("أهلاً بك!", answer)
        assertFalse(api.lastRequest!!.memoryConsent)
        assertEquals(emptyList<String>(), api.lastRequest!!.memoryFacts)
    }

    @Test fun rejectsEmptyHistory() = runBlocking {
        val repository = ChatRepository(FakeApi(), FakeMessageDao(), FakeMemoryDao())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.reply(emptyList(), "comprehensive", false) }
        }
    }

    private class FakeApi : ChatApi {
        var lastRequest: ChatRequest? = null
        override suspend fun sendMessage(request: ChatRequest): ChatResponse {
            lastRequest = request
            assertEquals("مرحباً", request.messages.single().content)
            return ChatResponse("أهلاً بك!")
        }
    }

    private class FakeMessageDao : ChatMessageDao {
        private val rows = mutableListOf<StoredMessage>()
        override fun observeAll(): Flow<List<StoredMessage>> = flowOf(rows)
        override suspend fun latest(limit: Int): List<StoredMessage> = rows.sortedByDescending { it.id }.take(limit)
        override suspend fun insert(message: StoredMessage) { rows.removeAll { it.id == message.id }; rows.add(message) }
        override suspend fun clear() { rows.clear() }
    }

    private class FakeMemoryDao : MemoryDao {
        private val rows = mutableListOf<MemoryFact>()
        override fun observeAll(): Flow<List<MemoryFact>> = flowOf(rows)
        override suspend fun latest(limit: Int): List<MemoryFact> = rows.take(limit)
        override suspend fun add(fact: MemoryFact): Long { rows.add(fact.copy(id = rows.size + 1L)); return rows.size.toLong() }
        override suspend fun delete(id: Long) { rows.removeAll { it.id == id } }
        override suspend fun clear() { rows.clear() }
    }
}
