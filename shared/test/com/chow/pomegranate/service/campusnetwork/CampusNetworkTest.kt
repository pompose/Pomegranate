package com.chow.pomegranate.service.campusnetwork

import com.chow.pomegranate.session.SecureStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CampusNetworkTest {
    private val account = CampusAccount("20250001", " a+b&x=1% #汉字")
    private val offline = """dr1002({"result":0,"v46ip":"10.2.3.4","wlan_ac_ip":"100.64.13.20"});"""

    private suspend fun login(engine: MockEngine) = loginCampusNetwork(account) {
        HttpClient(engine) { configureCampusClient() }
    }

    @Test
    fun usesPortalAddressAndEscapesCredentialsWithoutOpeningWebPage() = runTest {
        val engine = MockEngine { request ->
            assertEquals("100.64.13.17", request.url.host)
            assertEquals("no-store", request.headers[HttpHeaders.CacheControl])
            val query = request.url.parameters
            when (request.url.encodedPath) {
                "/drcom/chkstatus" -> {
                    assertEquals("dr1002", query["callback"])
                    assertNull(query["user_password"])
                    assertNull(query["user_account"])
                    respond(offline)
                }
                "/eportal/portal/login" -> {
                    assertEquals(801, request.url.port)
                    assertEquals("dr1003", query["callback"])
                    assertEquals(",0,20250001", query["user_account"])
                    assertEquals(account.password, query["user_password"])
                    assertEquals("10.2.3.4", query["wlan_user_ip"])
                    assertEquals("100.64.13.20", query["wlan_ac_ip"])
                    respond("""dr1003({"result":"1","msg":"OK"})""")
                }
                else -> fail("Unexpected portal path")
            }
        }
        assertEquals(CampusLoginResult.Success(CampusNetworkStatus.Online()), login(engine))
        assertEquals(2, engine.requestHistory.size)
    }

    @Test
    fun statusChecksNeverAuthenticateOrAssumeOfflineOnFailure() = runTest {
        for ((body, expected) in listOf(
            """dr1002({"result":1})""" to CampusNetworkStatus.Online(),
            """dr1002({"result":1,"uid":"00123"})""" to CampusNetworkStatus.Online("00123"),
            """dr1002({"result":"1","uid":456})""" to CampusNetworkStatus.Online("456"),
            """dr1002({"result":1,"uid":",0,007"})""" to CampusNetworkStatus.Online("007"),
            """dr1002({"result":1,"uid":"00***","name":"12345"})""" to CampusNetworkStatus.Online(),
            """dr1002({"result":0,"uid":"00123"})""" to CampusNetworkStatus.Offline,
            offline to CampusNetworkStatus.Offline,
            "<html>login</html>" to CampusNetworkStatus.Unknown,
            """dr1002({"result":2})""" to CampusNetworkStatus.Unknown,
        )) {
            val engine = MockEngine { request ->
                assertEquals("/drcom/chkstatus", request.url.encodedPath)
                assertEquals(setOf("callback", "v"), request.url.parameters.names())
                respond(body)
            }
            assertEquals(expected, checkCampusNetwork { HttpClient(engine) { configureCampusClient() } })
            assertEquals(1, engine.requestHistory.size)
        }
        assertEquals(CampusNetworkStatus.Unknown, checkCampusNetwork { null })
        assertFailsWith<CancellationException> { checkCampusNetwork { throw CancellationException() } }
    }

    @Test
    fun neverSubmitsWhenStatusIsOnlineUnknownOrMissingAnAddress() = runTest {
        for ((body, expected) in listOf(
            """dr1002({"result":1})""" to CampusLoginResult.Success(CampusNetworkStatus.Online(), alreadyOnline = true),
            """dr1002({"result":1,"uid":"007"})""" to
                CampusLoginResult.Success(CampusNetworkStatus.Online("007"), alreadyOnline = true),
            "<html>Login</html>" to CampusLoginResult.UnexpectedResponse,
            offline.replace("dr1002", "other") to CampusLoginResult.UnexpectedResponse,
            offline.replace("10.2.3.4", "0.0.0.0") to CampusLoginResult.UnexpectedResponse,
            offline.replace("10.2.3.4", "10.1.1.256") to CampusLoginResult.UnexpectedResponse,
            """dr1002({"result":0})""" to CampusLoginResult.UnexpectedResponse,
        )) {
            val engine = MockEngine { respond(body) }
            assertEquals(expected, login(engine))
            assertEquals(1, engine.requestHistory.size)
        }
    }

    @Test
    fun doesNotFollowRedirectsOrRetryRejectedCredentials() = runTest {
        val redirect = MockEngine {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://example.org/"))
        }
        assertEquals(CampusLoginResult.UnexpectedResponse, login(redirect))
        assertEquals(1, redirect.requestHistory.size)
        val rejected = MockEngine { request ->
            if (request.url.port == 80) respond("""dr1002({"v46ip":"10.0.0.1","result":"0"})""")
            else {
                assertEquals("100.64.13.18", request.url.parameters["wlan_ac_ip"])
                respond("""dr1003({"result":0,"msg":"rejected"})""")
            }
        }
        assertEquals(CampusLoginResult.Rejected, login(rejected))
        assertEquals(2, rejected.requestHistory.size)
    }

    @Test
    fun reportsMissingNetworkAndKeepsCancellation() = runTest {
        assertEquals(CampusLoginResult.Unreachable, loginCampusNetwork(account) { null })
        assertEquals(CampusLoginResult.Unreachable, loginCampusNetwork(account) { error(account.password) })
        assertFailsWith<CancellationException> { loginCampusNetwork(account) { throw CancellationException() } }
    }

    @Test
    fun demoSupportsAccountChangesAndSimulatesLoginWithinOneSession() = runTest {
        val demo = DemoCampusNetworkSession("000123")
        val store = demo.store
        val initial = store.read()
        assertEquals("000123", initial.selected?.username)
        assertEquals(2, initial.accounts.size)
        val other = initial.accounts.last().username
        store.select(other)
        assertEquals(other, demo.store.read().selected?.username)
        assertEquals(CampusNetworkStatus.Offline, demo.status)
        val online = CampusNetworkStatus.Online(other)
        assertEquals(CampusLoginResult.Success(online), demo.login(other))
        store.select("000123")
        assertEquals(online, demo.status)
        assertEquals(CampusLoginResult.Success(online, alreadyOnline = true), demo.login("000123"))
        store.save(CampusAccount("7", "test"))
        store.save(CampusAccount("007", "changed"), original = "7")
        assertEquals("007", demo.store.read().selected?.username)
        val fresh = DemoCampusNetworkSession("000123")
        assertEquals(CampusNetworkStatus.Offline, fresh.status)
        assertNull(fresh.store.read().find("007"))
        for (account in store.read().accounts) store.forget(account.username)
        assertNull(demo.store.read().selected)
        assertEquals(2, fresh.store.read().accounts.size)
    }

    @Test
    fun migratesSingleAccountAndKeepsSelectionWhenEditingOtherAccounts() = runTest {
        val memory = mutableMapOf("academic" to "untouched")
        val secure = object : SecureStore {
            override fun get(key: String) = memory[key]
            override fun put(key: String, value: String) { memory[key] = value }
            override fun remove(key: String) { memory.remove(key) }
        }
        val store = CampusAccountStore(secure)
        assertNull(store.read().selected)
        secure.put("campus_network.account", kotlinx.serialization.json.Json.encodeToString(account))
        val restored = assertNotNull(CampusAccountStore(secure).read().selected)
        assertEquals(account.username, restored.username)
        assertEquals(account.password, restored.password)
        assertFalse(account.toString().contains(account.password))
        for (id in listOf("7", "000042", "000012345678901234567890")) {
            store.save(CampusAccount(id, "secret"))
            assertEquals(id, store.read().selected?.username)
        }
        for (id in listOf("", "a123", "123 456", "+137", "12.0")) {
            assertFailsWith<IllegalArgumentException> { CampusAccount(id, "secret") }
        }
        store.select(account.username)
        store.save(CampusAccount("17", "new"), original = "7")
        assertEquals(account.username, CampusAccountStore(secure).read().selected?.username)
        assertEquals("new", store.read().find("17")?.password)
        assertNull(store.read().find("7"))
        assertFailsWith<IllegalArgumentException> { store.save(account) }
        assertFailsWith<IllegalArgumentException> { store.save(account, "17") }
        assertEquals(4, store.read().accounts.size)
        store.save(CampusAccount(account.username, "changed"), original = account.username)
        assertEquals("changed", store.read().selected?.password)
        store.forget(account.username)
        assertNotNull(store.read().selected)
        assertNull(store.read().find(account.username))
        for (item in store.read().accounts) store.forget(item.username)
        assertNull(store.read().selected)
        assertEquals(mapOf("academic" to "untouched"), memory)
    }
}
