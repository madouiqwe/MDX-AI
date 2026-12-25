package com.mdx.server

import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class AuthTest {
    private val config = ServerConfig(
        apiKey = "key",
        baseUrl = "http://unused",
        model = "model",
        port = 8080,
        authToken = "secret"
    )
    private val body = """{"messages":[{"role":"user","content":"salam"}]}"""
    private val provider = AiProvider { """{"reply":"ok","actions":[]}""" }

    @Test
    fun requestWithoutTokenIsRejected() = testApplication {
        application { mdxModule(config, provider) }

        for (path in listOf("/v1/chat", "/v1/vision")) {
            val response = client.post(path) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }
    }

    @Test
    fun requestWithTokenIsAccepted() = testApplication {
        application { mdxModule(config, provider) }

        val response = client.post("/v1/chat") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Authorization, "Bearer secret")
            setBody(body)
        }

        assertEquals(HttpStatusCode.OK, response.status)
    }
}
