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
        require(clean.length in 2..500) { "يجب أن تكون المعلومة بين حرفين و500 حرف." }
        memoryDao.add(MemoryFact(fact = clean))
    }
    suspend fun deleteMemory(id: Long) = memoryDao.delete(id)
    suspend fun clearMemory() = memoryDao.clear()

    suspend fun reply(history: List<ChatMessage>, persona: String, memoryConsent: Boolean): String {
        require(history.isNotEmpty()) { "لا توجد رسالة لإرسالها" }
        val facts = if (memoryConsent) memoryDao.latest(30).map { it.fact } else emptyList()
        val payload = history.takeLast(40).map { ChatMessageDto(it.role, it.content) }
        return api.sendMessage(ChatRequest(payload, persona, memoryConsent, facts)).reply
            .trim().also { require(it.isNotEmpty()) { "وصل رد فارغ من الخادم" } }
    }

    suspend fun clear() = dao.clear()
}
