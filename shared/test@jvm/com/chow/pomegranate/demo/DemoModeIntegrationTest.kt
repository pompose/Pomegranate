package com.chow.pomegranate.demo

import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.Res
import com.chow.pomegranate.login_captcha_invalid
import com.chow.pomegranate.password_required
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.data.local.UserEntity
import com.chow.pomegranate.di.AppModule
import com.chow.pomegranate.repository.AcademicProgramRepository
import com.chow.pomegranate.repository.AcademicSnapshotRepository
import com.chow.pomegranate.repository.CourseSelectionRepository
import com.chow.pomegranate.repository.ElectricityRepository
import com.chow.pomegranate.repository.ElectricityRoomRepository
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.repository.MeterCalendarRepository
import com.chow.pomegranate.repository.NationalHolidayRepository
import com.chow.pomegranate.repository.StudyCatalogRepository
import com.chow.pomegranate.repository.TimetableRepository
import com.chow.pomegranate.network.ConnectionPolicy
import com.chow.pomegranate.network.SavedWebVpnConnection
import com.chow.pomegranate.network.WebVpnPersistence
import com.chow.pomegranate.network.WebVpnLoginRequiredException
import com.chow.pomegranate.network.WebVpnSession
import com.chow.pomegranate.network.WebVpnStage
import com.chow.pomegranate.service.campuscard.CampusCardLogin
import com.chow.pomegranate.service.campuscard.CampusFee
import com.chow.pomegranate.service.campuscard.CampusFeeBalance
import com.chow.pomegranate.service.campuscard.DormLevel
import com.chow.pomegranate.ui.screen.account.AccountBatchDeleteRoute
import com.chow.pomegranate.ui.screen.account.AccountDeleteResult
import com.chow.pomegranate.ui.screen.account.AccountViewModel
import com.chow.pomegranate.ui.screen.campuscard.CampusCardViewModel
import com.chow.pomegranate.ui.screen.electricity.ElectricityViewModel
import com.chow.pomegranate.ui.screen.settings.SettingsViewModel
import com.chow.pomegranate.ui.screen.main.modules.AccountDraft
import com.chow.pomegranate.ui.screen.main.modules.CampusVpnAccountRoute
import com.chow.pomegranate.tool.ocr.OcrEngine
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.plugin.module.dsl.modules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.internal.AuthImpl
import com.chow.pomegranate.service.academic.affairs.internal.SwitchingAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.service.extracurricular.api.ExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.demo.MockExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.internal.SwitchingExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.model.EventState
import com.chow.pomegranate.session.*
import com.chow.pomegranate.vpn.DemoVpnSession
import com.chow.pomegranate.vpn.VpnAccount
import com.chow.pomegranate.vpn.VpnForm
import com.chow.pomegranate.vpn.VpnProfiles
import com.chow.pomegranate.vpn.VpnSite
import com.chow.pomegranate.vpn.VpnState
import com.chow.pomegranate.vpn.VpnStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.nio.file.Files
import kotlin.io.path.deleteIfExists
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class DemoModeIntegrationTest {
    @Test
    fun currentAcademicAccountCanStartWithoutSavingAVpnProfile() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val session = DemoSessionManager(RecordingSessionManager(), MockAcademicAffairs(0, 0), mode, backgroundScope)
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val demo = DemoVpnSession().apply { save(VpnProfiles()) }
            val form = VpnForm(null, session, demo)
            try {
                runCurrent()
                val owner = assertNotNull(session.userId.value)
                assertEquals(owner, form.selectedAccount?.user)
                assertTrue(form.canReuse)
                assertTrue(form.profiles.accounts.isEmpty())
                val address = form.profiles.site.address
                assertTrue(AccountDraft(form, CampusVpnAccountRoute(address)).rememberPassword)
                assertTrue(AccountDraft(form, CampusVpnAccountRoute(address, forConnection = true)).rememberPassword)
                assertFalse(AccountDraft(form, CampusVpnAccountRoute(address, owner)).rememberPassword)
                form.toggleConnection()
                assertTrue(form.connectRequested)
                form.consumeConnectionRequest()
                form.simulateConnection()
                advanceTimeBy(2000)
                assertEquals(VpnStatus.Online, form.connection.status.value)
                assertEquals(owner, session.userId.value)
                assertTrue(demo.profiles(owner).accounts.isEmpty())
            } finally {
                form.viewModelScope.cancel()
                demo.viewModelScope.cancel()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun campusVpnAllowsProfileChangesWhileRunningAndHonorsRapidToggles() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val session = DemoSessionManager(RecordingSessionManager(), MockAcademicAffairs(0, 0), mode, backgroundScope)
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val demo = DemoVpnSession()
            val form = VpnForm(null, session, demo)
            try {
                runCurrent()
                val first = form.selectedAccount!!
                form.simulateConnection()
                val extra = VpnAccount(VpnSite("Other", "example.org"), "third")
                form.save(extra, "temporary") {}
                assertSame(first, form.selectedAccount)
                assertEquals(VpnStatus.Connecting, form.connection.status.value)
                assertNull(extra.password)
                assertEquals("temporary", form.passwordFor(extra))

                val edited = VpnAccount(extra.site.copy(name = "Lab"), extra.user)
                form.save(edited, "temporary", extra) {}
                assertSame(first, form.selectedAccount)
                assertEquals(VpnStatus.Connecting, form.connection.status.value)
                form.choose(edited)
                assertTrue(form.connectRequested)
                assertEquals(VpnStatus.Stopping, form.connection.status.value)
                assertEquals("temporary", form.password.text.toString())
                form.toggleConnection()
                assertFalse(form.connectRequested)
                form.toggleConnection()
                assertTrue(form.connectRequested)
                advanceTimeBy(300)
                assertEquals(VpnStatus.Idle, form.connection.status.value)
                form.consumeConnectionRequest()
                form.simulateConnection()
                advanceTimeBy(2000)
                assertEquals(edited.site, form.connection.activeSite)
                assertEquals(VpnStatus.Online, form.connection.status.value)
                form.connected()
                assertTrue(form.password.text.isEmpty())
                form.save(VpnAccount(VpnSite(), "fourth"), "") {}
                assertSame(edited, form.selectedAccount)
                assertEquals(VpnStatus.Online, form.connection.status.value)
                form.choose(first)
                assertTrue(form.connectRequested)
                advanceTimeBy(300)
                form.consumeConnectionRequest()
                form.simulateConnection()
                advanceTimeBy(2000)
                assertSame(first, form.selectedAccount)
                form.toggleConnection()
                form.toggleConnection()
                form.toggleConnection()
                advanceTimeBy(300)
                assertEquals(VpnStatus.Idle, form.connection.status.value)
                assertFalse(form.connectRequested)
                form.simulateConnection()
                form.delete(first)
                advanceTimeBy(2000)
                assertEquals(VpnStatus.Idle, form.connection.status.value)
                assertFalse(form.connectRequested)
            } finally {
                form.viewModelScope.cancel()
                demo.viewModelScope.cancel()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun demoWebVpnKeepsItsConnectionInMemoryOnly() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val session = DemoSessionManager(RecordingSessionManager(), MockAcademicAffairs(0, 0), mode, backgroundScope)
            assertTrue(session.beginWebVpnForLogin("20250000001", "", saveAccount = true, gatewayOnly = true))
            assertEquals(WebVpnStage.Connected, mode.webVpn.value.stage)
            assertEquals("20250000001", mode.webVpn.value.account)
            mode.setEnabled(false)
            assertEquals(WebVpnStage.Disconnected, mode.webVpn.value.stage)
            assertEquals("", mode.webVpn.value.account)
        }
    }

    @Test
    fun demoProxyRequiresCampusCredentialsWithoutCallingTheRealGateway() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            mode.webVpn.value = mode.webVpn.value.copy(policy = ConnectionPolicy.Proxy)
            val real = RecordingSessionManager()
            val session = DemoSessionManager(real, MockAcademicAffairs(0, 0), mode, backgroundScope)
            val request = LoginRequest("123", target = LoginTarget.SecondClassroom)
            assertFailsWith<WebVpnLoginRequiredException> { session.signIn(request) }
            assertFalse(session.beginWebVpnForLogin("123", ""))
            assertTrue(session.beginWebVpnForLogin("123", "demo"))
            assertEquals(SignInResult.Complete, session.signIn(request))
            assertEquals(WebVpnStage.Connected, mode.webVpn.value.stage)
            assertEquals(0, real.calls)
        }
    }

    @Test
    fun campusVpnSimulatesConnectionsAndAccountsWithoutTouchingTheRealTunnel() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val real = RecordingSessionManager()
            val session = DemoSessionManager(real, MockAcademicAffairs(0, 0), mode, backgroundScope)
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val demo = DemoVpnSession()
            val form = VpnForm(null, session, demo)
            try {
                runCurrent()
                assertEquals(session.userId.value, form.user)
                assertTrue(form.canReuse)
                assertTrue(form.password.text.isEmpty())
                assertEquals(2, form.profiles.accounts.size)
                assertEquals(
                    session.accounts.value.filter { it.target.academic }.map { it.userId },
                    form.suggestions(""),
                )
                assertEquals(
                    listOf("20250000010", "20250000011"),
                    form.suggestions(" 2025000001 "),
                )
                assertTrue("20250000002" in form.suggestions("2025"))
                assertEquals(listOf("20250000004"), form.suggestions("20250000004"))
                assertTrue(form.suggestions("25000").isEmpty())
                assertTrue(form.suggestions("004").isEmpty())
                assertTrue(form.suggestions("20250000003").isEmpty())
                assertTrue(form.suggestions("real-user").isEmpty())
                form.start { _, _, _, _ -> fail("Demo must not start a native tunnel") }
                form.simulateConnection()
                assertEquals(VpnStatus.Connecting, form.connection.status.value)
                demo.stop()
                assertEquals(VpnStatus.Stopping, form.connection.status.value)
                advanceTimeBy(2000)
                assertEquals(VpnStatus.Idle, form.connection.status.value)
                form.choose(form.profiles.accounts.last())
                assertFalse(form.canReuse)
                assertTrue(form.password.text.isNotEmpty())
                form.simulateConnection()
                advanceTimeBy(2000)
                assertEquals(VpnStatus.Online, form.connection.status.value)
                assertEquals(VpnStatus.Idle, VpnState.status.value)
                assertNull(VpnState.activeSite)
                assertTrue(form.connection.traffic.value!!.download > 0)
                val log = form.connection.records
                assertFalse(log.history.value.enabled)
                assertTrue(log.history.value.entries.isEmpty())
                log.enable(true)
                log.watch(true)
                log.refresh?.invoke()
                assertTrue(log.history.value.entries.isNotEmpty())
                assertTrue(VpnState.records.history.value.entries.isEmpty())
                demo.stop(VpnStatus.Paused)
                advanceTimeBy(1000)
                assertEquals(VpnStatus.Paused, form.connection.status.value)
                assertNull(form.connection.traffic.value)
                assertNull(form.connection.activeSite)
                val draft = AccountDraft(form, CampusVpnAccountRoute(form.profiles.site.address, form.user))
                assertFalse(draft.expanded)
                assertTrue(draft.rememberPassword)
                val passwordPrompt = CampusVpnAccountRoute(form.profiles.site.address, form.user, forConnection = true)
                assertFalse(AccountDraft(form, passwordPrompt).rememberPassword)
                draft.name = "Campus"
                assertTrue(draft.password.text.isNotEmpty())
                draft.changeEndpoint(draft.host, "8443")
                assertTrue(draft.password.text.isEmpty())
                assertFalse(draft.rememberPassword)
                assertEquals(8443, draft.site?.port)
                assertTrue(form.password.text.isNotEmpty())
                form.simulateConnection()
                advanceTimeBy(2000)
                assertEquals(VpnStatus.Online, form.connection.status.value)
                demo.stop()
                advanceTimeBy(1000)
                form.choose(form.accounts.first { it.user == session.userId.value })
                val site = VpnSite("Test", "vpn.example.org", 8443)
                val added = VpnAccount(site, "local")
                form.save(added, "") {}
                assertFalse(form.canReuse)
                assertTrue(form.password.text.isEmpty())
                form.simulateConnection()
                advanceTimeBy(2000)
                assertEquals(VpnStatus.Online, form.connection.status.value)
                demo.stop()
                advanceTimeBy(1000)
                form.supplyPassword(added, "temporary", false) {}
                assertTrue(form.connectRequested)
                assertNull(form.profiles.selected?.password)
                form.consumeConnectionRequest()
                assertFalse(form.connectRequested)
                val reopened = VpnForm(null, session, demo)
                try {
                    runCurrent()
                    assertEquals("local", reopened.user)
                    assertTrue(reopened.demo!!.notificationsEnabled)
                    assertEquals(site, reopened.profiles.site)
                    reopened.delete(added)
                    assertEquals(2, reopened.profiles.accounts.size)
                    mode.setEnabled(false)
                    runCurrent()
                    reopened.simulateConnection()
                    assertEquals(VpnStatus.Idle, demo.connection.status.value)
                    assertEquals(0, real.calls)
                } finally {
                    reopened.viewModelScope.cancel()
                }
            } finally {
                form.viewModelScope.cancel()
                demo.viewModelScope.cancel()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun returningToElectricityOnlyShowsANewUpdateOnce() = runTest {
        withDatabase { db ->
            val preferences = AppPreferenceRepository(db)
            val mode = DemoModeRepository(preferences)
            mode.setEnabled(true)
            val store = object : SecureStore {
                override fun get(key: String): String? = null
                override fun put(key: String, value: String) = error("不应写入凭据")
                override fun remove(key: String) = error("不应删除凭据")
            }
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val screen = ElectricityViewModel(
                mode, ElectricityRepository(mode),
                MeterAlertRepository(preferences, store, MeterCalendarRepository(db)),
                ElectricityRoomRepository(preferences),
            )
            try {
                val initial = assertNotNull(screen.uiState.first { it.latestLoaded }.updatedAtMillis)
                assertTrue(screen.consumeTimestamp(initial))
                repeat(3) { assertFalse(screen.consumeTimestamp(initial)) }

                screen.refresh()
                val refreshed = assertNotNull(screen.uiState.first { !it.refreshing }.updatedAtMillis)
                assertFalse(screen.consumeTimestamp(initial))
                assertTrue(screen.consumeTimestamp(refreshed))
                assertFalse(screen.consumeTimestamp(refreshed))
            } finally {
                screen.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun dormUtilitiesUseDemoRoomsAndBalancesWithoutStartingRealSignIn() = runTest {
        withDatabase { db ->
            val preferences = AppPreferenceRepository(db)
            preferences.set(PreferenceKeys.CAMPUS, "1")
            val mode = DemoModeRepository(preferences)
            mode.setEnabled(true)
            var vpnLoads = 0
            val vpn = WebVpnSession(object : WebVpnPersistence {
                override suspend fun load(): SavedWebVpnConnection {
                    vpnLoads++
                    return SavedWebVpnConnection(ConnectionPolicy.Automatic, null, null)
                }

                override suspend fun policy(value: ConnectionPolicy) = Unit
                override suspend fun save(account: String, cookies: String) = Unit
                override suspend fun forget(account: String?, requireRemoval: Boolean) = Unit
            })
            val session = RecordingSessionManager()
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val viewModel = CampusCardViewModel(vpn, session, mode, preferences)
            try {
                val initial = viewModel.uiState.first { !it.busy }
                assertTrue(initial.demo)
                assertEquals(CampusCardLogin.Ready, initial.login)
                assertEquals("佛山校区", initial.selected(DormLevel.Campus)?.name, initial.toString())
                assertEquals(CampusFeeBalance(CampusFee.Electricity, "58.40"), initial.balance)
                assertEquals("205", initial.selection[DormLevel.Room])

                viewModel.selectFee(CampusFee.Water)
                assertEquals(initial.selection, viewModel.uiState.value.selection)
                val foshanWater = viewModel.uiState.first { !it.busy }
                assertEquals(initial.selection, foshanWater.selection)
                assertEquals(CampusFeeBalance(CampusFee.Water, "24.60"), foshanWater.balance)
                assertEquals(initial.balance, foshanWater.feeResults[CampusFee.Electricity]?.balance)
                viewModel.selectFee(CampusFee.Electricity)
                assertFalse(viewModel.uiState.value.busy)
                assertEquals(initial.balance, viewModel.uiState.value.balance)
                assertEquals(foshanWater.balance, viewModel.uiState.value.feeResults[CampusFee.Water]?.balance)

                viewModel.connect()
                val canton = initial.choices.getValue(DormLevel.Campus).first { it.name == "广州校区" }
                viewModel.select(DormLevel.Campus, canton)
                val switched = viewModel.uiState.first { !it.busy }
                assertEquals("广州校区", switched.selected(DormLevel.Campus)?.name)
                assertNull(switched.balance)
                assertTrue(switched.feeResults.isEmpty())
                assertNull(switched.selected(DormLevel.Room))
                assertEquals("1", preferences.get(PreferenceKeys.CAMPUS))
                viewModel.selectFee(CampusFee.Water)
                val cantonWater = viewModel.uiState.first { !it.busy }
                assertEquals(switched.selection, cantonWater.selection)
                assertNull(cantonWater.balance)
                viewModel.select(DormLevel.Building, cantonWater.choices.getValue(DormLevel.Building).single { it.id == "01" })
                val building = viewModel.uiState.first { !it.busy }
                viewModel.select(DormLevel.Room, building.choices.getValue(DormLevel.Room).single { it.id == "302" })
                val nextRoom = viewModel.uiState.first { !it.busy }
                assertEquals(CampusFeeBalance(CampusFee.Water, "12.00"), nextRoom.balance)
                viewModel.selectFee(CampusFee.Electricity)
                val cantonElectricity = viewModel.uiState.first { !it.busy }
                assertEquals(nextRoom.selection, cantonElectricity.selection)
                assertEquals(CampusFeeBalance(CampusFee.Electricity, "26.30"), cantonElectricity.balance)
                assertEquals(nextRoom.balance, cantonElectricity.feeResults[CampusFee.Water]?.balance)
                viewModel.selectFee(CampusFee.Water)
                assertFalse(viewModel.uiState.value.busy)
                viewModel.refresh()
                runCurrent()
                assertTrue(viewModel.uiState.value.refreshing)
                assertEquals(nextRoom.balance, viewModel.uiState.value.balance)
                val refreshed = viewModel.uiState.first { !it.busy }
                assertFalse(refreshed.refreshing)
                assertEquals(nextRoom.selection, refreshed.selection)
                assertEquals(nextRoom.balance, refreshed.balance)
                val reopened = CampusCardViewModel(vpn, session, mode, AppPreferenceRepository(db))
                try {
                    val restored = reopened.uiState.first { !it.busy }
                    assertEquals(nextRoom.selection, restored.selection)
                    assertEquals(CampusFeeBalance(CampusFee.Electricity, "26.30"), restored.balance)
                    assertEquals("1", preferences.get(PreferenceKeys.CAMPUS))
                } finally {
                    reopened.viewModelScope.cancel()
                }
                assertEquals(0, vpnLoads)
                assertEquals(0, session.calls)

                mode.setEnabled(false)
                val live = viewModel.uiState.first { !it.demo && !it.busy }
                assertNull(live.login)
                assertNull(live.balance)
                assertTrue(live.feeResults.isEmpty())
                assertTrue(live.selection.isEmpty())
            } finally {
                viewModel.viewModelScope.cancel()
                vpn.close()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun koinResolvesSettingsRepositoriesAndTheSameMockInstance() = runTest {
        withDatabase { db ->
            val app = koinApplication {
                modules(AppModule::class)
                modules(module {
                    single<AppDatabase> { db }
                    single<SecureStore> {
                        object : SecureStore {
                            override fun get(key: String): String? = null
                            override fun put(key: String, value: String) =
                                error("演示模式不应保存真实凭据")

                            override fun remove(key: String) = error("演示模式不应删除真实凭据")
                        }
                    }
                    single<OcrEngine> {
                        object : OcrEngine {
                            override suspend fun recognize(image: ByteArray) =
                                error("演示模式无需识别验证码")

                            override fun isAvailable() = false
                        }
                    }
                    single<MockAcademicAffairs> { MockAcademicAffairs(0, 0) }
                })
            }
            var session: SessionManager? = null
            try {
                val koin = app.koin
                koin.get<DemoModeRepository>().setEnabled(true)
                session = koin.get<SessionManager>()
                assertTrue(session is DemoSessionManager)
                val academic = koin.get<AcademicAffairs>()
                assertTrue(academic is SwitchingAcademicAffairs)
                val extracurricular = koin.get<ExtracurricularActivity>()
                assertTrue(extracurricular is SwitchingExtracurricularActivity)
                assertEquals(
                    MockExtracurricularActivity.USER_ID,
                    extracurricular.achievement.getTranscript().userId
                )
                // 真实会话使用独立认证客户端，不允许被演示认证污染。
                assertIs<AuthImpl>(koin.get<AcademicAffairs.Auth>())
                koin.get<SettingsViewModel>().viewModelScope.cancel()
                session.autoLogin()
                assertEquals(false, session.awaitLogin())
                assertEquals(
                    MockAcademicAffairs.USER_ID,
                    koin.get<AcademicProgramRepository>().getAcademicProgram().userId
                )
                val semester = Semester.now()
                val previous = semester.previous()
                val demoAccount = assertNotNull(session.localAccount.first())
                assertTrue(demoAccount.isDemo)
                val _ = session.userId.first { it == demoAccount.userId }
                val _ = session.state.first { it == SessionState.Active }
                val timetables = koin.get<TimetableRepository>()
                val demoTimetable = timetables.getTimetable(previous)
                val realAccount = demoAccount.copy(isDemo = false)
                val realTimetable = demoTimetable.copy(note = "Real account snapshot")
                koin.get<AcademicSnapshotRepository>().save(
                    realAccount, "personal_timetable:$previous", Timetable.serializer(), realTimetable,
                )
                assertEquals(demoTimetable, timetables.readSaved(demoAccount, previous))
                timetables.deleteSaved(demoAccount, previous)
                assertNull(timetables.readSaved(demoAccount, previous))
                assertEquals(realTimetable, timetables.readSaved(realAccount, previous))
                assertEquals(semester, academic.enrollment.getCampusCalendar(semester).semester)
                assertTrue(academic.enrollment.getExemption(semester).items.isNotEmpty())
                assertTrue(academic.academic.getAcademicAlert().items.isNotEmpty())
                val report = academic.academic.getGraduationAudit().items.single().reportUrlString
                assertTrue(
                    academic.academic.getGraduationAuditReport(report).decodeToString()
                        .startsWith("%PDF-")
                )
                assertTrue(
                    koin.get<StudyCatalogRepository>().myEvents(EventState.Enrolled).isNotEmpty()
                )
                assertTrue(
                    koin.get<NationalHolidayRepository>().cached(2026)?.days.orEmpty().isNotEmpty()
                )
                val courses = koin.get<CourseSelectionRepository>()
                val course = courses.search("人工智能").single()
                assertTrue(courses.select(course.id).isSuccess)
                assertTrue(
                    koin.get<MockAcademicAffairs>().courseSystem.getSelectedCourses()
                        .any { it.id == course.id })
            } finally {
                // 应用单例持有进程级观察者；测试结束前停止，避免在数据库关闭后继续查询。
                listOfNotNull(
                    session,
                    app.koin.getOrNull<SessionManagerImpl>()
                ).forEach { manager ->
                    val field =
                        manager.javaClass.getDeclaredField("scope").apply { isAccessible = true }
                    (field.get(manager) as CoroutineScope).coroutineContext[Job]?.cancelAndJoin()
                }
                app.close()
            }
        }
    }

    @Test
    fun extracurricularSwitchesCapturedModulesWithoutTouchingRealServiceInDemo() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            val demo = MockExtracurricularActivity(0)
            var realCalls = 0
            val real = object : ExtracurricularActivity {
                override val auth = object : ExtracurricularActivity.Auth {
                    override suspend fun login(userId: String, password: String): String {
                        realCalls++; return "real-session"
                    }

                    override fun restore(userId: String, sessionId: String) {
                        realCalls++
                    }
                }
                override val achievement = object : ExtracurricularActivity.Achievement {
                    override suspend fun getTranscript() =
                        demo.achievement.getTranscript().copy(userId = "real-user")
                            .also { realCalls++ }

                    override suspend fun getTranscriptLogs() =
                        demo.achievement.getTranscriptLogs().also { realCalls++ }
                }
                override val activity = object : ExtracurricularActivity.Activity {
                    override suspend fun getEvents(page: Int) =
                        demo.activity.getEvents(page).also { realCalls++ }

                    override suspend fun getMyEvents(state: EventState, page: Int) =
                        demo.activity.getMyEvents(state, page).also { realCalls++ }

                    override suspend fun getEvent(id: Int) =
                        demo.activity.getEvent(id).also { realCalls++ }
                }
            }
            val router = SwitchingExtracurricularActivity(real, demo, mode)
            val achievement = router.achievement
            val activity = router.activity
            val auth = router.auth
            mode.setEnabled(true)
            assertEquals(MockExtracurricularActivity.SESSION_ID, auth.login("", ""))
            auth.restore("ignored", "ignored")
            assertEquals(MockExtracurricularActivity.USER_ID, achievement.getTranscript().userId)
            assertTrue(achievement.getTranscriptLogs().items.isNotEmpty())
            assertTrue(activity.getMyEvents(EventState.Finished).isNotEmpty())
            assertEquals(
                activity.getEvents().first().id,
                activity.getEvent(activity.getEvents().first().id).id
            )
            assertEquals(0, realCalls)
            mode.setEnabled(false)
            assertEquals("real-user", achievement.getTranscript().userId)
            achievement.getTranscriptLogs()
            activity.getEvents()
            activity.getMyEvents(EventState.Finished)
            activity.getEvent(1001)
            assertEquals("real-session", auth.login("account", "password"))
            auth.restore("account", "session")
            assertEquals(7, realCalls)
        }
    }

    @Test
    fun switchRoutesPreviouslyCapturedModulesAndRemembersMode() = runTest {
        withDatabase { db ->
            val preferences = AppPreferenceRepository(db)
            val mode = DemoModeRepository(preferences)
            val demo = MockAcademicAffairs(0, 0)
            val real = object : AcademicAffairs by demo {
                override val enrollment = object : AcademicAffairs.Enrollment by demo.enrollment {
                    override suspend fun getTimetable(semester: Semester) =
                        demo.enrollment.getTimetable(semester).copy(userId = "real-user")
                }
                override val academic = object : AcademicAffairs.Academic by demo.academic {
                    override suspend fun getAcademicProgram() =
                        demo.academic.getAcademicProgram().copy(userId = "real-user")
                }
            }
            val router = SwitchingAcademicAffairs(real, demo, mode)
            val enrollment = router.enrollment
            val academic = router.academic
            assertFalse(mode.isEnabled())
            assertEquals("real-user", enrollment.getTimetable(Semester.now()).userId)
            mode.setEnabled(true)
            assertTrue(DemoModeRepository(preferences).isEnabled())
            assertEquals(
                MockAcademicAffairs.USER_ID,
                enrollment.getTimetable(Semester.now()).userId
            )
            assertEquals(MockAcademicAffairs.USER_ID, academic.getAcademicProgram().userId)
            mode.setEnabled(false)
            assertFalse(DemoModeRepository(preferences).isEnabled())
            assertEquals("real-user", academic.getAcademicProgram().userId)
        }
    }

    @Test
    fun batchConfirmationDeduplicatesAndReportsProtectedAccountsForRetry() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val real = RecordingSessionManager()
            val session = DemoSessionManager(real, MockAcademicAffairs(0, 0), mode, backgroundScope)
            runCurrent()
            val (first, second, third) = session.accounts.value
            val route = AccountBatchDeleteRoute(listOf(second.userId, third.userId, second.userId), true)
            session.switchAccount(second.userId)
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val model = AccountViewModel(session)
            try {
                val results = mutableListOf<AccountDeleteResult>()
                model.deleteSelected(route) { results.add(it) }
                model.deleteSelected(route) { results.add(it) }
                runCurrent()
                assertEquals(listOf(AccountDeleteResult(1, listOf(second.userId))), results)
                assertEquals(second.userId, session.userId.value)
                assertTrue(session.accounts.value.any { it.userId == first.userId })
                assertTrue(session.accounts.value.none { it.userId == third.userId })
                assertFalse(model.deleting.value)
                assertEquals(0, real.calls)
            } finally {
                model.viewModelScope.cancel()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun deletingDemoAccountsNeverTouchesRealAccountsAndCanRecoverFromEmpty() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val real = RecordingSessionManager()
            val session = DemoSessionManager(real, MockAcademicAffairs(0, 0), mode, backgroundScope)
            runCurrent()
            val active = session.accounts.value.first().userId
            assertFalse(session.deleteSavedAccount(active, isDemo = true))
            assertFalse(session.deleteSavedAccount(active, isDemo = false, allowActive = true))
            session.deleteAccount(active)
            runCurrent()
            assertTrue(session.userId.value != null && session.userId.value != active)
            session.logout()
            runCurrent()
            for (account in session.accounts.value) {
                assertTrue(session.deleteSavedAccount(account.userId, isDemo = true))
            }
            runCurrent()
            assertTrue(session.accounts.value.isEmpty())
            assertTrue(session.isDemoMode)
            session.signIn(LoginRequest("001", "demo"))
            runCurrent()
            assertEquals("001", session.accounts.value.single().userId)
            mode.setEnabled(false)
            assertFalse(session.deleteSavedAccount("001", isDemo = true))
            assertEquals(0, real.calls)
        }
    }

    @Test
    fun demoLoginChecksManualCaptchaAndKeepsServicesSeparateUntilBothSignIn() = runTest {
        withDatabase { db ->
            val mode = DemoModeRepository(AppPreferenceRepository(db))
            mode.setEnabled(true)
            val real = RecordingSessionManager()
            val session = DemoSessionManager(real, MockAcademicAffairs(0, 0), mode, backgroundScope)
            session.logout()
            val id = "12345"
            val second = LoginRequest(id, target = LoginTarget.SecondClassroom)
            session.signIn(second)
            runCurrent()
            assertEquals(SessionState.Inactive, session.state.value)
            assertEquals(SessionState.Active, session.secondClassroomState.value)
            assertNull(session.awaitLogin())
            assertEquals(false, session.awaitSecondClassroomLogin())

            val owner = LocalAccount(id, isDemo = true)
            session.updateSavedPassword(owner, LoginTarget.SecondClassroom, "demo")
            assertFailsWith<SessionExpiredException> {
                session.updateSavedPassword(owner, LoginTarget.Academic, "demo")
            }
            assertFailsWith<SessionExpiredException> {
                session.updateSavedPassword(LocalAccount(id), LoginTarget.SecondClassroom, "demo")
            }
            val missing = assertFailsWith<LoginInputException> { session.signIn(LoginRequest(id)) }
            assertEquals(Res.string.password_required, missing.messageResource)
            val invalid = assertFailsWith<LoginException> {
                session.signIn(LoginRequest(id, "test", captcha = "0000"))
            }
            assertEquals(Res.string.login_captcha_invalid, invalid.messageResource)
            assertNull(session.awaitLogin())
            session.signIn(LoginRequest(id, "test", captcha = "1234"))
            session.logout()
            session.switchAccount(id)
            runCurrent()
            assertEquals(LoginTarget.Both, session.accounts.value.single { it.userId == id }.target)
            assertEquals(SessionState.Active, session.state.value)
            assertEquals(SessionState.Active, session.secondClassroomState.value)
            assertEquals(SignInResult.Complete, session.signIn(LoginRequest(id)))
            assertEquals(0, real.calls)
            assertTrue(db.userDao().users().isEmpty())
        }
    }

    @Test
    fun numericDemoAccountsAreIsolatedAndOnlyRememberedInMemory() = runTest {
        withDatabase { db ->
            val preferences = AppPreferenceRepository(db)
            val mode = DemoModeRepository(preferences)
            mode.setEnabled(true)
            val real = RecordingSessionManager()
            val academic = MockAcademicAffairs(0, 0) { mode.demoDataOwner }
            val second = MockExtracurricularActivity(0) { mode.demoDataOwner }
            val session = DemoSessionManager(real, academic, mode, backgroundScope)
            runCurrent()
            val presets = session.accounts.value.map { it.userId }
            assertEquals(12, presets.distinct().size)
            assertTrue(presets.all { it.length == 11 && it.all(Char::isDigit) })
            val saved = "00123456789"
            session.signIn(LoginRequest(saved, "demo"))
            session.signIn(LoginRequest(saved))
            runCurrent()
            assertEquals(saved, session.userId.value)
            assertEquals(13, session.accounts.value.size)
            assertEquals(saved, academic.enrollment.getTimetable(Semester.now()).userId)
            assertEquals(saved, academic.academic.getAcademicProgram().userId)
            assertEquals(saved, second.achievement.getTranscript().userId)
            session.signIn(LoginRequest("123", "demo", saveAccount = false))
            runCurrent()
            assertEquals("123", session.userId.value)
            assertTrue(session.accounts.value.none { it.userId == "123" })
            session.switchAccount(saved)
            runCurrent()
            assertTrue(session.accounts.value.none { it.userId == "123" })
            assertEquals(saved, session.userId.value)
            session.logout()
            runCurrent()
            assertTrue(session.accounts.value.any { it.userId == saved })
            val restarted = DemoSessionManager(real, MockAcademicAffairs(0, 0), DemoModeRepository(preferences), backgroundScope)
            restarted.autoLogin()
            runCurrent()
            assertEquals(presets, restarted.accounts.value.map { it.userId })
            assertEquals(0, real.calls)
        }
    }

    @Test
    fun persistedDemoNeverUsesRealSessionAndExitingRestoresAccount() = runTest {
        withDatabase { db ->
            val user = UserEntity("real-user", "", "", true, 0L)
            db.userDao().save(user)
            val preferences = AppPreferenceRepository(db)
            DemoModeRepository(preferences).setEnabled(true)
            // 模拟应用重启：重新读取已保存的开关，不先发起真实自动登录。
            val mode = DemoModeRepository(preferences)
            val real = RecordingSessionManager()
            val session = DemoSessionManager(real, MockAcademicAffairs(0, 0), mode, backgroundScope)
            session.autoLogin()
            assertEquals(false, session.awaitLogin())
            session.refresh()
            session.login(MockAcademicAffairs.USER_ID, "ignored", "ignored", "")
            runCurrent()
            assertEquals(0, real.calls)
            assertEquals(SessionState.Active, session.state.value)
            assertEquals(MockAcademicAffairs.USER_ID, session.userId.value)
            assertEquals(12, session.accounts.value.size)
            assertTrue(session.accounts.value.all { it.isDemo })
            assertEquals(
                MockAcademicAffairs.USER_ID,
                session.accounts.value.single { it.isActive }.userId
            )
            session.accounts.value.forEach { account ->
                assertFalse(session.deleteSavedAccount(account.userId, isDemo = false, allowActive = true))
            }
            val otherDemo = session.accounts.value.last { it.target == LoginTarget.SecondClassroom }.userId
            session.switchAccount(otherDemo)
            runCurrent()
            assertEquals(otherDemo, session.userId.value)
            assertEquals(otherDemo, session.accounts.value.first().userId)
            assertTrue(session.accounts.value.first().isActive)
            assertEquals(0, real.calls)
            assertFailsWith<IllegalStateException> { session.deleteAccount("real-user") }
            assertFailsWith<IllegalStateException> { session.switchAccount("real-user") }
            assertEquals(user, db.userDao().user("real-user"))
            // 退出演示账号保留演示模式和所有可选账号。
            session.logout()
            session.autoLogin()
            runCurrent()
            assertTrue(mode.isEnabled())
            assertEquals(null, session.userId.value)
            assertEquals(null, session.localAccount.first())
            assertEquals(SessionState.Inactive, session.state.value)
            assertEquals(SessionState.Inactive, session.secondClassroomState.value)
            assertEquals(null, session.awaitLogin())
            assertEquals(null, session.awaitSecondClassroomLogin())
            assertEquals(12, session.accounts.value.size)
            assertTrue(session.accounts.value.all { it.isDemo && !it.isActive })
            assertEquals(otherDemo, session.accounts.value.single { it.isLastUsed }.userId)
            assertEquals(0, real.calls)

            session.switchAccount(otherDemo)
            runCurrent()
            assertEquals(otherDemo, session.userId.value)
            assertEquals(SessionState.Inactive, session.state.value)
            assertEquals(SessionState.Active, session.secondClassroomState.value)
            assertEquals(LocalAccount(otherDemo, isDemo = true), session.localAccount.first())
            session.logout()
            assertEquals(SignInResult.Complete, session.signIn(LoginRequest(MockAcademicAffairs.USER_ID)))
            runCurrent()
            assertEquals(MockAcademicAffairs.USER_ID, session.userId.value)
            session.logout()
            runCurrent()
            // 只有主动关闭演示模式才恢复真实会话。
            mode.setEnabled(false)
            runCurrent()
            assertFalse(mode.isEnabled())
            assertFailsWith<IllegalStateException> { session.deleteAccount(otherDemo) }
            assertEquals(0, real.calls)
            assertEquals("real-user", session.userId.value)
            assertEquals(real.accounts.value, session.accounts.value)
            session.autoLogin()
            assertEquals(1, real.calls)
        }
    }
}

private suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
    val file = Files.createTempFile("pomegranate-demo-test-", ".db")
    val db = Room.databaseBuilder<AppDatabase>(file.toString())
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    try {
        block(db)
    } finally {
        db.close(); file.deleteIfExists()
    }
}

private class RecordingSessionManager : SessionManager {
    override suspend fun signIn(request: com.chow.pomegranate.session.LoginRequest): SignInResult {
        calls++
        return SignInResult.Complete
    }

    var calls = 0
    override val userId = MutableStateFlow<String?>("real-user")
    override val state = MutableStateFlow<SessionState>(SessionState.Active)
    override val accounts = MutableStateFlow(listOf(Account("real-user", true)))
    override suspend fun getCaptcha(): ByteArray {
        calls++; return byteArrayOf()
    }

    override suspend fun login(
        userId: String,
        password: String,
        secondClassroomPassword: String,
        captcha: String
    ) {
        calls++
    }

    override suspend fun autoLogin() {
        calls++
    }

    override suspend fun switchAccount(userId: String) {
        calls++
    }

    override suspend fun deleteAccount(userId: String) {
        calls++
    }

    override suspend fun refresh() {
        calls++
    }

    override suspend fun logout() {
        calls++
    }

    override suspend fun awaitLogin(): Boolean {
        calls++; return false
    }
}
