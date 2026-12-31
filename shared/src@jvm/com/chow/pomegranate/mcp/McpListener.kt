package com.chow.pomegranate.mcp

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.util.AttributeKey
import io.ktor.util.logging.KtorSimpleLogger
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import java.security.MessageDigest

// The SDK traces raw tool arguments before invoking our handler. Fail closed when tracing is enabled.
private val sdkLogger = KtorSimpleLogger("io.modelcontextprotocol.kotlin.sdk.server.Server")

// A bound socket cannot dispatch calls until the credential and port have been saved.
internal class McpListener(port: Int, token: String, private val lifetime: Job) {
    private val expected = "Bearer $token".toByteArray()
    private val requestServer = AttributeKey<Server>("McpRequestServer")
    private var target: Target? = null

    // Pin each request to the account it arrived under, even if the body arrives later.
    private class Target(val server: Server) {
        var calls = 0
        val drained = CompletableDeferred<Unit>()
    }

    @Synchronized
    fun attach(server: Server) {
        check(target == null)
        target = Target(server)
    }

    @Synchronized
    fun detach(onlyIfIdle: Boolean = false): CompletableDeferred<Unit>? {
        val old = target ?: return null
        if (onlyIfIdle && old.calls != 0) return null
        target = null
        if (old.calls == 0) old.drained.complete(Unit)
        return old.drained
    }

    @Synchronized
    private fun acquire() = target?.also { it.calls++ }

    @Synchronized
    private fun release(request: Target) {
        if (--request.calls == 0 && target !== request) request.drained.complete(Unit)
    }

    private val http = embeddedServer(CIO, host = "127.0.0.1", port = port) {
        intercept(ApplicationCallPipeline.Plugins) {
            val headers = call.request.headers
            val auth = headers.getAll(HttpHeaders.Authorization)?.singleOrNull()
            if (headers[HttpHeaders.Origin] != null) {
                call.respond(HttpStatusCode.Forbidden)
                finish()
            } else if (!lifetime.isActive || auth == null || !MessageDigest.isEqual(expected, auth.toByteArray())) {
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
                call.respond(HttpStatusCode.Unauthorized)
                finish()
            } else if (sdkLogger.isTraceEnabled) {
                call.respond(HttpStatusCode.ServiceUnavailable)
                finish()
            } else {
                val request = acquire()
                if (request == null) {
                    call.respond(HttpStatusCode.ServiceUnavailable)
                    finish()
                } else try {
                    call.attributes.put(requestServer, request.server)
                    proceed()
                } finally {
                    release(request)
                }
            }
        }
        mcpStatelessStreamableHttp(allowedHosts = listOf("127.0.0.1")) { call.attributes[requestServer] }
    }

    suspend fun bind(): Int {
        http.start(wait = false)
        return http.engine.resolvedConnectors().single().port
    }

    fun stop() = http.stop(0, 1_000)
}
