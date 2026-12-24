package com.mdx.ai.data

class ChatRepository(
    private val api: ChatApi,
    private val dao: ChatMessageDao,
    private val memoryDao: MemoryDao
) {
    suspend fun loadHistory(): List<ChatMessage> =
        dao.latest(80).reversed().map { ChatMessage(it.id, it.role, it.content) }

    suspend fun save(message: ChatMessage) {
        dao.insert(StoredMessage(message.id, message.role, message.content))
    }

    suspend fun loadMemory(): List<MemoryFact> = memoryDao.latest(100)

    suspend fun addMemory(fact: String) {
        val clean = fact.trim()
        require(clean.length in 2..500) { "الذاكرة خاصها جملة بين 2 و500 حرف." }
        memoryDao.add(MemoryFact(fact = clean))
    }

    suspend fun deleteMemory(id: Long) = memoryDao.delete(id)
    suspend fun clearMemory() = memoryDao.clear()

    /**
     * Sends the conversation to the AI server. Only [relevantItems] are attached (never the whole log).
     * Personal facts go only when [memoryConsent] is true. The server keeps the API key.
     */
    suspend fun requestAi(
        history: List<ChatMessage>,
        persona: String,
        memoryConsent: Boolean,
        relevantItems: List<ItemPayload>,
        nowIso: String,
        timezone: String
    ): ChatResponse {
        require(history.isNotEmpty()) { "ما كاينش سؤال." }
        val facts = if (memoryConsent) memoryDao.latest(30).map { it.fact } else emptyList()
        val payload = history.takeLast(24).map {
            ChatMessageDto(it.role, it.content.take(4000))
        }
        return api.sendMessage(
            ChatRequest(
                messages = payload,
                persona = persona,
                memoryConsent = memoryConsent,
                memoryFacts = facts,
                items = relevantItems.take(30),
                now = nowIso,
                timezone = timezone
            )
        )
    }

    suspend fun clear() = dao.clear()
}
