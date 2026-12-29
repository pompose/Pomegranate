package com.chow.pomegranate.vpn

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.chow.pomegranate.network.*
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.session.AcademicAction
import com.chow.pomegranate.session.academicAction
import com.chow.pomegranate.session.installSessionCheck
import com.chow.pomegranate.ui.screen.main.modules.GuardedAccess
import com.chow.pomegranate.ui.screen.main.modules.VpnAccess
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.io.IOException
import kotlin.test.*

class CampusRecoveryTest {
    @Test
    fun errorsAreOneShotRepeatableAndSilentForAutomaticStarts() = runTest {
        val connection = VpnConnectionState {}
        connection.report(VpnStatus.Offline)
        val messages = mutableListOf<org.jetbrains.compose.resources.StringResource>()
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            connection.messages.filterNotNull().collect { messages.add(it) }
        }
        yield()
        assertTrue(messages.isEmpty())
        repeat(2) {
            connection.report(VpnStatus.Offline)
            yield()
        }
        connection.begin(automatic = true)
        connection.transition(VpnStatus.Connecting)
        connection.transition(VpnStatus.LoginError)
        yield()
        connection.transition(VpnStatus.Idle)
        connection.transition(VpnStatus.Paused)
        yield()
        assertEquals(listOf(VpnStatus.Offline.label, VpnStatus.Offline.label), messages)
        listener.cancel()
    }

    @Test
    fun automaticRetriesCampusBeforeWebVpnOnlyOnNetworkFailures() = runTest {
        val sequence = mutableListOf<String>()
        val client = HttpClient(MockEngine {
            sequence += "send"
            if (sequence.count { it == "send" } < 3) throw IOException("unreachable")
            respond("ok")
        }) {
            installServiceTransport(WebVpnUrlRouter(), { ServiceConnection(ConnectionMode.Direct) },
                recoverAcademic = { sequence += "campus"; true },
                onDirectUnavailable = { sequence += "web"; ServiceConnection(ConnectionMode.WebVpn) })
        }
        try {
            val url = "http://jwxt.gdufe.edu.cn/jsxsd/verifycode.servlet"
            withContext(CaptchaPreview) { assertFailsWith<IOException> { client.get(url) } }
            assertEquals(listOf("send"), sequence)
            sequence.clear()
            withContext(AcademicRequest("student", login = true)) {
                assertEquals("ok", client.get(url).bodyAsText())
            }
            assertEquals(listOf("send", "campus", "send", "web", "send"), sequence)
        } finally {
            client.close()
        }
    }

    @Test
    fun entryNeverAsksAndOnlyAuthorizedAutomaticConnectionsRunSilently() {
        val network = VpnNetwork("wifi", true, VpnConflict.Clear, prepared = true)
        for (interactive in listOf(false, true)) {
            val prompt = if (interactive) RecoveryAction.Ask else RecoveryAction.Skip
            assertEquals(prompt, network.recoveryAction(VpnPreference.Ask, interactive))
            assertEquals(RecoveryAction.Skip, network.recoveryAction(VpnPreference.Manual, interactive))
            assertEquals(RecoveryAction.Connect, network.recoveryAction(VpnPreference.Automatic, interactive))
            for (unsafe in listOf(network.copy(prepared = false), network.copy(conflict = VpnConflict.Other),
                network.copy(conflict = VpnConflict.Unknown))) {
                assertEquals(prompt, unsafe.recoveryAction(VpnPreference.Automatic, interactive))
            }
            for (mode in VpnPreference.entries) {
                assertEquals(RecoveryAction.Skip, network.copy(online = false).recoveryAction(mode, interactive))
            }
        }
    }

    @Test
    fun guardNeverReplacesAnotherVpnSilentlyAndChecksAgainAfterConsent() = runTest {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        var network = VpnNetwork("wifi", true, VpnConflict.Clear, true)
        var decisions = 0
        var allow = false
        var launched = 0
        var change = false
        val platform = VpnAccess(inspect = { network }, authorize = { _, _ ->
            if (change) network = network.copy(conflict = VpnConflict.Other)
            true
        }) { _, _, _, _ -> launched++ }
        val guard = GuardedAccess(mutableStateOf(platform), owner.lifecycle, VpnConnectionState {}) { decisions++; allow }
        suspend fun connect(auto: Boolean) = guard.connect(VpnSite(), "a", "b", ResolvedVpnRoutes(), auto) { false }
        assertFalse(connect(true))
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        assertTrue(connect(true))
        change = true
        assertFalse(connect(true))
        assertFalse(connect(true))
        assertEquals(0, decisions)
        assertFalse(connect(false))
        allow = true
        assertTrue(connect(false))
        assertEquals(2, decisions)
        assertEquals(2, launched)
    }

    @Test
    fun defaultsToManualAndKeepsExplicitPreferences() {
        val network = VpnNetwork("wifi", online = true, VpnConflict.Clear, prepared = true)
        for (raw in listOf(null, "", "other")) {
            val mode = VpnPreference.read(raw)
            assertEquals(VpnPreference.Manual, mode)
            assertEquals(RecoveryAction.Skip, network.recoveryAction(mode, interactive = true))
        }
        for (mode in VpnPreference.entries) assertEquals(mode, VpnPreference.read(mode.name))
    }

    @Test
    fun onlyExplicitAutomaticOnPreparedClearAndOnlineNetwork() {
        for (mode in VpnPreference.entries) for (conflict in VpnConflict.entries) {
            val network = VpnNetwork("wifi", online = true, conflict, prepared = true)
            assertEquals(mode == VpnPreference.Automatic && conflict == VpnConflict.Clear, network.mayAutoConnect(mode))
            assertFalse(network.copy(online = false).mayAutoConnect(mode))
            assertFalse(network.copy(prepared = false).mayAutoConnect(mode))
        }
    }

    @Test
    fun multipleRequestsShareOneDecisionAndNeverCrossAccounts() = runTest {
        val recovery = CampusRecovery()
        val alice = AcademicRequest("alice")
        assertFalse(recovery.retry(alice))
        var decisions = 0
        val result = CompletableDeferred<Boolean>()
        recovery.handler.value = { decisions++; result.await() }
        val first = async(start = CoroutineStart.UNDISPATCHED) { recovery.retry(alice) }
        val second = async(start = CoroutineStart.UNDISPATCHED) { recovery.retry(alice) }
        assertFalse(recovery.retry(AcademicRequest("bob")))
        result.complete(true)
        assertTrue(first.await() && second.await())
        assertEquals(1, decisions)
    }

    @Test
    fun onlyFailedAcademicReadsRetryOnceWithSameSession() = runTest {
        val session = TimetableTestSession()
        val base = "http://jwxt.gdufe.edu.cn/jsxsd/"
        var attempts = 0
        var prompts = 0
        val interactive = mutableListOf<Boolean>()
        var allow = true
        val client = HttpClient(MockEngine { request ->
            attempts++
            when {
                request.url.encodedPath.endsWith("denied") -> respond("no", HttpStatusCode.Unauthorized)
                request.url.encodedPath.endsWith("cert") -> throw IOException("certificate rejected")
                request.url.encodedPath.endsWith("ok") && attempts == 2 -> respond("hello")
                else -> throw IOException("unreachable")
            }
        }) {
            installSessionCheck(lazyOf(session))
            installServiceTransport(WebVpnUrlRouter(), { ServiceConnection(ConnectionMode.Direct) },
                recoverAcademic = {
                    assertEquals(session.userId.value, it.owner)
                    interactive += currentCoroutineContext()[AcademicAction.Key] != null
                    prompts++
                    allow
                })
        }
        try {
            assertEquals("hello", client.get(base + "ok").bodyAsText())
            assertEquals(2, attempts)
            assertEquals(1, prompts)
            assertFailsWith<IOException> { client.get(base + "xsxkkc/ggxxxkOper") }
            assertFailsWith<IOException> { client.get(base + "xsxkjg/xstkOper") }
            assertFailsWith<IOException> { client.post(base + "write") }
            assertFailsWith<IOException> { client.get(base + "cert") }
            assertFailsWith<IOException> { client.get("https://example.org/test") }
            assertEquals(1, prompts)
            withContext(academicAction(true)) {
                assertFailsWith<IOException> { client.get(base + "still-down") }
            }
            assertEquals(2, prompts)
            assertEquals(9, attempts)
            allow = false
            assertFailsWith<IOException> { client.get(base + "decline") }
            assertEquals(10, attempts)
            assertEquals(listOf(false, true, false), interactive)
        } finally { client.close() }
    }

    @Test
    fun tunnelRecordsHaveOnlyRemoteDestinationsWithOutboundTraffic() {
        val ip = 0xc000020aL shl 24
        val tcp = ip or (6L shl 16) or 443L
        val records = vpnRecords(longArrayOf(ip or (1L shl 16), 28, 28, 100, tcp, 1024, 2000, 120, ip, 0, 80, 150))
        assertEquals(2, records.size)
        assertEquals("192.0.2.10:443", records.first().destination)
        assertEquals("TCP", records.first().transport)
        assertEquals("192.0.2.10", records.last().destination)
        assertEquals("ICMP", records.last().transport)
        assertEquals("1.0 KB", vpnBytes(records.first().sent))
        assertTrue(vpnRecords(longArrayOf(0)).isEmpty())
    }
}
