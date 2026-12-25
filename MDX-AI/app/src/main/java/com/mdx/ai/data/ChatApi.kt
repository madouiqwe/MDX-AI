package com.mdx.ai.data

import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST

/** Local chat message (also stored through [StoredMessage]). */
data class ChatMessage(val id: Long = System.nanoTime(), val role: String, val content: String)

data class ChatMessageDto(val role: String, val content: String)

/** One tracked item, sent to the server so it only sees goods relevant to the request. */
data class ItemPayload(
    val name: String,
    val quantity: Double? = null,
    val unit: String = "",
    val supplier: String? = null,
    val priority: String = "normal",
    val status: String = "ناقص",
    val usualQuantity: Double? = null,
    val usualUnit: String = "",
    val aliases: List<String> = emptyList(),
    val lastBoughtAt: Long? = null,
    val lastNeededAt: Long? = null,
    val shortageCount: Int = 0
)

data class ChatRequest(
    val messages: List<ChatMessageDto>,
    val persona: String = "worker",
    val memoryConsent: Boolean = false,
    val memoryFacts: List<String> = emptyList(),
    val items: List<ItemPayload> = emptyList(),
    val now: String = "",
    val timezone: String = ""
)

data class ApiAction(
    val type: String? = null,
    val name: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val supplier: String? = null,
    val priority: String? = null,
    val status: String? = null,
    val usualQuantity: Double? = null,
    val usualUnit: String? = null,
    val aliases: List<String>? = null,
    val text: String? = null,
    val triggerAt: Long? = null,
    val repeat: String? = null
)

/** What the server/model must return: a short reply plus validated-later actions. */
data class ChatResponse(
    val reply: String? = null,
    val actions: List<ApiAction>? = null
)

/** POST /v1/vision request body: the captured photo (base64), its mime, an optional note, and tracked items for context. */
data class VisionRequest(
    val imageBase64: String,
    val mime: String = "image/jpeg",
    val note: String = "",
    val items: List<ItemPayload> = emptyList(),
    val now: String = "",
    val timezone: String = ""
)

/** POST /v1/vision response body: a short reply, only "add" actions, and an optional reminder text. */
data class VisionResponse(
    val reply: String? = null,
    val actions: List<ApiAction>? = null,
    val reminderText: String? = null
)

interface ChatApi {
    @POST("v1/chat")
    suspend fun sendMessage(@Body request: ChatRequest): ChatResponse

    @POST("v1/vision")
    suspend fun recognizePhoto(@Body request: VisionRequest): VisionResponse

    companion object {
        fun create(retrofit: Retrofit): ChatApi = retrofit.create(ChatApi::class.java)
    }
}
