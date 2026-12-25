package com.mdx.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/** Runtime configuration, read from environment variables (.env is loaded by the process runner). */
data class ServerConfig(
    val apiKey: String?,
    val baseUrl: String,
    val model: String,
    val port: Int,
    val jsonMode: Boolean = true,
    val visionModel: String = "",
    val authToken: String? = null
) {
    val isConfigured: Boolean get() = !apiKey.isNullOrBlank()

    companion object {
        fun fromEnv(env: (String) -> String? = DotEnv::get): ServerConfig {
            val model = env("AI_MODEL")?.trim()?.ifEmpty { null } ?: "gpt-4o-mini"
            return ServerConfig(
                apiKey = env("AI_API_KEY")?.trim()?.ifEmpty { null },
                baseUrl = env("AI_BASE_URL")?.trim()?.ifEmpty { null } ?: "https://api.openai.com/v1",
                model = model,
                port = env("PORT")?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 8080,
                jsonMode = env("AI_JSON_MODE")?.trim()?.lowercase() != "false",
                visionModel = env("AI_VISION_MODEL")?.trim()?.ifEmpty { null } ?: model,
                authToken = env("MDX_TOKEN")?.trim()?.ifEmpty { null }
            )
        }
    }
}

private val apiJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    // The app contract requires both "reply" and "actions" in every response.
    encodeDefaults = true
}

fun main() {
    val config = ServerConfig.fromEnv()
    // Without a token anyone on the network could spend the AI key, so stay on loopback
    // (the Android emulator still reaches it through 10.0.2.2).
    val host = if (config.authToken == null) "127.0.0.1" else "0.0.0.0"
    embeddedServer(Netty, port = config.port, host = host) {
        mdxModule(config)
    }.start(wait = true)
}

private fun ApplicationCall.isAuthorized(token: String?): Boolean {
    if (token == null) return true
    val sent = request.headers[HttpHeaders.Authorization].orEmpty()
    return MessageDigest.isEqual(sent.toByteArray(), "Bearer $token".toByteArray())
}

/**
 * The whole HTTP surface of the MDX backend:
 *  - GET  /health   simple liveness probe
 *  - POST /v1/chat  {messages, persona, memoryConsent, memoryFacts, items, now, timezone}
 *                   -> {reply, actions:[...]}
 *
 * The API key stays in this process; the app never sees it.
 * The model reply is parsed into validated actions; the app validates and executes them locally.
 */
fun Application.mdxModule(
    config: ServerConfig = ServerConfig.fromEnv(),
    provider: AiProvider? = null,
    nowMillis: () -> Long = { System.currentTimeMillis() }
) {
    install(ContentNegotiation) { json(apiJson) }

    var ownedClient: io.ktor.client.HttpClient? = null
    fun sharedProviderClient(): io.ktor.client.HttpClient {
        val existing = ownedClient
        if (existing != null) return existing
        return OpenAiCompatibleProvider.createClient().also { ownedClient = it }
    }
    val ai: AiProvider? = provider ?: if (config.isConfigured) {
        OpenAiCompatibleProvider(
            apiKey = config.apiKey!!,
            baseUrl = config.baseUrl,
            model = config.model,
            client = sharedProviderClient(),
            jsonMode = config.jsonMode
        )
    } else {
        null
    }
    val visionEngine: AiProvider? = provider ?: if (config.isConfigured) {
        OpenAiCompatibleProvider(
            apiKey = config.apiKey!!,
            baseUrl = config.baseUrl,
            model = config.visionModel.ifEmpty { config.model },
            client = sharedProviderClient()
        )
    } else {
        null
    }
    monitor.subscribe(ApplicationStopped) { ownedClient?.close() }

    routing {
        get("/health") {
            call.respond(Health(status = "ok", service = "mdx-v3"))
        }

        post("/v1/chat") {
            if (!call.isAuthorized(config.authToken)) {
                call.respond(HttpStatusCode.Unauthorized, ApiError("Unauthorized"))
                return@post
            }
            val engine = ai
            if (engine == null) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiError("AI provider is not configured"))
                return@post
            }
            if (!call.request.contentType().match(ContentType.Application.Json)) {
                call.respond(HttpStatusCode.BadRequest, ApiError("Use Content-Type: application/json"))
                return@post
            }
            val request = try {
                call.receive<ChatRequest>()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                call.respond(HttpStatusCode.BadRequest, ApiError("Invalid request body"))
                return@post
            }
            Validation.validate(request)?.let { error ->
                call.respond(HttpStatusCode.BadRequest, ApiError(error))
                return@post
            }

            val zone = TimeSupport.resolveZone(request.timezone)
            val now = TimeSupport.resolveNow(request.now, zone, nowMillis())

            val content = try {
                engine.complete(MdxPrompt.build(request, now, zone))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                call.respond(HttpStatusCode.BadGateway, ApiError("AI provider request failed"))
                return@post
            }

            call.respond(ReplyParser.parse(content, now, zone))
        }

        post("/v1/vision") {
            if (!call.isAuthorized(config.authToken)) {
                call.respond(HttpStatusCode.Unauthorized, ApiError("Unauthorized"))
                return@post
            }
            val engine = visionEngine
            if (engine == null) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiError("AI vision provider is not configured"))
                return@post
            }
            if (!call.request.contentType().match(ContentType.Application.Json)) {
                call.respond(HttpStatusCode.BadRequest, ApiError("Use Content-Type: application/json"))
                return@post
            }
            val request = try {
                call.receive<VisionRequest>()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                call.respond(HttpStatusCode.BadRequest, ApiError("Invalid request body"))
                return@post
            }
            Validation.validateVision(request)?.let { error ->
                call.respond(HttpStatusCode.BadRequest, ApiError(error))
                return@post
            }

            val zone = TimeSupport.resolveZone(request.timezone)
            val now = TimeSupport.resolveNow(request.now, zone, nowMillis())

            val messages = MdxPrompt.buildVision(request, now, zone)
            val content = try {
                engine.completeVision(messages, config.visionModel.ifEmpty { config.model })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                call.respond(HttpStatusCode.BadGateway, ApiError("AI provider request failed"))
                return@post
            }

            call.respond(ReplyParser.parseVision(content, now, zone))
        }
    }
}
