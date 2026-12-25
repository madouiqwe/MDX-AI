package com.mdx.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProviderTest {

    private fun client(engine: MockEngine): HttpClient = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false })
        }
    }

    private fun okEngine(content: String, captured: MutableList<HttpRequestData> = mutableListOf()): MockEngine =
        MockEngine { request ->
            captured += request
            respond(
                content = """{"choices":[{"message":{"role":"assistant","content":${Json.encodeToString(content)}}}]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

    @Test
    fun `calls chat completions endpoint with bearer key and returns raw content`() {
        val captured = mutableListOf<HttpRequestData>()
        val engine = okEngine("{\"reply\":\"سلام\",\"actions\":[]}", captured)
        val provider = OpenAiCompatibleProvider(
            apiKey = "secret-key",
            baseUrl = "https://api.example.com/v1/",
            model = "unit-model",
            client = client(engine)
        )
        val result = runBlocking { provider.complete(listOf(Message("user", "سلام"))) }
        assertEquals("{\"reply\":\"سلام\",\"actions\":[]}", result)

        val request = captured.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://api.example.com/v1/chat/completions", request.url.toString())
        assertEquals("Bearer secret-key", request.headers[HttpHeaders.Authorization])
        assertTrue(request.body.contentType.toString().contains("application/json"))
    }

    @Test
    fun `provider request encoding includes json mode and omits nulls`() {
        val json = Json { encodeDefaults = false; explicitNulls = false }
        val withFormat = json.encodeToString(
            ProviderRequest(model = "m", messages = listOf(Message("user", "x")), response_format = ResponseFormat("json_object"))
        )
        assertTrue(withFormat.contains("\"model\":\"m\""))
        assertTrue(withFormat.contains("\"response_format\":{\"type\":\"json_object\"}"))
        assertTrue(withFormat.contains("\"role\":\"user\""))

        val without = json.encodeToString(
            ProviderRequest(model = "m", messages = listOf(Message("user", "x")), response_format = null)
        )
        assertFalse(without.contains("response_format"))
    }

    @Test
    fun `non success status becomes ProviderException with status`() {
        val engine = MockEngine {
            respond(content = """{"error":"bad key"}""", status = HttpStatusCode.Unauthorized)
        }
        val provider = OpenAiCompatibleProvider("k", "https://x.test/v1", "m", client(engine))
        try {
            runBlocking { provider.complete(listOf(Message("user", "x"))) }
            fail("expected ProviderException")
        } catch (e: ProviderException) {
            assertEquals(401, e.status)
        }
    }

    @Test
    fun `empty choices malformed body and null content become ProviderException`() {
        val bodies = listOf(
            """{"choices":[]}""",
            """not json""",
            """{"choices":[{"message":{"content":null}}]}""",
            """{"choices":[{"message":{"content":"   "}}]}"""
        )
        bodies.forEach { body ->
            val engine = MockEngine {
                respond(content = body, status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val provider = OpenAiCompatibleProvider("k", "https://x.test/v1", "m", client(engine))
            try {
                runBlocking { provider.complete(listOf(Message("user", "x"))) }
                fail("expected ProviderException for $body")
            } catch (e: ProviderException) {
                assertEquals(null, e.status)
            }
        }
    }

    @Test
    fun `completeVision posts vision request to the chat completions endpoint and returns content`() {
        val captured = mutableListOf<HttpRequestData>()
        val engine = okEngine("{\"reply\":\"شوفت؟\",\"actions\":[]}", captured)
        val provider = OpenAiCompatibleProvider("k", "https://x.test/v1", "m", client(engine))
        val messages = listOf(
            VisionMessage(
                role = "user",
                content = listOf(
                    VisionContentPart(type = "text", text = "شوفت؟"),
                    VisionContentPart(type = "image_url", imageUrl = ImageUrl("data:image/jpeg;base64,aGk="))
                )
            )
        )
        val result = runBlocking { provider.completeVision(messages, null) }
        assertEquals("{\"reply\":\"شوفت؟\",\"actions\":[]}", result)

        val request = captured.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://x.test/v1/chat/completions", request.url.toString())
        assertEquals("Bearer k", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `vision provider request encoding sends image_url content part with data url`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
        val encoded = json.encodeToString(
            VisionProviderRequest(
                model = "m",
                messages = listOf(
                    VisionMessage(
                        role = "user",
                        content = listOf(
                            VisionContentPart(type = "text", text = "x"),
                            VisionContentPart(type = "image_url", imageUrl = ImageUrl("data:image/jpeg;base64,aGk="))
                        )
                    )
                )
            )
        )
        assertTrue(encoded.contains("\"type\":\"image_url\""))
        assertTrue(encoded.contains("\"image_url\":{\"url\":\"data:image/jpeg;base64,aGk=\"}"))
    }

    @Test
    fun `default completeVision on a chat-only provider throws`() {
        val provider: AiProvider = object : AiProvider {
            override suspend fun complete(messages: List<Message>): String = "x"
        }
        try {
            runBlocking { provider.completeVision(listOf(VisionMessage("user", emptyList()))) }
            fail("expected ProviderException")
        } catch (e: ProviderException) {
            assertEquals("vision is not supported by this provider", e.message)
        }
    }
}
