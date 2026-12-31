package com.chow.pomegranate.mcp

import com.chow.pomegranate.Res
import com.chow.pomegranate.login_captcha_manual_entry_required
import com.chow.pomegranate.network.*
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.session.*
import com.chow.pomegranate.ui.screen.login.LoginVerification
import com.chow.pomegranate.ui.screen.settings.McpVerificationRoute
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.bearerAuth
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.*

class McpLoginTest {
    private val student = "20240000001"
    private val secret = "synthetic-secret-sentinel"
    private val second = "synthetic-classroom-sentinel"

    @Test
    fun loginDirectlyAndOnlyHandOffVerification() = runBlocking {
        val base = TimetableTestSession().apply { userId.value = null }
        val fixture = GatewayFixture(expectedUserId = student)
        val vpn = WebVpnSession(MemoryVpnPersistence(), fixture.router, fixture.engine())
        var failure: Exception? = null
        var outcome: SignInResult = SignInResult.Complete
        val attempts = mutableListOf<LoginRequest>()
        val session = object : SessionManager by base {
            override suspend fun signIn(request: LoginRequest): SignInResult {
                attempts.add(request)
                failure?.let { throw it }
                base.accounts.value = listOf(Account(request.userId, true, request.target))
                base.userId.value = request.userId
                return outcome
            }

            override suspend fun beginWebVpnForLogin(
                userId: String, password: String, saveAccount: Boolean, gatewayOnly: Boolean,
            ): Boolean {
                vpn.begin(userId, password, saveAccount)
                return true
            }
        }
        val handoffs = mutableListOf<LoginVerification>()
        val service = DesktopMcp()
        val http = HttpClient(OkHttp) { install(SSE) }
        val client = Client(Implementation("test", "1"))
        try {
            withTimeout(20_000) {
                service.start(this, session.localAccount, 0) { owner ->
                    registerLoginTools(session, owner, { vpn }) { handoffs.add(it) }
                }
                val start = assertIs<McpStatus.Running>(service.status.first { it != McpStatus.Starting })
                client.connect(StreamableHttpClientTransport(http, start.url) { bearerAuth(start.token) })
                val fields = mapOf("userId" to student, "password" to secret, "secondClassroomPassword" to second)
                assertTrue(client.callTool("add_account", fields + ("captcha" to "do-not-accept")).isError == true)
                assertTrue(client.callTool("add_account", mapOf("userId" to student)).isError == true)
                assertTrue(attempts.isEmpty())
                suspend fun add(decision: Decision) = coroutineScope {
                    val result = async { client.callTool("add_account", fields) }
                    val prompt = assertNotNull(service.pending.first { it != null })
                    assertEquals(setOf("userId", "service", "saveAccount"), prompt.detail.single().keys)
                    assertFalse(secret in prompt.detail.toString() || second in prompt.detail.toString())
                    assertTrue(attempts.isEmpty())
                    prompt.decision.complete(decision)
                    result.await()
                }
                assertTrue(add(Decision.Deny).isError == true)
                val added = add(Decision.Once)
                assertEquals("signed_in", assertNotNull(added.structuredContent).text("status"))
                assertFalse(secret in added.toString() || second in added.toString())
                assertEquals(LoginRequest(student, secret, second), attempts.single())
                assertTrue(handoffs.isEmpty())
                val signed = assertIs<McpStatus.Running>(service.status.value)
                assertFalse(signed.guest)
                assertEquals(start.token, signed.token)
                signed.permissions.set(mapOf("open_login" to Access.Allow))
                assertTrue(client.callTool("add_account", fields).isError == true)
                suspend fun login(args: Map<String, String> = emptyMap()) = client.callTool("open_login", args)
                assertEquals("signed_in", assertNotNull(login().structuredContent).text("status"))
                assertEquals(LoginRequest(student), attempts.last())
                base.accounts.value = listOf(Account(student, false, LoginTarget.Academic, isLastUsed = true))
                base.userId.value = null
                val guest = assertIs<McpStatus.Running>(service.status.first { it is McpStatus.Running && it.guest })
                assertEquals(start.token, guest.token)
                assertEquals("signed_in", assertNotNull(login().structuredContent).text("status"))
                assertEquals(LoginRequest(student, target = LoginTarget.Academic), attempts.last())
                assertEquals(start.token, assertIs<McpStatus.Running>(service.status.value).token)
                vpn.setPolicy(ConnectionPolicy.CampusVpn)
                val beforeCampus = attempts.size
                assertTrue(login().isError == true)
                assertEquals(beforeCampus, attempts.size)
                assertTrue(handoffs.isEmpty())
                vpn.setPolicy(ConnectionPolicy.Automatic)
                outcome = SignInResult.CompleteWithoutSaving
                assertFalse(assertNotNull(login().structuredContent).flag("saved"))
                outcome = SignInResult.SecondClassroomFailed(LoginException(second))
                val partial = login()
                assertEquals("academic_only", assertNotNull(partial.structuredContent).text("status"))
                assertFalse(second in partial.toString())
                failure = LoginException(secret)
                val rejected = login()
                assertTrue(rejected.isError == true)
                assertFalse(secret in rejected.toString())
                assertTrue(handoffs.isEmpty())
                failure = LoginException(Res.string.login_captcha_manual_entry_required)
                val manual = login(mapOf("service" to "academic", "password" to secret))
                assertEquals("verification_required", assertNotNull(manual.structuredContent).text("status"))
                assertFalse(secret in manual.toString())
                assertEquals(LoginRequest(student, secret, target = LoginTarget.Academic), handoffs.single().request)
                service.challenge = McpVerificationRoute("pending") to handoffs.single()
                val before = attempts.size
                assertTrue(login().isError == true)
                assertEquals(before, attempts.size)
                service.challenge = null
                failure = WebVpnLoginRequiredException()
                val gateway = login(mapOf("password" to "campus-password"))
                assertEquals("verification_required", assertNotNull(gateway.structuredContent).text("status"))
                assertEquals(WebVpnStage.Verification, vpn.state.value.stage)
                assertEquals(vpn.state.value.revision, handoffs.last().gatewayRevision)
                val pendingRevision = vpn.state.value.revision
                assertTrue(login(mapOf("service" to "webvpn")).isError == true)
                assertEquals(pendingRevision, vpn.state.value.revision)
                assertEquals(2, handoffs.size)
                service.stop()
            }
        } finally {
            service.stop()
            client.close()
            http.close()
            vpn.close()
        }
    }
}
