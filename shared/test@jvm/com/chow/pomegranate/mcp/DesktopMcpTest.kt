package com.chow.pomegranate.mcp

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.di.AppModule
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionManagerImpl
import com.chow.pomegranate.network.GatewayFixture
import com.chow.pomegranate.network.MemoryVpnPersistence
import com.chow.pomegranate.network.WebVpnSession
import com.chow.pomegranate.service.extracurricular.api.ExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.demo.MockExtracurricularActivity
import com.chow.pomegranate.tool.ocr.OcrEngine
import com.chow.pomegranate.repository.NoticeDetail
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.plugin.module.dsl.modules
import com.chow.pomegranate.Res
import com.chow.pomegranate.select_course
import com.chow.pomegranate.drop_course
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.CourseSelectionWorkspace
import com.chow.pomegranate.repository.CourseSelectionRepository
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.repository.memoryAcademicSnapshots
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.TodayDay
import com.chow.pomegranate.TodayLesson
import com.chow.pomegranate.TodaySchedule
import com.chow.pomegranate.repository.SavedSchoolTimetable
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.ui.screen.account.AccountConfirmRoute
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import kotlin.test.*

private class MemoryStore : SecureStore {
    val data = mutableMapOf<String, String>()
    var writable = true
    override fun put(key: String, value: String) {
        check(writable)
        data[key] = value
    }
    override fun get(key: String) = data[key]
    override fun remove(key: String) { data.remove(key) }
}

class DesktopMcpTest {
    private val owner = LocalAccount("local-only")
    private val accounts = MutableStateFlow<LocalAccount?>(owner)
    private val queries = AcademicQueries(
        week = { 6 },
        calendar = { currentLocalDate()..currentLocalDate() },
        exams = { emptyList() },
        plan = { com.chow.pomegranate.service.foundation.Campus.Canton to null },
        schedule = { date, _ ->
            val exam = TodayLesson("10:00", "12:00", "考试", "博学楼409", exam = true)
            val day = TodayDay(date.toString(), "今天", "第6周", listOf(exam))
            TodaySchedule("private-title", "", "", "", "", "", "未同步", listOf(day))
        },
        school = { term ->
            val course = TimetableCourse(
                "private-course", "private-teacher", "1-16周", "博学楼409", currentLocalDate().dayOfWeek, setOf(3),
            )
            val courses = listOf(course, course.copy(classroom = "博学楼410", weeksString = "待定", sections = setOf(1)))
            SavedSchoolTimetable(CourseTimetable(term, courses), 1234)
        },
    )

    @Test
    fun noticeTextAndAttachmentsStayOnCampus() {
        val detail = NoticeDetail("Title", "today", "https://jwc.gdufe.edu.cn/news/1",
            """<p>正文</p><script>hidden</script><a href="/file.pdf">附件</a>
                <a href="https://gdufe.edu.cn.example.org/other">other</a>
                <a href="https://user@gdufe.edu.cn/file">user</a>""", "file:///local")
        val result = detail.forMcp()
        assertFalse("hidden" in result.text("text"))
        assertEquals("https://jwc.gdufe.edu.cn/file.pdf", result.getValue("attachments").jsonArray.single().jsonObject.text("url"))
    }

    @Test
    fun guestLoginAndLogoutKeepTheConnectionAndFilterTools() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val store = MemoryStore()
        val session = TimetableTestSession().apply { userId.value = null }
        val startup = McpStartup(AppPreferenceRepository(db), store)
        val app = koinApplication {
            modules(AppModule::class)
            modules(module {
                single<AppDatabase> { db }
                single<SecureStore> { store }
                single<SessionManager> { session }
                // The production academic client starts an account observer that outlives this database.
                single<AcademicAffairs> { MockAcademicAffairs(0, 0) { owner.userId } }
            })
        }
        val service = DesktopMcp()
        val http = HttpClient(OkHttp) { install(SSE) }
        try {
            withTimeout(10_000) {
                val scope = app.koin.createScope<DesktopMcpTest>("guest")
                service.start(this, session.localAccount, 0, startup) { registerAll(scope, it) }
                val connection = assertIs<McpStatus.Running>(service.status.first { it != McpStatus.Starting })
                assertTrue(connection.guest)
                assertEquals(connection.token, McpStartup(AppPreferenceRepository(db), store).restore(0))
                assertEquals(HttpStatusCode.Unauthorized, http.post(connection.url).status)
                val client = Client(Implementation("test", "1"))
                try {
                    client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(connection.token) })
                    assertEquals(setOf("get_useful_websites", "search_campus_map", "get_cet_schedule", "get_notices",
                        "get_notice_detail", "search_campus_contacts", "search_library_books", "get_career_talks",
                        "add_account", "open_login"),
                        client.listTools().tools.map { it.name }.toSet())
                    val permissions = connection.permissions
                    assertEquals(setOf("add_account", "open_login"), permissions.rules.value.filterValues { it.write }.keys)
                    assertNotNull(client.callTool("get_useful_websites", emptyMap()).structuredContent)
                    permissions.save(permissions.rules.value.mapValues { Access.Always } + ("drop_course" to Access.Always))
                    assertEquals(Access.Block, permissions["drop_course"])
                } finally {
                    client.close()
                }
                session.userId.value = owner.userId
                val signed = assertIs<McpStatus.Running>(service.status.first { it !== connection })
                assertFalse(signed.guest)
                assertEquals(connection.token, signed.token)
                assertEquals(connection.url, signed.url)
                assertEquals(Access.Ask, signed.permissions["drop_course"])
                assertEquals(Access.Always, signed.permissions["search_library_books"])
                signed.permissions.save(mapOf("drop_course" to Access.Block, "get_grades" to Access.Allow))
                session.userId.value = null
                val guest = assertIs<McpStatus.Running>(service.status.first { it !== signed })
                assertTrue(guest.guest)
                assertFalse("get_grades" in guest.permissions.rules.value)
                guest.permissions.save(mapOf("search_library_books" to Access.Block))
                val nextStartup = McpStartup(AppPreferenceRepository(db), store)
                assertEquals(connection.token, nextStartup.restore(0))
                assertEquals(Access.Block, nextStartup.restoredRules["drop_course"])
                assertNull(nextStartup.restoredRules["get_grades"])
                session.userId.value = "other"
                val next = assertIs<McpStatus.Running>(service.status.first { it !== guest })
                assertEquals(Access.Block, next.permissions["drop_course"])
                assertEquals(Access.Allow, next.permissions["get_grades"])
                assertEquals(Access.Block, next.permissions["search_library_books"])
                service.stop()
                assertEquals(McpStatus.Off, service.status.first { it != McpStatus.Stopping })
                assertTrue(store.data.isEmpty())
            }
        } finally {
            service.stop()
            http.close()
            app.close()
            db.close()
        }
    }

    @Test
    fun rememberDeviceTokenOnlyForSavedPortUntilDisabled() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val store = MemoryStore()
        val startup = McpStartup(AppPreferenceRepository(db), store)
        try {
            withTimeout(10_000) {
                val first = DesktopMcp()
                first.start(this, accounts, 0, startup, restore = true) {}
                assertEquals(McpStatus.Off, first.status.first { it != McpStatus.Starting })
                val app = CoroutineScope(Job() + Dispatchers.Default)
                try {
                    first.start(app, accounts, 0, startup) { registerAcademicTools(queries) }
                    val original = assertIs<McpStatus.Running>(first.status.first { it != McpStatus.Starting })
                    original.permissions.save(mapOf("get_next_class" to Access.Allow, "get_exams" to Access.Block,
                        "get_academic_week" to Access.Ask))
                    suspend fun schedule(connection: McpStatus.Running): JsonObject {
                        val http = HttpClient(OkHttp) { install(SSE) }
                        val client = Client(Implementation("test", "1"))
                        try {
                            client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(original.token) })
                            return assertNotNull(client.callTool("get_schedule", emptyMap()).structuredContent)
                        } finally {
                            client.close()
                            http.close()
                        }
                    }
                    val query = async { schedule(original) }
                    first.pending.first { it != null }!!.decision.complete(Decision.Always)
                    val approved = query.await()
                    app.coroutineContext.job.cancelAndJoin()
                    val next = DesktopMcp()
                    next.start(this, accounts, 0, McpStartup(AppPreferenceRepository(db), store), restore = true) { registerAcademicTools(queries) }
                    val restored = assertIs<McpStatus.Running>(next.status.first { it != McpStatus.Starting })
                    assertEquals(original.token, restored.token)
                    assertEquals(Access.Always, restored.permissions["get_schedule"])
                    assertEquals(approved, schedule(restored))
                    assertNull(next.pending.value)
                    assertEquals(Access.Ask, restored.permissions["get_next_class"])
                    assertEquals(Access.Block, restored.permissions["get_exams"])
                    assertEquals(Access.Ask, restored.permissions["get_academic_week"])
                    next.stop()
                    assertEquals(McpStatus.Off, next.status.first { it != McpStatus.Stopping })
                    assertTrue(store.data.isEmpty())
                    assertNull(startup.restore(0))
                    startup.save(DEFAULT_PORT, original.token)
                    assertNull(startup.restore(DEFAULT_PORT + 1))
                    startup.save(DEFAULT_PORT, original.token)
                    assertEquals(original.token, startup.restore(DEFAULT_PORT))
                } finally {
                    app.cancel()
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun alwaysRequiresSuccessfulSaveAndCanBeRevokedAcrossRestarts() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val preferences = AppPreferenceRepository(db)
        val store = MemoryStore()
        val token = "a".repeat(43)
        val key = "drop_course"
        suspend fun restarted(): McpPermissions {
            val startup = McpStartup(preferences, store)
            assertEquals(token, startup.restore(DEFAULT_PORT))
            return McpPermissions(startup).apply {
                register(key, Res.string.drop_course, true, true, ToolGroup.Selection)
                register("select_course", Res.string.select_course, true, true, ToolGroup.Selection)
                set(startup.restoredRules)
            }
        }
        try {
            McpStartup(preferences, store).save(DEFAULT_PORT, token)
            val rules = restarted()
            val expected = rules.rules.value.getValue(key)
            store.writable = false
            assertFailsWith<QueryError> { rules.approve(key, expected, Decision.Always) }
            assertEquals(Access.Ask, rules[key])
            store.writable = true
            rules.approve(key, expected, Decision.Always)
            val restored = restarted()
            assertEquals(Access.Always, restored[key])
            assertEquals(Access.Ask, restored["select_course"])
            restored.save(mapOf(key to Access.Ask))
            assertEquals(Access.Ask, restarted()[key])
            restored.save(mapOf(key to Access.Always))
            restored.save(mapOf(key to Access.Block))
            assertEquals(Access.Block, restarted()[key])
            restored.save(mapOf(key to Access.Allow))
            assertEquals(Access.Ask, restarted()[key])
            // Legacy preferences may restrict tools but may never introduce permanent grants.
            val saved = Json.parseToJsonElement(store.data.values.single()).jsonObject
            store.put(store.data.keys.single(), JsonObject(saved - "rules").toString())
            preferences.set("desktop_mcp_restrictions", buildJsonObject {
                put("id", saved.text("id"))
                putJsonObject("rules") {
                    put(key, "always")
                    put("select_course", "block")
                }
            }.toString())
            val migrated = restarted()
            assertEquals(Access.Ask, migrated[key])
            assertEquals(Access.Block, migrated["select_course"])
        } finally {
            db.close()
        }
    }

    @Test
    fun revokedGrantStopsNextBatchItemEvenIfAllowedAgain() {
        val began = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var submitted = 0
        withService({
            tool(ToolGroup.Selection, "test_batch", "test", approval = Res.string.select_course, write = true) {
                submitted++
                began.complete(Unit)
                resume.await()
                checkAccess()
                submitted++
                saved
            }
        }) { _, connection, http ->
            val client = Client(Implementation("test", "1"))
            try {
                client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(connection.token) })
                val rules = connection.permissions
                rules.set(mapOf("test_batch" to Access.Allow))
                coroutineScope {
                    val request = async { client.callTool("test_batch", emptyMap()) }
                    began.await()
                    rules.set(mapOf("test_batch" to Access.Block))
                    rules.set(mapOf("test_batch" to Access.Allow))
                    resume.complete(Unit)
                    assertEquals(true, request.await().isError)
                    assertEquals(1, submitted)
                }
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun livePortChangeIsReversibleAndPreservesGrants() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val preferences = AppPreferenceRepository(db)
        val store = MemoryStore()
        val service = DesktopMcp()
        val http = HttpClient(OkHttp) { install(SSE) }
        fun socket(port: Int = 0) = ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))
        try {
            withTimeout(15_000) {
                service.start(this, accounts, 0, McpStartup(preferences, store)) { registerAcademicTools(queries) }
                val current = assertIs<McpStatus.Running>(service.status.first { it != McpStatus.Starting })
                val originalPort = URI(current.url).port
                current.permissions.save(mapOf("get_schedule" to Access.Always, "get_exams" to Access.Allow))
                assertEquals(PortChange.Saved, service.changePort(current, originalPort))
                val port = socket().use {
                    assertEquals(PortChange.Failed, service.changePort(current, it.localPort))
                    it.localPort
                }
                store.writable = false
                assertEquals(PortChange.Failed, service.changePort(current, port))
                store.writable = true
                assertSame(current, service.status.value)
                assertNull(preferences.get(PORT_KEY))
                assertEquals(HttpStatusCode.Unauthorized, http.post(current.url).status)
                val before = Client(Implementation("test", "1"))
                try {
                    before.connect(StreamableHttpClientTransport(http, current.url) { bearerAuth(current.token) })
                    coroutineScope {
                        val pending = async { before.callTool("get_next_class", emptyMap()) }
                        val request = assertNotNull(service.pending.first { it != null })
                        assertEquals(PortChange.Busy, service.changePort(current, port))
                        request.decision.complete(Decision.Deny)
                        assertEquals(true, pending.await().isError)
                    }
                } finally {
                    before.close()
                }
                assertEquals(PortChange.Saved, service.changePort(current, port))
                socket(originalPort).close()
                val moved = assertIs<McpStatus.Running>(service.status.value)
                assertEquals(port, URI(moved.url).port)
                assertEquals(current.token, moved.token)
                assertSame(current.permissions, moved.permissions)
                assertEquals(Access.Allow, moved.permissions["get_exams"])
                val startup = McpStartup(preferences, store)
                assertEquals(port.toString(), preferences.get(PORT_KEY))
                assertEquals(current.token, startup.restore(port))
                assertEquals(Access.Always, startup.restoredRules["get_schedule"])
                assertNull(startup.restoredRules["get_exams"])
                val client = Client(Implementation("test", "1"))
                try {
                    client.connect(StreamableHttpClientTransport(http, moved.url) { bearerAuth(current.token) })
                    assertNotNull(client.callTool("get_schedule", emptyMap()).structuredContent)
                } finally {
                    client.close()
                }
                assertEquals(PortChange.Failed, service.changePort(current, originalPort))
                assertEquals(PortChange.Saved, service.changePort(moved, originalPort))
                socket(port).close()
                service.stop()
            }
        } finally {
            service.stop()
            http.close()
            db.close()
        }
    }

    @Test
    fun oneClientKeepsAccessButNeverMixesSavedAccounts() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val fixture = GatewayFixture()
        val vpn = WebVpnSession(MemoryVpnPersistence(), fixture.router, fixture.engine())
        val store = MemoryStore()
        val app = koinApplication {
            modules(AppModule::class)
            modules(module {
                single<AppDatabase> { db }
                single<SecureStore> { store }
                single<WebVpnSession> { vpn }
                single<AcademicAffairs.Auth> { MockAcademicAffairs(0, 0).auth }
                single<ExtracurricularActivity> { MockExtracurricularActivity(0) }
                single<OcrEngine> {
                    object : OcrEngine {
                        override fun isAvailable() = true
                        override suspend fun recognize(image: ByteArray) = "abcd"
                    }
                }
            })
        }
        val service = DesktopMcp()
        val http = HttpClient(OkHttp) { install(SSE) }
        val client = Client(Implementation("test", "1"))
        val session = app.koin.get<SessionManager>()
        try {
            withTimeout(20_000) {
                app.koin.get<DemoModeRepository>().setEnabled(false)
                val scope = app.koin.createScope<DesktopMcpTest>("accounts")
                service.start(this, session.localAccount, 0) { registerAll(scope, it) }
                val start = assertIs<McpStatus.Running>(service.status.first { it != McpStatus.Starting })
                assertTrue(start.guest)
                start.permissions.set(mapOf("add_account" to Access.Allow, "open_login" to Access.Allow))
                client.connect(StreamableHttpClientTransport(http, start.url) { bearerAuth(start.token) })

                suspend fun call(name: String, args: Map<String, String> = emptyMap()): JsonObject {
                    val result = client.callTool(name, args)
                    return assertNotNull(result.structuredContent, "$name: ${result.content}")
                }
                suspend fun add(id: String) {
                    val result = call("add_account", mapOf("userId" to id, "password" to "fixture-$id", "service" to "academic"))
                    assertEquals("signed_in", result.text("status"))
                    assertTrue(result.flag("saved"))
                    assertEquals(id, session.localAccount.first()?.userId)
                    assertEquals(id, db.userDao().activeUser()?.userId)
                }
                val first = "20240000001"
                val second = "20240000002"
                add(first)
                val rules = assertIs<McpStatus.Running>(service.status.value).permissions
                rules.set(listOf("get_saved_accounts", SWITCH_ACCOUNT, LOGOUT, "add_exam", "get_exams")
                    .associateWith { Access.Allow } + ("drop_course" to Access.Block))
                val exam = mapOf("date" to currentLocalDate().toString(), "room" to "A101",
                    "campus" to "guangzhou", "start" to "13:00", "end" to "14:30")
                call("add_exam", exam + ("name" to "甲的考试"))
                add(second)
                call("add_exam", exam + ("name" to "乙的考试"))
                fun onlyExam(result: JsonObject) = result.getValue("exams").jsonArray.single().jsonObject.text("name")
                assertEquals("乙的考试", onlyExam(call("get_exams")))
                val saved = call("get_saved_accounts").getValue("items").jsonArray
                val other = saved.single { !it.jsonObject.flag("current") }.jsonObject.text("reference")
                call(SWITCH_ACCOUNT, mapOf("reference" to other))
                assertEquals(first, session.localAccount.first()?.userId)
                assertEquals("甲的考试", onlyExam(call("get_exams")))
                call(LOGOUT)
                assertTrue(assertIs<McpStatus.Running>(service.status.value).guest)
                assertFalse(client.listTools().tools.any { it.name == "get_exams" })
                assertEquals("signed_in", call("open_login").text("status"))
                assertEquals(first, session.localAccount.first()?.userId)
                assertEquals("甲的考试", onlyExam(call("get_exams")))
                val current = assertIs<McpStatus.Running>(service.status.value)
                assertEquals(start.token, current.token)
                assertEquals(Access.Block, current.permissions["drop_course"])
                service.stop()
            }
        } finally {
            service.stop()
            client.close()
            http.close()
            // Stop both application-scoped account observers before closing the in-memory database.
            for (manager in listOf(session, app.koin.get<SessionManagerImpl>())) {
                val field = manager.javaClass.getDeclaredField("scope").apply { isAccessible = true }
                (field.get(manager) as CoroutineScope).coroutineContext[Job]?.cancelAndJoin()
            }
            vpn.close()
            app.close()
            db.close()
        }
    }

    @Test
    fun switchSavedAccountThroughMcpAndRejectOldReferences() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val base = TimetableTestSession()
        val other = "20260001234"
        base.userId.value = owner.userId
        base.accounts.value = listOf(Account(owner.userId, true), Account(other, false), Account("demo-secret", false, isDemo = true))
        val session = object : SessionManager by base {
            override suspend fun switchAccount(userId: String) { base.userId.value = userId }
            override suspend fun logout() { base.userId.value = null }
        }
        val names = com.chow.pomegranate.repository.AccountNicknameRepository(AppPreferenceRepository(db))
        val service = DesktopMcp()
        val http = HttpClient(OkHttp) { install(SSE) }
        val client = Client(Implementation("test", "1"))
        val screens = mutableListOf<androidx.navigation3.runtime.NavKey>()
        service.navigate = { screens.add(it) }
        try {
            withTimeout(15_000) {
                service.start(this, session.localAccount, 0) { current ->
                    registerLoginTools(session, current, { error("unexpected VPN") }) { error("unexpected verification") }
                    if (current != null) registerAccountTools(session, current, names)
                }
                val start = assertIs<McpStatus.Running>(service.status.first { it != McpStatus.Starting })
                client.connect(StreamableHttpClientTransport(http, start.url) { bearerAuth(start.token) })
                assertEquals(Access.Ask, start.permissions[SWITCH_ACCOUNT])
                start.permissions.save(start.permissions.rules.value.mapValues { Access.Always })
                assertTrue(client.callTool("add_account", mapOf("password" to "rejected")).isError == true)
                assertTrue(screens.isEmpty())
                assertTrue(client.callTool("add_account", emptyMap()).isError == true)
                assertTrue(screens.isEmpty())
                val list = assertNotNull(client.callTool("get_saved_accounts", emptyMap()).structuredContent)
                assertFalse(other in list.toString())
                assertFalse(owner.userId in list.toString())
                assertEquals(2, list.getValue("items").jsonArray.size)
                val ref = list.getValue("items").jsonArray.last().jsonObject.text("reference")
                val args = mapOf("reference" to ref)
                assertNotNull(client.callTool("set_account_nickname", args + ("nickname" to "测试")).structuredContent)
                assertEquals("测试", names.names.first().values.single())
                assertNotNull(client.callTool("delete_account", args).structuredContent)
                assertEquals(AccountConfirmRoute(other), screens.last())
                assertTrue(client.callTool(SWITCH_ACCOUNT, mapOf("reference" to other)).isError == true)
                start.permissions.save(mapOf(SWITCH_ACCOUNT to Access.Block))
                assertTrue(client.callTool(SWITCH_ACCOUNT, args).isError == true)
                assertEquals(owner.userId, base.userId.value)
                start.permissions.save(mapOf(SWITCH_ACCOUNT to Access.Ask))
                coroutineScope {
                    val switch = async { client.callTool(SWITCH_ACCOUNT, args) }
                    val approval = assertNotNull(service.pending.first { it != null })
                    assertEquals(other, approval.detail.single().text("toAccount"))
                    approval.decision.complete(Decision.Always)
                    assertNotNull(switch.await().structuredContent)
                }
                val next = assertIs<McpStatus.Running>(service.status.value)
                assertNotSame(start, next)
                assertEquals(start.token, next.token)
                assertEquals(other, base.userId.value)
                assertEquals(Access.Always, next.permissions[SWITCH_ACCOUNT])
                assertTrue(client.callTool("delete_account", args).isError == true)
                assertFailsWith<QueryError> { start.permissions.save(mapOf(SWITCH_ACCOUNT to Access.Block)) }
                assertNotNull(client.callTool(LOGOUT, emptyMap()).structuredContent)
                val guest = assertIs<McpStatus.Running>(service.status.value)
                assertTrue(guest.guest)
                assertEquals(setOf("open_login", "add_account"), client.listTools().tools.map { it.name }.toSet())
                service.stop()
            }
        } finally {
            service.stop()
            client.close()
            http.close()
            db.close()
        }
    }

    @Test
    fun occupiedPortDoesNotPublishAConnection() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { socket ->
            val service = DesktopMcp()
            withTimeout(8_000) {
                service.start(this, accounts, socket.localPort) { registerAcademicTools(queries) }
                assertEquals(McpStatus.Failed, service.status.first { it != McpStatus.Starting })
            }
        }
    }

    private fun withService(register: McpTools.() -> Unit = { registerAcademicTools(queries) }, block: suspend (DesktopMcp, McpStatus.Running, HttpClient) -> Unit) = runBlocking {
        withTimeout(20_000) {
            val service = DesktopMcp()
            val http = HttpClient(OkHttp) { install(SSE) }
            try {
                service.start(this, accounts, 0) { register() }
                val status = service.status.first { it != McpStatus.Starting }
                block(service, assertIs<McpStatus.Running>(status), http)
            } finally {
                service.stop()
                http.close()
            }
        }
    }

    @Test
    fun academicQueriesRespectPermissionsAndValidateArguments() = withService { service, connection, http ->
        val client = Client(Implementation("pomegranate-test", "1"))
        try {
            client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(connection.token) })
            val tools = client.listTools().tools
            assertEquals(setOf("get_academic_week", "get_schedule", "find_empty_rooms", "get_next_class", "get_exams",
                "get_campus_calendar", "find_study_slots"), tools.map { it.name }.toSet())
            assertTrue(tools.all { it.annotations?.readOnlyHint == true })
            val week = client.callTool("get_academic_week", emptyMap())
            assertEquals(JsonPrimitive(6), week.structuredContent?.get("week"))
            val rules = connection.permissions
            assertEquals(Access.Ask, rules["get_schedule"])
            rules.set(mapOf("get_schedule" to Access.Block))
            assertEquals(true, client.callTool("get_schedule", emptyMap()).isError)
            assertNull(service.pending.value)
            rules.set(mapOf("get_schedule" to Access.Ask))
            val result = coroutineScope {
                val request = async { client.callTool("get_schedule", emptyMap()) }
                val pending = service.pending.first { it != null }!!
                assertFalse(request.isCompleted)
                pending.decision.complete(Decision.Session)
                request.await()
            }
            assertEquals(Access.Allow, rules["get_schedule"])
            assertEquals(Access.Ask, rules["get_exams"])
            assertEquals(result.structuredContent, client.callTool("get_schedule", emptyMap()).structuredContent)
            val schedule = assertNotNull(result.structuredContent)
            assertTrue(schedule.toString().contains("博学楼409"))
            assertFalse(result.toString().contains("private-title"))
            assertFalse(result.toString().contains(owner.userId))

            val args = mapOf("campus" to "guangzhou", "startSection" to 1, "endSection" to 2)
            val rooms = client.callTool("find_empty_rooms", args)
            assertEquals(JsonPrimitive(1), rooms.structuredContent?.get("total"))
            assertTrue(rooms.toString().contains("博学楼409"))
            assertFalse(rooms.toString().contains("private-"))
            val busy = client.callTool("find_empty_rooms", args + ("endSection" to 3))
            assertEquals(JsonPrimitive(0), busy.structuredContent?.get("total"))
            for (bad in listOf(args + ("startSection" to 4), args + ("endSection" to "2"), args + ("campus" to "unknown"))) {
                assertEquals(true, client.callTool("find_empty_rooms", bad).isError)
            }
            for (bad in listOf(mapOf("days" to 8), mapOf("date" to "2026-02-30"), mapOf("userId" to "other"))) {
                assertEquals(true, client.callTool("get_schedule", bad).isError)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectsUnauthenticatedAndBrowserRequestsAndInvalidatesPendingOnAccountChange() = withService { service, connection, http ->
        assertEquals("127.0.0.1", URI(connection.url).host)
        assertEquals(HttpStatusCode.Unauthorized, http.post(connection.url).status)
        assertEquals(HttpStatusCode.Unauthorized, http.post(connection.url) { bearerAuth("wrong") }.status)
        assertEquals(HttpStatusCode.Forbidden, http.post(connection.url) {
            bearerAuth(connection.token)
            header(HttpHeaders.Origin, "https://example.org")
        }.status)
        val client = Client(Implementation("test", "1"))
        try {
            client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(connection.token) })
            coroutineScope {
                val read = async { client.callTool("get_schedule", emptyMap()) }
                val pending = service.pending.first { it != null }!!
                accounts.value = owner.copy(isDemo = true)
                assertEquals(Decision.Deny, pending.decision.await())
                assertEquals(true, read.await().isError)
                val next = assertIs<McpStatus.Running>(service.status.first { it !== connection })
                assertEquals(connection.token, next.token)
                assertEquals(connection.url, next.url)
                assertNull(service.pending.value)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun stoppingAndRestartingReplacesTokenAndLogoutKeepsGuestConnection() = withService { service, connection, http ->
        connection.permissions.set(mapOf("get_schedule" to Access.Allow))
        service.stop()
        assertEquals(McpStatus.Off, service.status.first { it != McpStatus.Stopping && it !is McpStatus.Running })
        coroutineScope {
            service.start(this, accounts, 0) { registerAcademicTools(queries) }
            try {
                val next = assertIs<McpStatus.Running>(service.status.first { it != McpStatus.Starting })
                assertNotEquals(connection.token, next.token)
                assertEquals(Access.Ask, next.permissions["get_schedule"])
                assertEquals(HttpStatusCode.Unauthorized, http.post(next.url) { bearerAuth(connection.token) }.status)
                accounts.value = null
                val guest = assertIs<McpStatus.Running>(service.status.first { it !== next })
                assertTrue(guest.guest)
                assertEquals(next.token, guest.token)
                service.stop()
            } finally {
                service.stop()
            }
        }
    }

    @Test
    fun enrollmentUsesOnlyReturnedClassesAndSeparateApprovals() {
        val session = TimetableTestSession().apply { userId.value = owner.userId }
        val courses = CourseSelectionRepository(MockAcademicAffairs(0, 0) { owner.userId }, session, memoryAcademicSnapshots())
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val preferences = AppPreferenceRepository(db)
        val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), courses)
        try {
            withService({ registerCourseTools(courses, session, owner, workspace) }) { service, connection, http ->
                val client = Client(Implementation("test", "1"))
                try {
                    client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(connection.token) })
                    val permissions = connection.permissions
                    assertEquals(Access.Ask, permissions["select_course"])
                    assertEquals(Access.Ask, permissions["drop_course"])
                    assertEquals(Access.Block, permissions["unknown"])
                    permissions.set(mapOf("search_selectable_courses" to Access.Allow, "get_selected_courses" to Access.Allow))
                    permissions.set(mapOf("set_course_favorite" to Access.Allow, "get_course_favorites" to Access.Allow))
                    val initial = courses.getSelected()
                    val page = client.callTool("search_selectable_courses", mapOf("category" to "General"))
                    val target = assertNotNull(page.structuredContent).getValue("items").jsonArray.map { it.jsonObject }
                        .first { "reference" in it && it.number("remaining") > 0 && it["conflict"] == JsonNull }
                    val args = mapOf("reference" to target.text("reference"))
                    assertEquals(saved, client.callTool("set_course_favorite", args + ("enabled" to true)).structuredContent)
                    val favorite = client.callTool("get_course_favorites", emptyMap()).structuredContent!!
                        .getValue("items").jsonArray.single().jsonObject
                    assertEquals(true, client.callTool("select_course", mapOf("reference" to favorite.text("reference"))).isError)
                    assertEquals(saved, client.callTool("set_course_favorite", mapOf("reference" to favorite.text("reference"), "enabled" to false)).structuredContent)
                    val repeat = listOf(target.text("reference"), target.text("reference"))
                    assertEquals(true, client.callTool("select_course", mapOf("references" to repeat)).isError)
                    assertEquals(true, client.callTool("drop_course", args).isError)
                    assertEquals(true, client.callTool("select_course", args + ("approved" to true)).isError)
                    assertNull(service.pending.value)
                    suspend fun submit(drop: Boolean, ref: Map<String, String>, decision: Decision) = coroutineScope {
                        val request = async { client.callTool(if (drop) "drop_course" else "select_course", ref) }
                        val prompt = service.pending.first { it != null }!!
                        assertEquals(if (drop) Res.string.drop_course else Res.string.select_course, prompt.action)
                        assertEquals(target.text("name"), prompt.detail.single().text("name"))
                        assertEquals(target.text("teacher"), prompt.detail.single().text("teacher"))
                        assertFalse(request.isCompleted)
                        assertTrue(prompt.decision.complete(decision))
                        request.await()
                    }
                    assertEquals(true, submit(false, args, Decision.Deny).isError)
                    assertEquals(initial, courses.getSelected())
                    assertEquals(JsonPrimitive(true), submit(false, args, Decision.Session).structuredContent?.get("success"))
                    assertEquals(true, client.callTool("select_course", args).isError)
                    assertEquals(Access.Allow, permissions["select_course"])
                    assertEquals(Access.Ask, permissions["drop_course"])
                    val added = (courses.getSelected() - initial.toSet()).single()
                    val enrolled = client.callTool("get_selected_courses", emptyMap())
                    val item = assertNotNull(enrolled.structuredContent).getValue("items").jsonArray.map { it.jsonObject }
                        .first { it.text("name") == added.name && it.text("teacher") == added.teacher && it.text("schedule") == added.timeString }
                    val drop = mapOf("reference" to item.text("reference"))
                    assertEquals(true, submit(true, drop, Decision.Deny).isError)
                    assertTrue(added in courses.getSelected())
                    assertEquals(JsonPrimitive(true), submit(true, drop, Decision.Once).structuredContent?.get("success"))
                    assertEquals(initial, courses.getSelected())
                    assertEquals(Access.Ask, permissions["drop_course"])
                    assertEquals(true, client.callTool("drop_course", drop).isError)
                    val available = client.callTool("search_selectable_courses", mapOf("category" to "General"))
                        .structuredContent!!.getValue("items").jsonArray.map { it.jsonObject }
                        .filter { "reference" in it && it.number("remaining") > 0 && it["conflict"] == JsonNull }.take(2)
                    assertEquals(2, available.size)
                    val refs = available.map { it.text("reference") }
                    val batch = client.callTool("select_course", mapOf("references" to refs, "priorities" to listOf(1, 2)))
                    assertEquals(JsonPrimitive(true), batch.structuredContent?.get("success"))
                    assertEquals(2, (courses.getSelected() - initial.toSet()).size)
                    val selected = client.callTool("get_selected_courses", emptyMap()).structuredContent!!
                        .getValue("items").jsonArray.map { it.jsonObject }
                    val dropRefs = available.map { addedCourse ->
                        selected.first { it.text("code") == addedCourse.text("code") && it.text("teacher") == addedCourse.text("teacher") }
                            .text("reference")
                    }
                    permissions.set(mapOf("drop_course" to Access.Block))
                    assertEquals(true, client.callTool("drop_course", mapOf("references" to dropRefs)).isError)
                    assertEquals(2, (courses.getSelected() - initial.toSet()).size)
                    permissions.set(mapOf("drop_course" to Access.Allow))
                    val result = client.callTool("drop_course", mapOf("references" to dropRefs))
                    assertEquals(JsonPrimitive(true), result.structuredContent?.get("success"))
                    assertEquals(initial, courses.getSelected())
                } finally {
                    client.close()
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun productionToolsUseIndependentPermissionsAndLocalStorage() {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        val app = koinApplication {
            modules(AppModule::class)
            modules(module {
                single<AppDatabase> { db }
                single<SecureStore> { MemoryStore() }
                single<SessionManager> { TimetableTestSession().apply { userId.value = owner.userId } }
                single<AcademicAffairs> { MockAcademicAffairs(0, 0) { owner.userId } }
            })
        }
        try {
            withService({ registerAll(app.koin.createScope<DesktopMcpTest>("mcp"), owner) }) { service, connection, http ->
                val client = Client(Implementation("test", "1"))
                try {
                    client.connect(StreamableHttpClientTransport(http, connection.url) { bearerAuth(connection.token) })
                    val tools = client.listTools().tools
                    val rules = connection.permissions.rules.value
                    assertEquals(tools.map { it.name }.toSet(), rules.keys)
                    println("MCP tools: ${rules.size}, writes: ${rules.values.count { it.write }}")
                    assertEquals(setOf("get_saved_accounts", "switch_account", "add_account", "open_login", "logout",
                        "delete_account", "set_account_nickname"), rules.filterValues { it.group == ToolGroup.Accounts }.keys)
                    assertEquals(setOf("switch_account", "add_account", "open_login", "logout", "delete_account",
                        "set_account_nickname", "open_connection_settings", "open_update_check", "open_version_history",
                        "set_vpn_preference", "set_vpn_recording", "set_demo_mode", "select_course", "drop_course", "add_course", "add_exam", "set_class_reminder",
                        "set_exam_reminder", "refresh_academic_data", "set_course_favorite", "set_preference",
                        "save_name_replacement", "delete_name_replacement", "toggle_name_replacement", "import_courses",
                        "edit_course", "remove_course", "import_exams", "edit_exam", "delete_exam", "add_electricity_room",
                        "remove_electricity_room", "select_electricity_room", "set_low_balance_alert"), rules.filterValues { it.write }.keys)
                    assertTrue(rules.values.filter { it.write }.all { it.access == Access.Ask })
                    assertTrue(tools.filter { it.annotations?.openWorldHint == true }.all { rules.getValue(it.name).access == Access.Ask })
                    val exam = mapOf("date" to currentLocalDate().toString(), "name" to "示例考试",
                        "room" to "测试教室", "campus" to "guangzhou", "start" to "13:00", "end" to "14:30")
                    assertEquals(PermissionMode.Default, rules.permissionMode())
                    for (mode in PermissionMode.entries) {
                        val preset = rules.mapValues { mode.access(it.value) }
                        assertEquals(mode, rules.permissionMode(preset))
                        if (mode == PermissionMode.Default) continue
                        for ((name, rule) in rules) {
                            val expected = when {
                                !rule.write || mode == PermissionMode.Full -> Access.Always
                                mode == PermissionMode.ReadOnly -> Access.Block
                                else -> Access.Ask
                            }
                            assertEquals(expected, preset.getValue(name), name)
                        }
                    }
                    val readOnly = rules.mapValues { PermissionMode.ReadOnly.access(it.value) }
                    connection.permissions.set(readOnly)
                    assertTrue(client.callTool("add_exam", exam).isError == true)
                    assertNull(service.pending.value)
                    assertNotNull(client.callTool("get_preferences", emptyMap()).structuredContent)
                    connection.permissions.set(rules.mapValues { PermissionMode.AskBeforeChanges.access(it.value) })
                    coroutineScope {
                        val result = async { client.callTool("add_exam", exam) }
                        val prompt = assertNotNull(service.pending.first { it != null })
                        prompt.decision.complete(Decision.Deny)
                        assertTrue(result.await().isError == true)
                    }
                    connection.permissions.set(mapOf("drop_course" to Access.Block))
                    assertNull(connection.permissions.rules.value.permissionMode())
                    connection.permissions.set(rules.mapValues { it.value.default })
                    assertEquals(true, client.callTool("add_exam", exam + ("permission" to "allow")).isError)
                    assertNull(service.pending.value)
                    connection.permissions.set(mapOf("add_exam" to Access.Allow, "get_exams" to Access.Allow))
                    assertEquals(JsonPrimitive(true), client.callTool("add_exam", exam).structuredContent?.get("saved"))
                    assertEquals(true, client.callTool("add_exam", exam).isError)
                    assertTrue(client.callTool("get_exams", emptyMap()).structuredContent.toString().contains("示例考试"))
                    previewPermissions(rules)
                    connection.permissions.set(rules.mapValues { Access.Allow })
                    suspend fun call(name: String, data: Map<String, Any> = emptyMap()): JsonObject {
                        val result = client.callTool(name, data)
                        return assertNotNull(result.structuredContent, "$name: ${result.content}")
                    }
                    suspend fun ref(name: String) = call(name).getValue("items").jsonArray.single().jsonObject.text("reference")
                    val edit = ref("export_exams")
                    call("edit_exam", exam + mapOf("reference" to edit, "name" to "已修改"))
                    assertEquals(true, client.callTool("delete_exam", mapOf("reference" to edit)).isError)
                    call("delete_exam", mapOf("reference" to ref("export_exams")))
                    call("import_exams", mapOf("items" to listOf(exam)))
                    val course = mapOf("name" to "数据结构", "weeks" to "1-16周", "weekday" to 3, "sections" to listOf(1, 2))
                    assertEquals(true, client.callTool("import_courses", mapOf("items" to listOf(course + ("weekday" to 9)))).isError)
                    call("import_courses", mapOf("items" to listOf(course)))
                    call("edit_course", mapOf("reference" to ref("export_courses"), "note" to "测试"))
                    assertTrue("测试" in call("export_courses").toString())
                    call("remove_course", mapOf("reference" to ref("export_courses")))
                    assertTrue(call("export_courses").getValue("items").jsonArray.isEmpty())
                    assertEquals(true, client.callTool("set_preference", mapOf("desktop_mcp_port" to 19600)).isError)
                    assertEquals(true, client.callTool("set_preference", mapOf("theme" to "dark", "week" to 8)).isError)
                    call("set_preference", mapOf("theme" to "dark"))
                    call("set_preference", mapOf("week" to 8))
                    assertEquals("dark", call("get_preferences").text("theme"))
                    assertEquals(8, call("get_preferences").number("week"))
                    call("set_vpn_preference", mapOf("policy" to "Ask"))
                    val visible = call("get_preferences")
                    assertEquals("Ask", visible.text("vpnPreference"))
                    assertFalse(visible.flag("demoMode"))
                    assertFalse(visible.keys.any { "mcp" in it.lowercase() || "token" in it.lowercase() })
                    assertTrue(tools.none { "mcp" in it.name || "token" in it.name || "password" in it.name })
                    call("save_name_replacement", mapOf("target" to "Course", "source" to "数据结构", "replacement" to "数构"))
                    assertTrue("数构" in call("get_name_replacements").toString())
                    val room = mapOf("room" to "14607")
                    call("add_electricity_room", room)
                    assertTrue("14607" in call("get_electricity_rooms").toString())
                    call("set_low_balance_alert", room + mapOf("enabled" to true, "threshold" to 20))
                    call("set_low_balance_alert", room + ("enabled" to false))
                    call("remove_electricity_room", room)
                    assertTrue(call("get_electricity_rooms").getValue("items").jsonArray.isEmpty())
                    for (key in listOf("grades", "level_grades", "academic_alerts", "academic_program",
                        "exemptions", "graduation_primary", "graduation_minor", "academic_progress", "academic_plan")) {
                        val result = client.callTool("refresh_academic_data", mapOf("data" to key))
                        assertEquals(saved, result.structuredContent, key)
                    }
                    call("get_academic_alerts")
                    call("get_level_grades")
                } finally {
                    client.close()
                }
            }
        } finally {
            app.close()
            db.close()
        }
    }
}
