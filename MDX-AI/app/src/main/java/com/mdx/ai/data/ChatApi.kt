package com.mdx.ai.data

import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST

data class ChatMessage(val id: Long = System.nanoTime(), val role: String, val content: String)
data class ChatMessageDto(val role: String, val content: String)
data class ChatRequest(
    val messages: List<ChatMessageDto>,
    val persona: String,
    val memoryConsent: Boolean,
    val memoryFacts: List<String>
)
data class ChatResponse(val reply: String)

interface ChatApi {
    @POST("v1/chat")
    suspend fun sendMessage(@Body request: ChatRequest): ChatResponse
    companion object {
        fun create(retrofit: Retrofit): ChatApi = retrofit.create(ChatApi::class.java)
    }
}
