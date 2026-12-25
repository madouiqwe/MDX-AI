package com.mdx.server

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One chat message exchanged with the app (same shape as the Android client). */
@Serializable
data class Message(val role: String, val content: String)

/** Relevant tracked item sent by the app. Unrelated items are never sent. */
@Serializable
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

/** POST /v1/chat request body. */
@Serializable
data class ChatRequest(
    val messages: List<Message>,
    val persona: String = "worker",
    val memoryConsent: Boolean = false,
    val memoryFacts: List<String> = emptyList(),
    val items: List<ItemPayload> = emptyList(),
    val now: String = "",
    val timezone: String = ""
)

/** POST /v1/vision request body: the captured photo (base64), its mime, an optional note, and tracked items for context. */
@Serializable
data class VisionRequest(
    val imageBase64: String,
    val mime: String = "image/jpeg",
    val note: String = "",
    val items: List<ItemPayload> = emptyList(),
    val now: String = "",
    val timezone: String = ""
)

/**
 * Action returned to the app. The app validates and executes every action locally,
 * so the server never claims an operation that the phone did not really apply.
 */
@Serializable
data class ApiAction(
    val type: String,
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

/** POST /v1/chat response body: a short reply plus validated actions. */
@Serializable
data class ChatResponse(val reply: String, val actions: List<ApiAction> = emptyList())

/** POST /v1/vision response body: a short reply, only "add" actions, and an optional reminder text. */
@Serializable
data class VisionResponse(
    val reply: String,
    val actions: List<ApiAction> = emptyList(),
    val reminderText: String? = null
)

@Serializable
data class ApiError(val error: String)

@Serializable
data class Health(val status: String, val service: String)

// ------------------------------------------------------- OpenAI-compatible DTOs

@Serializable
data class ProviderRequest(
    val model: String,
    val messages: List<Message>,
    val temperature: Double = 0.2,
    val max_tokens: Int = 800,
    val response_format: ResponseFormat? = null
)

@Serializable
data class ResponseFormat(val type: String)

@Serializable
data class ProviderMessage(val role: String? = null, val content: String? = null)

@Serializable
data class ProviderChoice(val message: ProviderMessage? = null)

@Serializable
data class ProviderResult(val choices: List<ProviderChoice> = emptyList())

// ------------------------------------------------------- Vision (image input) DTOs

/** One message of a vision request: content parts may include a text part and/or an image part. */
@Serializable
data class VisionMessage(
    val role: String = "user",
    val content: List<VisionContentPart> = emptyList()
)

/** A single content part: "text" or "image_url". */
@Serializable
data class VisionContentPart(
    val type: String,
    val text: String? = null,
    @SerialName("image_url") val imageUrl: ImageUrl? = null
)

/** OpenAI image_url reference: the url can be a data URL (see VisionContentPart). */
@Serializable
data class ImageUrl(val url: String)

/** The provider request for vision: messages carry text and/or image content parts. */
@Serializable
data class VisionProviderRequest(
    val model: String,
    val messages: List<VisionMessage>,
    val temperature: Double = 0.2,
    val max_tokens: Int = 800
)
