package com.mdx.server

import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.routing.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.http.*
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class Message(val role: String, val content: String)
@Serializable data class ChatRequest(
    val messages: List<Message>,
    val persona: String = "comprehensive",
    val memoryConsent: Boolean = false,
    val memoryFacts: List<String> = emptyList()
)
@Serializable data class ChatResponse(val reply: String)
@Serializable data class ProviderRequest(val model: String, val messages: List<Message>)
@Serializable data class ProviderChoice(val message: Message)
@Serializable data class ProviderResult(val choices: List<ProviderChoice>)

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0") { mdxModule() }.start(wait = true)
}

fun Application.mdxModule() {
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; isLenient = true }) }
    val apiKey = System.getenv("AI_API_KEY")
    val baseUrl = (System.getenv("AI_BASE_URL") ?: "https://api.openai.com/v1").trimEnd('/')
    val model = System.getenv("AI_MODEL") ?: "gpt-4o-mini"
    val client = HttpClient(CIO) { install(io.ktor.client.plugins.contentnegotiation.ContentNegotiation) { json() } }

    routing {
        get("/health") { call.respond(mapOf("status" to "ok", "service" to "mdx-v3")) }
        post("/v1/chat") {
            if (apiKey.isNullOrBlank()) {
                call.respond(HttpStatusCode.ServiceUnavailable, mapOf("error" to "AI provider is not configured")); return@post
            }
            val request = call.receive<ChatRequest>()
            if (request.messages.isEmpty() || request.messages.size > 40 ||
                request.messages.any { it.content.length > 12000 || it.role !in setOf("user", "assistant") } ||
                request.memoryFacts.size > 30 || request.memoryFacts.any { it.length > 500 }) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid conversation payload")); return@post
            }
            val personaInstruction = "كن مساعداً شخصياً شاملاً: ساعد في التعلم والتخطيط والكتابة والتنظيم والبحث والبرمجة، واسأل للتوضيح عند الحاجة. " +
                "تحدث طبيعياً وبوضوح، ولا تدّع أنك إنسان أو تملك مشاعر أو تجارب شخصية."
            val approvedFacts = if (request.memoryConsent) request.memoryFacts else emptyList()
            val memoryInstruction = if (approvedFacts.isNotEmpty())
                "يمكنك استخدام الحقائق التالية التي أضافها المستخدم بنفسه ووافق على استخدامها لتخصيص الردود: " +
                    approvedFacts.joinToString("؛ ") + ". لا تستنتج حقائق شخصية جديدة ولا تكشفها إلا عند صلتها بطلب المستخدم."
            else
                "لا توجد ذاكرة شخصية مصرح باستخدامها. لا تدّع تذكر معلومات شخصية سابقة."
            try {
                val messages = listOf(Message("system", "$personaInstruction $memoryInstruction أجب بلغة المستخدم مع احترام الخصوصية والسلامة.")) + request.messages
                val response = client.post("$baseUrl/chat/completions") {
                    contentType(ContentType.Application.Json)
                    header(HttpHeaders.Authorization, "Bearer $apiKey")
                    setBody(ProviderRequest(model, messages))
                }
                if (!response.status.isSuccess()) {
                    call.respond(HttpStatusCode.BadGateway, mapOf("error" to "AI provider request failed")); return@post
                }
                val result = Json { ignoreUnknownKeys = true }.decodeFromString<ProviderResult>(response.bodyAsText())
                val answer = result.choices.firstOrNull()?.message?.content
                if (answer.isNullOrBlank()) call.respond(HttpStatusCode.BadGateway, mapOf("error" to "AI provider returned an empty response"))
                else call.respond(ChatResponse(answer))
            } catch (_: Exception) {
                call.respond(HttpStatusCode.BadGateway, mapOf("error" to "Unable to reach AI provider"))
            }
        }
    }
}
