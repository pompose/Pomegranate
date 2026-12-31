package com.chow.pomegranate.ui.screen.login

import com.chow.pomegranate.Res
import com.chow.pomegranate.password_required
import com.chow.pomegranate.captcha_load_failed
import com.chow.pomegranate.second_classroom_sign_in_partial
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.login_captcha_invalid
import com.chow.pomegranate.login_captcha_manual_entry_required
import com.chow.pomegranate.login_failed
import com.chow.pomegranate.network.ConnectionPolicy
import com.chow.pomegranate.network.GatewayFixture
import com.chow.pomegranate.network.MemoryVpnPersistence
import com.chow.pomegranate.network.NetworkService
import com.chow.pomegranate.network.WebVpnLoginRequiredException
import com.chow.pomegranate.network.WebVpnSession
import com.chow.pomegranate.network.WebVpnStage
import com.chow.pomegranate.second_classroom_login_missing_session
import com.chow.pomegranate.session.*
import com.chow.pomegranate.webvpn_credentials_required
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var gateway: GatewayFixture
    private lateinit var vpn: WebVpnSession
    private lateinit var vpnPersistence: MemoryVpnPersistence

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(dispatcher)
        gateway = GatewayFixture(expectedUserId = "20240000001")
        vpnPersistence = MemoryVpnPersistence()
        vpn = WebVpnSession(vpnPersistence, gateway.router, gateway.engine(dispatcher))
    }

    @AfterTest
    fun teardown() {
        vpn.close()
        Dispatchers.resetMain()
    }

    @Test
    fun campusWaitsForTunnelBeforeSignInAndNeverFallsThroughOnDenial() = runTest {
        val session = FakeLoginSession()
        val model = LoginViewModel(session, vpn)
        model.connectionChanged(waitingForCampus = true)
        model.refreshCaptcha()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, session.captchaRequests)
        var allow = false
        var finished = false
        val start: suspend (String, String) -> Boolean = { id, password ->
            assertNull(session.request)
            assertEquals("123", id)
            assertEquals("typed", password)
            allow
        }
        fun submit() = model.login(" 123 ", "typed", "second", "", saveAccount = false, connectCampus = start) {
            finished = true
        }
        submit()
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(session.request)
        assertFalse(model.isLoggingIn.value)
        assertFalse(finished)
        allow = true
        submit()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(finished)
        assertEquals(LoginRequest("123", "typed", "second", saveAccount = false), session.request)
        assertNull(session.vpnCredentials)
    }

    @Test
    fun demoAndRealSignInRequireAPasswordForANewAcademicAccount() = runTest {
        for (demo in listOf(false, true)) {
            val session = FakeLoginSession().apply {
                accounts.value = listOf(Account("20250000001", true, isDemo = demo))
            }
            val model = LoginViewModel(session, vpn)
            model.login("01234", "", "", "") { error("Missing password") }
            dispatcher.scheduler.advanceUntilIdle()
            assertNull(session.request)
            assertEquals(Res.string.password_required, model.errors.first().message)
            model.login("01234", "test", "", "", saveAccount = false) {}
            dispatcher.scheduler.advanceUntilIdle()
            assertEquals(LoginRequest("01234", "test", saveAccount = false), session.request)
        }
    }

    @Test
    fun gatewayOnlyLoginNeverRequestsAcademicCaptchaOrSignsInToOtherServices() = runTest {
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        assertFailsWith<WebVpnLoginRequiredException> {
            vpn.fallback(NetworkService.CampusCard)
        }
        model.connectionChanged(LoginTarget.Academic, gatewayOnly = true)
        model.login("20240000001", "campus-password", "", "") { error("OTP is still required") }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(model.isVerifyingWebVpn.value)
        var completed = false
        model.submitWebVpnVerification("123456") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(completed)
        assertEquals(0, session.captchaRequests)
        assertNull(session.request)
        assertEquals(setOf(NetworkService.CampusCard), vpn.state.value.automaticProxyServices)
    }

    @Test
    fun recreatingLoginWithTheSameConnectionKeepsTheCurrentChallenge() = runTest {
        val session = FakeLoginSession()
        val model = LoginViewModel(session, vpn)
        val direct = LoginConnection(LoginTarget.Both, false, false, ConnectionPolicy.Direct, false, 0)
        model.updateConnection(direct)
        model.setManualCaptcha(true)
        dispatcher.scheduler.advanceUntilIdle()
        val image = assertIs<LoginCaptcha.Image>(model.captcha.value)
        model.captchaInput.edit { append("1234") }
        model.updateConnection(direct.copy())
        dispatcher.scheduler.advanceUntilIdle()
        assertSame(image, model.captcha.value)
        assertEquals("1234", model.captchaInput.text.toString())
        assertEquals(1, session.captchaRequests)

        model.updateConnection(direct.copy(revision = 1))
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("", model.captchaInput.text.toString())
        assertNotSame(image, model.captcha.value)
        assertEquals(2, session.captchaRequests)
    }

    @Test
    fun captchaPreviewLoadsOnlyWhileManualEntryIsOpen() = runTest {
        val session = FakeLoginSession()
        val model = LoginViewModel(session, vpn)
        model.connectionChanged(LoginTarget.SecondClassroom)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, session.captchaRequests)
        model.connectionChanged(LoginTarget.Both)
        dispatcher.scheduler.advanceUntilIdle()
        assertFalse(model.manualCaptcha.value)
        assertEquals(0, session.captchaRequests)
        model.setManualCaptcha(true)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, session.captchaRequests)
        model.connectionChanged()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, session.captchaRequests)
        model.setManualCaptcha(false)
        assertEquals(LoginCaptcha.Idle, model.captcha.value)
        model.connectionChanged()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, session.captchaRequests)
    }

    @Test
    fun automaticLoginCancelsPendingCaptchaPreviewAndSubmitsOnlyOnce() = runTest {
        val session = FakeLoginSession()
        val model = LoginViewModel(session, vpn)
        model.setManualCaptcha(true)
        assertEquals(LoginCaptcha.Loading, model.captcha.value)

        var completions = 0
        repeat(2) {
            model.login("123", "password", "second", "") { completions++ }
        }
        assertTrue(model.isLoggingIn.value)
        assertEquals(LoginCaptcha.Idle, model.captcha.value)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, completions)
        assertEquals(LoginRequest("123", "password", "second"), session.request)
        assertEquals(LoginCaptcha.Idle, model.captcha.value)
    }

    @Test
    fun captchaDownloadErrorsKeepDetailsAndAllowRetry() = runTest {
        val session = FakeLoginSession().apply { captchaFailure = IllegalStateException("连接中断") }
        val model = LoginViewModel(session, vpn)
        model.setManualCaptcha(true)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginError(Res.string.captcha_load_failed, "连接中断"), model.errors.first())
        assertTrue(model.manualCaptcha.value)
        assertEquals(LoginCaptcha.Failed, model.captcha.value)
        session.captchaFailure = null
        model.refreshCaptcha()
        assertEquals(LoginCaptcha.Loading, model.captcha.value)
        dispatcher.scheduler.advanceUntilIdle()
        assertIs<LoginCaptcha.Image>(model.captcha.value)
    }

    @Test
    fun partialSignInAndSaveFailureAreReportedTogether() = runTest {
        val session = FakeLoginSession().apply {
            result = SignInResult.SecondClassroomFailed(IllegalStateException("二课失败"), saveFailed = true)
        }
        val model = LoginViewModel(session, vpn)
        model.login("123", "password", "", "") { error("Must stay on the retry form") }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginError(Res.string.second_classroom_sign_in_partial, "二课失败", accountNotSaved = true), model.errors.first())
        assertEquals("123", model.retryUserId.value)
    }

    @Test
    fun failedRecognitionOpensManualEntryButUnrelatedFailuresDoNot() = runTest {
        val session = FakeLoginSession().apply { fail = true }
        val model = LoginViewModel(session, vpn)
        fun submit() = model.login("123", "password", "", "") { error("Must not succeed") }
        submit()
        dispatcher.scheduler.advanceUntilIdle()
        assertFalse(model.manualCaptcha.value)
        assertEquals(0, session.captchaRequests)

        assertEquals(Res.string.login_failed, model.errors.first().message)
        session.failure = LoginException(Res.string.login_captcha_manual_entry_required)
        submit()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(model.manualCaptcha.value)
        assertEquals(LoginError(Res.string.login_captcha_manual_entry_required), model.errors.first())
        assertEquals(1, session.captchaRequests)
        model.connectionChanged(LoginTarget.SecondClassroom)
        assertFalse(model.manualCaptcha.value)
        assertEquals(LoginCaptcha.Idle, model.captcha.value)
    }

    @Test
    fun incorrectManualCodeRefreshesTheImageAndCanReturnToAutomaticEntry() = runTest {
        val session = FakeLoginSession().apply { failure = LoginException(Res.string.login_captcha_invalid) }
        val model = LoginViewModel(session, vpn)
        model.setManualCaptcha(true)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(model.manualCaptcha.value)
        val submittedImage = assertIs<LoginCaptcha.Image>(model.captcha.value)
        model.login("123", "password", "second", "9999") { error("Must not succeed") }
        assertSame(submittedImage, model.captcha.value)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(model.manualCaptcha.value)
        assertEquals(LoginError(Res.string.login_captcha_invalid), model.errors.first())
        assertEquals(2, session.captchaRequests)
        assertNotSame(submittedImage, model.captcha.value)
        model.setManualCaptcha(false)
        assertFalse(model.manualCaptcha.value)
        assertEquals(LoginCaptcha.Idle, model.captcha.value)
        session.failure = null
        var completed = false
        model.login("123", "password", "second", "") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(completed)
        assertEquals("", session.request?.captcha)
        assertEquals("second", session.request?.secondClassroomPassword)
    }

    @Test
    fun secondClassroomRequiresNoAcademicPasswordOrCaptchaAndForwardsSaveChoice() = runTest {
        val session = FakeLoginSession()
        val model = LoginViewModel(session, vpn)
        model.connectionChanged(LoginTarget.SecondClassroom)
        var completed = false
        model.login("20240000001", "", "second", "", saveAccount = false) { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(completed)
        assertEquals(0, session.captchaRequests)
        assertEquals(LoginTarget.SecondClassroom, session.request!!.target)
        assertFalse(session.request!!.saveAccount)
        assertFalse(model.isLoggingIn.value)
    }

    @Test
    fun demoLoginAcceptsSavedAcademicCredentialsAndOptionalSecondClassroomPassword() = runTest {
        val session = FakeLoginSession().apply {
            accounts.value = listOf(Account("123", true, isDemo = true))
        }
        val model = LoginViewModel(session, vpn)
        model.login("123", "", "", "") {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("123", session.request?.userId)
        model.login("456", "", "", "", target = LoginTarget.SecondClassroom) {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginTarget.SecondClassroom, session.request?.target)
    }

    @Test
    fun savedAccountsAreSharedButDoNotChangeWhichServicesSignIn() = runTest {
        val academic = Account("20240000001", false, LoginTarget.Academic)
        val second = Account("20240000002", false, LoginTarget.SecondClassroom)
        val saved = listOf(academic, second, Account("20240000003", false, LoginTarget.Both))
        val session = FakeLoginSession().apply { accounts.value = saved }
        val model = LoginViewModel(session, vpn)

        model.connectionChanged(LoginTarget.SecondClassroom)
        assertEquals(saved, model.accounts.value)
        model.login(academic.userId, "", "second", "") {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginTarget.SecondClassroom, session.request?.target)
        assertEquals("", session.request?.password)

        model.connectionChanged(LoginTarget.Both)
        assertEquals(saved, model.accounts.value)
        model.login(second.userId, "academic", "", "") {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginTarget.Both, session.request?.target)
        assertEquals("academic", session.request?.password)
    }

    @Test
    fun savedAccountCanSubmitWithoutReenteringAcademicPassword() = runTest {
        val session =
            FakeLoginSession().apply { accounts.value = listOf(Account("20240000001", true)) }
        val model = LoginViewModel(session, vpn)
        model.connectionChanged(LoginTarget.Academic)
        dispatcher.scheduler.advanceUntilIdle()
        model.login("20240000001", "", "", "abcd") {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginTarget.Academic, session.request!!.target)
        assertEquals("", session.request!!.password)
    }

    @Test
    fun secondClassroomFailureDoesNotStartAcademicCaptchaRequests() = runTest {
        val session = FakeLoginSession().apply { fail = true }
        val model = LoginViewModel(session, vpn)
        model.connectionChanged(LoginTarget.SecondClassroom)
        model.login("20240000001", "", "second", "") { error("Should not succeed") }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, session.captchaRequests)
        assertEquals("登录失败", model.errors.first().detail)
        assertFalse(model.isLoggingIn.value)
    }

    @Test
    fun localVerificationContinuesTheOriginalSignIn() = runTest {
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        val request = LoginRequest("20240000001", "campus-password", target = LoginTarget.Academic)
        val verification = LoginVerification(request)
        assertTrue(model.resumeVerification(verification))
        model.connectionChanged(LoginTarget.Academic)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(model.manualCaptcha.value)
        assertEquals(1, session.captchaRequests)
        var completed = false
        model.submitCaptcha(verification, "aB12") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(completed)
        assertEquals(request.copy(captcha = "aB12"), session.request)
    }

    @Test
    fun handoffRequiresMatchingGatewayRevisionAndAccount() = runTest {
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        val request = LoginRequest("20240000001", "campus-password", saveAccount = false)
        vpn.setPolicy(ConnectionPolicy.Proxy)
        vpn.begin(request.userId, request.password, saveCookies = false)
        val revision = vpn.state.value.revision
        assertFalse(model.resumeVerification(LoginVerification(request, revision + 1)))
        assertFalse(model.resumeVerification(LoginVerification(request.copy(userId = "other"), revision)))
        assertFalse(model.isVerifyingWebVpn.value)
        assertTrue(model.resumeVerification(LoginVerification(request, revision)))
        assertTrue(model.isVerifyingWebVpn.value)
        var completed = false
        model.submitWebVpnVerification("123456") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(completed)
        assertEquals(request, session.request)
        assertFalse(model.isVerifyingWebVpn.value)
    }

    @Test
    fun proxySelectionIsOnlyAppliedAfterValidatingTheForm() = runTest {
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        val prepare: suspend () -> Unit = { vpn.setPolicy(ConnectionPolicy.Proxy) }
        model.login("20240000001", "", "", "", prepareWebVpn = prepare) { error("Missing password") }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(ConnectionPolicy.Automatic, vpn.state.value.policy)
        assertNull(session.vpnCredentials)
        model.login("20240000001", "campus-password", "", "", prepareWebVpn = prepare) { error("OTP pending") }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(ConnectionPolicy.Proxy, vpn.state.value.policy)
        assertEquals("20240000001" to "campus-password", session.vpnCredentials)
        assertTrue(model.isVerifyingWebVpn.value)
        model.cancelWebVpnVerification()
        dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun proxyLoginReusesOnePasswordAndContinuesAfterOtpWithFreshAcademicCaptcha() = runTest {
        vpn.setPolicy(ConnectionPolicy.Proxy)
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        var completed = false

        model.login(" 20240000001 ", "campus-password", "second-password", "old1", saveAccount = false) {
            completed = true
        }
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals("20240000001" to "campus-password", session.vpnCredentials)
        assertTrue(gateway.passwordSubmitted)
        assertTrue(model.isVerifyingWebVpn.value)
        assertFalse(completed)
        assertNull(session.request)

        model.submitWebVpnVerification("111111") { error("Incorrect OTP must not complete login") }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(model.isVerifyingWebVpn.value)
        assertNull(session.request)

        model.submitWebVpnVerification("123456") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(completed)
        assertFalse(model.isVerifyingWebVpn.value)
        assertEquals(
            LoginRequest("20240000001", "campus-password", "second-password", saveAccount = false),
            session.request,
        )
        assertEquals(WebVpnStage.Connected, vpn.state.value.stage)
        vpn.saveCookies()
        assertNull(vpnPersistence.account)
        assertNull(vpnPersistence.cookies)
    }

    @Test
    fun automaticModeContinuesWhenTheFirstServiceCallRequiresWebVpn() = runTest {
        val session = FakeLoginSession(vpn).apply { fallBackOnNextLogin = true }
        val model = LoginViewModel(session, vpn)
        model.login("20240000001", "campus-password", "", "") { error("OTP is still required") }
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(vpn.state.value.usesProxy(NetworkService.Academic))
        assertTrue(model.isVerifyingWebVpn.value)
        var completed = false
        model.submitWebVpnVerification("123456") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(completed)
        assertEquals("campus-password", session.request?.password)
    }

    @Test
    fun cancellingInlineVerificationClearsThePendingLogin() = runTest {
        vpn.setPolicy(ConnectionPolicy.Proxy)
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        model.login("20240000001", "campus-password", "", "") { error("Must not be called") }
        dispatcher.scheduler.advanceUntilIdle()

        model.cancelWebVpnVerification()
        dispatcher.scheduler.advanceUntilIdle()
        model.submitWebVpnVerification("123456") { error("Cancelled login must not resume") }
        dispatcher.scheduler.advanceUntilIdle()

        assertFalse(model.isVerifyingWebVpn.value)
        assertEquals(WebVpnStage.Disconnected, vpn.state.value.stage)
        assertNull(session.request)
    }

    @Test
    fun proxyForSecondClassroomKeepsCampusAndSecondClassroomPasswordsSeparate() = runTest {
        vpn.setPolicy(ConnectionPolicy.Proxy)
        val session = FakeLoginSession(vpn)
        val model = LoginViewModel(session, vpn)
        model.login("20240000001", "", "second-password", "", target = LoginTarget.SecondClassroom) {
            error("Missing campus password must not complete login")
        }
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(Res.string.webvpn_credentials_required, model.errors.first().message)
        assertFalse(gateway.passwordSubmitted)

        model.login(
            "20240000001", "campus-password", "second-password", "", target = LoginTarget.SecondClassroom,
        ) { error("OTP is still required") }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("20240000001" to "campus-password", session.vpnCredentials)
        var completed = false
        model.submitWebVpnVerification("123456") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(completed)
        assertEquals(
            LoginRequest("20240000001", secondClassroomPassword = "second-password", target = LoginTarget.SecondClassroom),
            session.request,
        )
    }

    @Test
    fun partialSignInStaysOnTheFormAndRetriesOnlySecondClassroomForTheSameAccount() = runTest {
        val session = FakeLoginSession().apply {
            result = SignInResult.SecondClassroomFailed(IllegalStateException("原始二课登录报错"))
        }
        val model = LoginViewModel(session, vpn)
        var completed = false
        model.login("20240000001", "campus-password", "wrong", "ABCD") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()

        assertFalse(completed)
        assertEquals(LoginTarget.Both, session.request?.target)
        assertEquals("20240000001", model.retryUserId.value)
        assertEquals(LoginError(Res.string.second_classroom_sign_in_partial, "原始二课登录报错"), model.errors.first())

        session.failure = IllegalStateException("校验失败")
        model.login("other-user", "unused", "retry", "EFGH", target = LoginTarget.Both) {
            error("Failed retry must stay on the form")
        }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(
            LoginRequest("20240000001", secondClassroomPassword = "retry", target = LoginTarget.SecondClassroom),
            session.request,
        )
        assertEquals(LoginError(Res.string.second_classroom_sign_in_partial, "校验失败"), model.errors.first())
        assertEquals(0, session.captchaRequests)

        session.failure = null
        session.result = SignInResult.Complete
        model.login("20240000001", "", "correct", "") { completed = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginTarget.SecondClassroom, session.request?.target)
        assertTrue(completed)
        assertNull(model.retryUserId.value)
    }

    @Test
    fun aSuccessfulSignInReportsThatTheAccountCouldNotBeSaved() = runTest {
        val session = FakeLoginSession().apply { result = SignInResult.CompleteWithoutSaving }
        val model = LoginViewModel(session, vpn)
        var saveFailed: Boolean? = null

        model.login("20240000001", "campus-password", "", "ABCD") { saveFailed = it }
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(true, saveFailed)
        assertFalse(model.isLoggingIn.value)
        assertEquals(0, session.captchaRequests)
    }

    @Test
    fun localLoginDetailsFollowTheAppLanguageAndRemoteDetailsKeepTheirOriginalText() = runTest {
        val resource = Res.string.second_classroom_login_missing_session
        val session = FakeLoginSession().apply { failure = LoginException(resource) }
        val model = LoginViewModel(session, vpn)
        model.login("20240000001", "", "second", "", target = LoginTarget.SecondClassroom) {
            error("The simulated login must fail")
        }
        dispatcher.scheduler.advanceUntilIdle()

        val local = model.errors.first()
        assertEquals(Res.string.login_failed, local.message)
        assertEquals(resource, local.detailResource)
        assertNull(local.detail)
        val translations = AppLanguage.entries.map { it.text(resource) }
        assertEquals(3, translations.toSet().size)

        val schoolMessage = "此帳號暫停使用"
        session.failure = IllegalStateException(schoolMessage)
        model.login("20240000001", "", "second", "", target = LoginTarget.SecondClassroom) {
            error("The simulated login must fail")
        }
        dispatcher.scheduler.advanceUntilIdle()

        val remote = model.errors.first()
        assertNull(remote.detailResource)
        assertEquals(schoolMessage, remote.detail)
    }

    @Test
    fun repeatedValidationFailuresAreDeliveredAsSeparateSnackbarEvents() = runTest {
        val model = LoginViewModel(FakeLoginSession(), vpn)
        repeat(2) {
            model.login("", "", "", "") { error("Should not succeed") }
            assertNull(model.errors.first().detail)
        }
    }
}

private class FakeLoginSession(private val vpn: WebVpnSession? = null) : SessionManager {
    override val userId = MutableStateFlow<String?>(null)
    override val state = MutableStateFlow<SessionState>(SessionState.Inactive)
    override val accounts = MutableStateFlow(emptyList<Account>())
    var request: LoginRequest? = null
    var captchaRequests = 0
    var captchaFailure: Throwable? = null
    var fail = false
    var failure: Throwable? = null
    var result: SignInResult = SignInResult.Complete
    var fallBackOnNextLogin = false
    var vpnCredentials: Pair<String, String>? = null
    override suspend fun getCaptcha(): ByteArray {
        captchaRequests++
        captchaFailure?.let { throw it }
        return byteArrayOf()
    }

    override suspend fun signIn(request: LoginRequest): SignInResult {
        if (fallBackOnNextLogin) {
            fallBackOnNextLogin = false
            vpn?.fallback(NetworkService.Academic)
        }
        val service = if (request.target.academic) NetworkService.Academic else NetworkService.SecondClassroom
        vpn?.requireAccount(request.userId, service, saveCookies = request.saveAccount)
        this.request = request
        failure?.let { throw it }
        if (fail) error("登录失败")
        return result
    }

    override suspend fun beginWebVpnForLogin(
        userId: String, password: String, saveAccount: Boolean, gatewayOnly: Boolean,
    ): Boolean {
        if (vpn == null || password.isBlank()) return false
        vpnCredentials = userId to password
        vpn.begin(userId, password, saveCookies = saveAccount)
        return true
    }

    override suspend fun login(
        userId: String,
        password: String,
        secondClassroomPassword: String,
        captcha: String
    ) = error("Legacy login should not be used")

    override suspend fun autoLogin() = Unit
    override suspend fun switchAccount(userId: String) = Unit
    override suspend fun deleteAccount(userId: String) = Unit
    override suspend fun refresh() = Unit
    override suspend fun logout() = Unit
    override suspend fun awaitLogin(): Boolean? = null
}
