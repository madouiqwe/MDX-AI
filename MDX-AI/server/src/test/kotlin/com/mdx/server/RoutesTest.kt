package com.mdx.server

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RoutesTest {

    private class FakeProvider(var response: String = "{}", var error: Exception? = null) : AiProvider {
        val prompts = mutableListOf<List<Message>>()
        override suspend fun complete(messages: List<Message>): String {
            prompts += messages
            error?.let { throw it }
            return response
        }
    }

    private class FakeVisionProvider(var response: String = "{}", var error: Exception? = null) : AiProvider {
        val prompts = mutableListOf<List<VisionMessage>>()
        override suspend fun complete(messages: List<Message>): String {
            throw ProviderException("vision provider cannot chat")
        }

        override suspend fun completeVision(messages: List<VisionMessage>, model: String?): String {
            prompts += messages
            error?.let { throw it }
            return response
        }
    }

    private val config = ServerConfig(
        apiKey = "unit-test-key", baseUrl = "http://unused.invalid/v1", model = "unit-model", port = 8080
    )

    private val zone = ZoneId.of("Africa/Algiers")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private val validBody = """
        {
          "messages": [
            {"role": "user", "content": "سلام"},
            {"role": "assistant", "content": "سلام! واش ناقص؟"},
            {"role": "user", "content": "نسيت كي جبت الزيت"}
          ],
          "persona": "worker",
          "memoryConsent": false,
          "memoryFacts": ["سر شخصي ما يتصيفطش"],
          "items": [
            {"name": "زيت الزيتون", "quantity": 2.0, "unit": "لتر", "supplier": "عمي صالح",
             "priority": "urgent", "status": "ناقص", "usualQuantity": 2.0, "usualUnit": "لتر",
             "aliases": ["huile olive"], "lastBoughtAt": 1773032400000,
             "lastNeededAt": 1773123000000, "shortageCount": 3}
          ],
          "now": "2026-03-10T10:00:00+01:00",
          "timezone": "Africa/Algiers"
        }
    """.trimIndent()

    private val validVisionBody = """
        {
          "imageBase64": "aGk=",
          "mime": "image/jpeg",
          "note": "",
          "items": [],
          "now": "2026-03-10T10:00:00+01:00",
          "timezone": "Africa/Algiers"
        }
    """.trimIndent()

    private fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `health endpoint answers ok`() = testApplication {
        application { mdxModule(config, FakeProvider()) }
        val response = client.get("/health")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = parse(response.bodyAsText())
        assertEquals("ok", body["status"]!!.jsonPrimitive.content)
        assertEquals("mdx-v3", body["service"]!!.jsonPrimitive.content)
    }

    @Test
    fun `chat returns reply and validated actions and sends prompt with relevant data`() = testApplication {
        val fake = FakeProvider(
            response = """{"reply":"سجّلتلك.","actions":[{"type":"add","name":"السكر","quantity":5,"unit":"شكاير","priority":"normal"}]}"""
        )
        application { mdxModule(config, fake) }
        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(validBody)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val body = parse(response.bodyAsText())
        assertEquals("سجّلتلك.", body["reply"]!!.jsonPrimitive.content)
        val action = body["actions"]!!.jsonArray.single().jsonObject
        assertEquals("add", action["type"]!!.jsonPrimitive.content)
        assertEquals("السكر", action["name"]!!.jsonPrimitive.content)
        assertEquals(5.0, action["quantity"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals("شكاير", action["unit"]!!.jsonPrimitive.content)
        assertEquals("normal", action["priority"]!!.jsonPrimitive.content)

        val sent = fake.prompts.single()
        assertEquals("system", sent.first().role)
        val system = sent.first().content
        assertTrue(system.contains("MDX"))
        assertTrue(system.contains("زيت الزيتون"))
        assertTrue(system.contains(at(2026, 3, 10, 10, 0).toString()))
        assertTrue(system.contains("Africa/Algiers"))
        assertFalse("personal facts must not leak without consent", system.contains("سر شخصي"))
        // the three conversation messages follow the system prompt in order
        assertEquals(listOf("سلام", "سلام! واش ناقص؟", "نسيت كي جبت الزيت"), sent.drop(1).map { it.content })
    }

    @Test
    fun `personal facts reach the prompt only with consent`() = testApplication {
        val fake = FakeProvider(response = """{"reply":"ما عنديش.","actions":[]}""")
        application { mdxModule(config, fake) }
        val consenting = validBody.replace("\"memoryConsent\": false", "\"memoryConsent\": true")
        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(consenting)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(fake.prompts.single().first().content.contains("سر شخصي ما يتصيفطش"))
    }

    @Test
    fun `reminder local datetime is converted against the phone clock and timezone`() = testApplication {
        val fake = FakeProvider(
            response = """{"reply":"","actions":[{"type":"remind","text":"نشري القهوة","triggerAt":"2026-03-11T18:00:00","repeat":"none"}]}"""
        )
        application { mdxModule(config, fake) }
        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(validBody)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val action = parse(response.bodyAsText())["actions"]!!.jsonArray.single().jsonObject
        assertEquals("remind", action["type"]!!.jsonPrimitive.content)
        assertEquals(at(2026, 3, 11, 18, 0), action["triggerAt"]!!.jsonPrimitive.long)
        assertEquals("none", action["repeat"]!!.jsonPrimitive.content)
    }

    @Test
    fun `false completion claim is blanked so the app keeps the sentence for review`() = testApplication {
        val fake = FakeProvider(response = """{"reply":"سجّلت: السكر، 5 شكاير.","actions":[]}""")
        application { mdxModule(config, fake) }
        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(validBody)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val body = parse(response.bodyAsText())
        assertEquals("", body["reply"]!!.jsonPrimitive.content)
        assertTrue(body["actions"]!!.jsonArray.isEmpty())
    }

    @Test
    fun `provider failures become 502 without leaking details`() = testApplication {
        val fake = FakeProvider(error = ProviderException("secret upstream detail", 401))
        application { mdxModule(config, fake) }
        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(validBody)
        }
        assertEquals(HttpStatusCode.BadGateway, response.status)
        val text = response.bodyAsText()
        assertTrue(text.contains("error"))
        assertFalse(text.contains("secret upstream detail"))
    }

    @Test
    fun `unconfigured server answers 503`() = testApplication {
        application {
            mdxModule(ServerConfig(apiKey = null, baseUrl = "", model = "", port = 8080), provider = null)
        }
        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(validBody)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue(parse(response.bodyAsText()).containsKey("error"))
    }

    @Test
    fun `invalid payloads are rejected with 400 before reaching the provider`() = testApplication {
        val fake = FakeProvider(response = """{"reply":"x","actions":[]}""")
        application { mdxModule(config, fake) }

        val badBodies = listOf(
            """{"messages":[],"items":[]}""",
            """{"messages":[{"role":"system","content":"x"}],"items":[]}""",
            """{"messages":[{"role":"user","content":""}],"items":[]}""",
            """{"messages":[{"role":"user","content":"${"x".repeat(8001)}"}],"items":[]}""",
            """{"messages":[{"role":"user","content":"x"}],"items":[{"name":"سكر","quantity":-2}]}""",
            """{"messages":[{"role":"user","content":"x"}],"items":[{"name":""}]}""",
            """{"messages":[{"role":"user","content":"x"}],"memoryFacts":["${"x".repeat(501)}"],"items":[]}""",
            """not json""",
            """[]"""
        )
        badBodies.forEach { body ->
            val response = client.post("/v1/chat") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            assertEquals("body should be rejected: $body", HttpStatusCode.BadRequest, response.status)
        }
        assertTrue("provider must not be called for invalid payloads", fake.prompts.isEmpty())

        val wrongType = client.post("/v1/chat") {
            contentType(ContentType.Text.Plain)
            setBody(validBody)
        }
        assertEquals(HttpStatusCode.BadRequest, wrongType.status)
    }

    @Test
    fun `vision endpoint returns reply add actions and reminderText and sends image_url data url`() = testApplication {
        val fake = FakeVisionProvider(
            response = """{"reply":"شوفت سكر و زيت.","actions":[{"type":"add","name":"السكر","quantity":5,"unit":"شكاير"}],"reminderText":"تذكّر تشري السكر"}"""
        )
        application { mdxModule(config, fake) }
        val response = client.post("/v1/vision") {
            contentType(ContentType.Application.Json)
            setBody(validVisionBody)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val body = parse(response.bodyAsText())
        assertEquals("شوفت سكر و زيت.", body["reply"]!!.jsonPrimitive.content)
        val action = body["actions"]!!.jsonArray.single().jsonObject
        assertEquals("add", action["type"]!!.jsonPrimitive.content)
        assertEquals("السكر", action["name"]!!.jsonPrimitive.content)
        assertEquals(5.0, action["quantity"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals("تذكّر تشري السكر", body["reminderText"]!!.jsonPrimitive.content)

        val messages = fake.prompts.single()
        val user = messages.single { it.role == "user" }
        val imagePart = user.content.filterIsInstance<VisionContentPart>().single { it.type == "image_url" }
        assertTrue(imagePart.imageUrl?.url?.startsWith("data:image/jpeg;base64,") == true)
    }

    @Test
    fun `vision endpoint rejects invalid image with 400`() = testApplication {
        val fake = FakeVisionProvider(response = """{"reply":"x","actions":[]}""")
        application { mdxModule(config, fake) }
        val response = client.post("/v1/vision") {
            contentType(ContentType.Application.Json)
            setBody(validVisionBody.replace("\"aGk=\"", "\"not base64!\""))
        }
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(fake.prompts.isEmpty())
    }

    @Test
    fun `unconfigured server answers 503 for vision`() = testApplication {
        application {
            mdxModule(ServerConfig(apiKey = null, baseUrl = "", model = "", port = 8080), provider = null)
        }
        val response = client.post("/v1/vision") {
            contentType(ContentType.Application.Json)
            setBody(validVisionBody)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue(parse(response.bodyAsText()).containsKey("error"))
    }
}
