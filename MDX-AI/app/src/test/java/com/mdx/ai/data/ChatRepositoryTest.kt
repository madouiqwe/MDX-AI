package com.mdx.ai.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChatRepositoryTest {

    private class FakeChatApi : ChatApi {
        var lastRequest: ChatRequest? = null
        var response: ChatResponse = ChatResponse(reply = "ok", actions = emptyList())
        var visionResponse: VisionResponse = VisionResponse(reply = "ok", actions = emptyList())
        var failure: Exception? = null
        override suspend fun sendMessage(request: ChatRequest): ChatResponse {
            lastRequest = request
            failure?.let { throw it }
            return response
        }

        override suspend fun recognizePhoto(request: VisionRequest): VisionResponse {
            failure?.let { throw it }
            return visionResponse
        }
    }

    private class FakeChatMessageDao : ChatMessageDao {
        private val store = mutableListOf<StoredMessage>()
        override fun observeAll(): Flow<List<StoredMessage>> = flowOf(store.toList())
        override suspend fun latest(limit: Int): List<StoredMessage> =
            store.sortedByDescending { it.id }.take(limit)
        override suspend fun insert(message: StoredMessage) {
            store.removeAll { it.id == message.id }
            store += message
        }
        override suspend fun clear() = store.clear()
    }

    private class FakeMemoryDao : MemoryDao {
        private val store = mutableListOf<MemoryFact>()
        private var nextId = 1L
        override fun observeAll(): Flow<List<MemoryFact>> = flowOf(store.toList())
        override suspend fun latest(limit: Int): List<MemoryFact> =
            store.sortedByDescending { it.createdAt }.take(limit)
        override suspend fun add(fact: MemoryFact): Long {
            val id = nextId++
            store += fact.copy(id = id)
            return id
        }
        override suspend fun delete(id: Long) { store.removeAll { it.id == id } }
        override suspend fun clear() = store.clear()
    }

    private val api = FakeChatApi()
    private val messageDao = FakeChatMessageDao()
    private val memoryDao = FakeMemoryDao()
    private val repo = ChatRepository(api, messageDao, memoryDao)

    private fun message(id: Long, role: String = "user", content: String = "نص $id") =
        ChatMessage(id, role, content)

    @Test
    fun `requestAi sends only relevant items and no personal facts without consent`() = runTest {
        repo.addMemory("نسكن في ورقلة")
        val items = listOf(ItemPayload(name = "سكر", quantity = 5.0, unit = "شكاير"))
        val history = listOf(ChatMessageDto("user", "واش ناقصنا؟"))
        repo.requestAi(
            history = listOf(message(1, content = "واش ناقصنا؟")),
            persona = "worker",
            memoryConsent = false,
            relevantItems = items,
            nowIso = "2026-03-10T10:00:00+01:00",
            timezone = "Africa/Algiers"
        )
        val req = api.lastRequest!!
        assertEquals(history, req.messages)
        assertFalse(req.memoryConsent)
        assertTrue(req.memoryFacts.isEmpty())
        assertEquals(items, req.items)
        assertEquals("2026-03-10T10:00:00+01:00", req.now)
        assertEquals("Africa/Algiers", req.timezone)
        assertEquals("worker", req.persona)
    }

    @Test
    fun `requestAi includes personal facts only with consent and caps them at 30`() = runTest {
        repeat(35) { repo.addMemory("معلومة رقم $it") }
        repo.requestAi(
            history = listOf(message(1)),
            persona = "worker",
            memoryConsent = true,
            relevantItems = emptyList(),
            nowIso = "",
            timezone = ""
        )
        val req = api.lastRequest!!
        assertTrue(req.memoryConsent)
        assertEquals(30, req.memoryFacts.size)

        repo.requestAi(
            history = listOf(message(1)),
            persona = "worker",
            memoryConsent = false,
            relevantItems = emptyList(),
            nowIso = "",
            timezone = ""
        )
        assertTrue(api.lastRequest!!.memoryFacts.isEmpty())
    }

    @Test
    fun `requestAi truncates history to the last 24 messages and long content`() = runTest {
        val history = (1L..30L).map { id ->
            message(id, content = if (id == 30L) "x".repeat(5000) else "نص $id")
        }
        repo.requestAi(history, "worker", false, emptyList(), "", "")
        val sent = api.lastRequest!!.messages
        assertEquals(24, sent.size)
        assertEquals("نص 7", sent.first().content)
        assertEquals(4000, sent.last().content.length)
    }

    @Test
    fun `requestAi rejects empty history`() {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repo.requestAi(emptyList(), "worker", false, emptyList(), "", "")
            }
        }
    }

    @Test
    fun `requestAi propagates network failure`() = runTest {
        api.failure = IOException("offline")
        try {
            repo.requestAi(listOf(message(1)), "worker", false, emptyList(), "", "")
            throw AssertionError("expected IOException")
        } catch (e: IOException) {
            assertEquals("offline", e.message)
        }
    }

    @Test
    fun `loadHistory returns the last 80 messages oldest first`() = runTest {
        (1L..90L).forEach { messageDao.insert(StoredMessage(it, if (it % 2 == 0L) "assistant" else "user", "نص $it")) }
        val history = repo.loadHistory()
        assertEquals(80, history.size)
        assertEquals(11L, history.first().id)
        assertEquals(90L, history.last().id)
        assertEquals("نص 90", history.last().content)
        assertEquals("assistant", history.last().role)
    }

    @Test
    fun `save and clear chat does not touch personal memory`() = runTest {
        repo.addMemory("نحب القهوة السادة")
        repo.save(message(10, "user", "خلاص السكر"))
        repo.save(message(11, "assistant", "سجّلت: السكر."))
        assertEquals(listOf("خلاص السكر", "سجّلت: السكر."), repo.loadHistory().map { it.content })

        repo.clear()
        assertTrue(repo.loadHistory().isEmpty())
        assertEquals(1, repo.loadMemory().size)
    }

    @Test
    fun `personal memory validates and deletes facts`() = kotlinx.coroutines.runBlocking {
        assertThrows(IllegalArgumentException::class.java) { kotlinx.coroutines.runBlocking { repo.addMemory(" ") } }
        assertThrows(IllegalArgumentException::class.java) { kotlinx.coroutines.runBlocking { repo.addMemory("x") } }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repo.addMemory("x".repeat(501)) }
        }
        repo.addMemory("  نسكن في ورقلة  ")
        val facts = repo.loadMemory()
        assertEquals(1, facts.size)
        assertEquals("نسكن في ورقلة", facts[0].fact)
        repo.deleteMemory(facts[0].id)
        assertTrue(repo.loadMemory().isEmpty())
        repo.addMemory("معلومة")
        repo.clearMemory()
        assertTrue(repo.loadMemory().isEmpty())
        assertNull(facts.firstOrNull { it.fact.isBlank() })
    }
}
