package com.mdx.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/** Anything that can turn a prompt into the model's raw text answer. */
fun interface AiProvider {
    suspend fun complete(messages: List<Message>): String

    /** Vision: messages carry text and/or image content parts. Providers without vision support throw. */
    suspend fun completeVision(messages: List<VisionMessage>, model: String? = null): String {
        throw ProviderException("vision is not supported by this provider")
    }
}

class ProviderException(message: String, val status: Int? = null) : Exception(message)

/** Calls any OpenAI-compatible /chat/completions endpoint. The API key never leaves this process. */
class OpenAiCompatibleProvider(
    private val apiKey: String,
    baseUrl: String,
    private val model: String,
    private val client: HttpClient,
    private val jsonMode: Boolean = true
) : AiProvider {

    private val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"

    override suspend fun complete(messages: List<Message>): String {
        val response = try {
            client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(
                    ProviderRequest(
                        model = model,
                        messages = messages,
                        response_format = if (jsonMode) ResponseFormat("json_object") else null
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("provider unreachable", null)
        }
        if (!response.status.isSuccess()) {
            throw ProviderException("provider returned ${response.status.value}", response.status.value)
        }
        val body = runCatching { response.bodyAsText() }.getOrElse { throw ProviderException("unreadable provider body") }
        val result = runCatching { providerJson.decodeFromString<ProviderResult>(body) }
            .getOrElse { throw ProviderException("unreadable provider body") }
        val content = result.choices.firstOrNull()?.message?.content
        if (content.isNullOrBlank()) throw ProviderException("provider returned an empty response")
        return content
    }

    override suspend fun completeVision(messages: List<VisionMessage>, model: String?): String {
        val effectiveModel = model ?: this.model
        val response = try {
            client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(
                    VisionProviderRequest(
                        model = effectiveModel,
                        messages = messages
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("provider unreachable", null)
        }
        if (!response.status.isSuccess()) {
            throw ProviderException("provider returned ${response.status.value}", response.status.value)
        }
        val body = runCatching { response.bodyAsText() }.getOrElse { throw ProviderException("unreadable provider body") }
        val result = runCatching { providerJson.decodeFromString<ProviderResult>(body) }
            .getOrNull() ?: throw ProviderException("unreadable provider body")
        val content = result.choices.firstOrNull()?.message?.content
        if (content.isNullOrBlank()) throw ProviderException("provider returned an empty response")
        return content
    }

    companion object {
        private val providerJson = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Shared Ktor client with serialization + timeouts for the provider call. */
        fun createClient(): HttpClient = HttpClient(io.ktor.client.engine.cio.CIO) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false })
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                socketTimeoutMillis = 45_000
                requestTimeoutMillis = 60_000
            }
        }
    }
}
