package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.Res
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.captcha_load_failed
import com.chow.pomegranate.login_captcha_invalid
import com.chow.pomegranate.login_captcha_manual_entry_required
import com.chow.pomegranate.login_failed
import com.chow.pomegranate.network.CasVerificationMethod
import com.chow.pomegranate.network.ConnectionPolicy
import com.chow.pomegranate.network.WebVpnAccountMismatchException
import com.chow.pomegranate.network.WebVpnLoginRequiredException
import com.chow.pomegranate.network.WebVpnMessage
import com.chow.pomegranate.network.WebVpnSession
import com.chow.pomegranate.network.WebVpnStage
import com.chow.pomegranate.password_required
import com.chow.pomegranate.second_classroom_sign_in_partial
import com.chow.pomegranate.session.LoginRequest
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SignInResult
import com.chow.pomegranate.ui.component.CasFeedback
import com.chow.pomegranate.username_required
import com.chow.pomegranate.utils.runSuspendCatching
import com.chow.pomegranate.webvpn_auth_failed
import com.chow.pomegranate.webvpn_credentials_required
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.koin.core.annotation.KoinViewModel

data class LoginError(
    val message: StringResource,
    val detail: String? = null,
    val detailResource: StringResource? = null,
    val accountNotSaved: Boolean = false,
)

/** Only held in memory until the verification page closes. Never a navigation argument. */
internal class LoginVerification(
    val request: LoginRequest,
    val gatewayRevision: Long? = null,
    val gatewayOnly: Boolean = false,
)

internal data class LoginConnection(
    val target: LoginTarget,
    val gatewayOnly: Boolean,
    val needsCampus: Boolean,
    val policy: ConnectionPolicy,
    val connected: Boolean,
    val revision: Long,
)

internal sealed interface LoginCaptcha {
    data object Idle : LoginCaptcha
    data object Loading : LoginCaptcha
    data class Image(val bytes: ByteArray) : LoginCaptcha
    data object Failed : LoginCaptcha
}

/** 登录页 ViewModel。 */
@KoinViewModel
class LoginViewModel(
    private val sessionManager: SessionManager,
    private val webVpn: WebVpnSession,
) : ViewModel() {
    // 旋转时保留当前登录页的输入，不把密码或验证码写进 SavedState。
    internal val passwordInput = TextFieldState()
    internal val secondPasswordInput = TextFieldState()
    internal val captchaInput = TextFieldState()
    private var lastConnection: LoginConnection? = null

    val isLoggingIn: StateFlow<Boolean>
        field = MutableStateFlow(false)

    val isVerifyingWebVpn: StateFlow<Boolean>
        field = MutableStateFlow(false)

    internal val retryUserId: StateFlow<String?>
        field = MutableStateFlow(null)

    internal val verificationFeedback = CasFeedback()
    private val errorEvents = Channel<LoginError>(Channel.BUFFERED)
    val errors = errorEvents.receiveAsFlow()

    private fun reportError(error: LoginError) {
        val result = errorEvents.trySend(error)
        if (result.isFailure && !result.isClosed) {
            viewModelScope.launch { errorEvents.send(error) }
        }
    }

    internal val captcha: StateFlow<LoginCaptcha>
        field = MutableStateFlow<LoginCaptcha>(LoginCaptcha.Idle)

    // 自动识别由登录会话完成，手填模式才加载独立的验证码图片。
    internal val manualCaptcha: StateFlow<Boolean>
        field = MutableStateFlow(false)

    val accounts = sessionManager.accounts
    val isDemoMode get() = sessionManager.isDemoMode
    val currentUserId = sessionManager.userId
    private var target = LoginTarget.Both
    private var gatewayOnly = false
    private var waitingForCampus = false
    private var captchaJob: Job? = null
    private var captchaVersion = 0
    private var pendingLogin: PendingWebVpnLogin? = null
    private var resumedVerification: LoginVerification? = null

    internal fun resumeVerification(verification: LoginVerification): Boolean {
        // Returning from the OTP picker must not restart an already adopted challenge.
        if (resumedVerification === verification) return true
        val revision = verification.gatewayRevision
        if (revision == null) {
            manualCaptcha.value = true
            return true
        }
        val state = webVpn.state.value
        if (state.revision != revision || state.account != verification.request.userId ||
            (state.stage != WebVpnStage.Verification && state.stage != WebVpnStage.Captcha)) return false
        resumedVerification = verification
        gatewayOnly = verification.gatewayOnly
        target = verification.request.target
        pendingLogin = PendingWebVpnLogin(verification.request, revision)
        isVerifyingWebVpn.value = true
        return true
    }

    internal fun submitCaptcha(verification: LoginVerification, code: String, onSuccess: (Boolean) -> Unit) {
        if (code.isBlank() || pendingLogin != null) return
        runLogin(onSuccess) { signIn(verification.request.copy(captcha = code)) }
    }

    internal fun updateConnection(connection: LoginConnection) {
        if (lastConnection == connection) return
        lastConnection = connection
        connectionChanged(connection.target, connection.gatewayOnly, connection.needsCampus)
    }

    fun connectionChanged(target: LoginTarget = this.target, gatewayOnly: Boolean = false, waitingForCampus: Boolean = false) {
        this.waitingForCampus = waitingForCampus
        this.gatewayOnly = gatewayOnly
        this.target = target
        if (!target.academic || gatewayOnly) manualCaptcha.value = false
        clearCaptcha()
        if (manualCaptcha.value) refreshCaptcha()
    }

    internal fun setManualCaptcha(enabled: Boolean) {
        if (isLoggingIn.value || pendingLogin != null || !target.academic || gatewayOnly) return
        manualCaptcha.value = enabled
        if (enabled) refreshCaptcha() else clearCaptcha()
    }

    private fun clearCaptcha() {
        captchaInput.clearText()
        captchaVersion++
        captchaJob?.cancel()
        captcha.value = LoginCaptcha.Idle
    }

    /** 刷新教务验证码，WebVPN 验证期间不发起教务请求。 */
    fun refreshCaptcha() {
        if (gatewayOnly || waitingForCampus || !target.academic || captcha.value == LoginCaptcha.Loading ||
            isLoggingIn.value || pendingLogin != null
        ) return
        captchaInput.clearText()
        captcha.value = LoginCaptcha.Loading
        val version = ++captchaVersion
        captchaJob = viewModelScope.launch {
            val result = runSuspendCatching { sessionManager.getCaptcha() }
            if (version != captchaVersion) return@launch
            captcha.value = result.fold(
                onSuccess = { LoginCaptcha.Image(it) },
                onFailure = { failure ->
                    if (failure is WebVpnLoginRequiredException || failure is WebVpnAccountMismatchException) {
                        LoginCaptcha.Idle
                    } else {
                        reportError(failure.toLoginError(Res.string.captcha_load_failed))
                        LoginCaptcha.Failed
                    }
                },
            )
        }
    }

    /** WebVPN 与教务使用同一次输入。仅登录第二课堂时另收集统一身份认证密码。 */
    fun login(
        userId: String,
        password: String,
        secondClassroomPassword: String,
        captcha: String,
        target: LoginTarget = this.target,
        saveAccount: Boolean = true,
        connectCampus: (suspend (String, String) -> Boolean)? = null,
        prepareWebVpn: (suspend () -> Unit)? = null,
        onSuccess: (saveFailed: Boolean) -> Unit,
    ) {
        if (isLoggingIn.value || pendingLogin != null) return
        val retry = retryUserId.value
        val loginTarget = if (retry == null) target else LoginTarget.SecondClassroom
        this.target = loginTarget
        val account = retry ?: userId.trim()
        when {
            account.isBlank() -> {
                reportError(LoginError(Res.string.username_required))
                return
            }

            (loginTarget.academic || waitingForCampus) && password.isBlank() && accounts.value.none {
                it.userId == account && it.target.academic
            } -> {
                reportError(LoginError(Res.string.password_required))
                return
            }
        }

        val request = LoginRequest(
            userId = account,
            password = if (loginTarget.academic) password else "",
            secondClassroomPassword = secondClassroomPassword,
            captcha = if (loginTarget.academic) captcha else "",
            target = loginTarget,
            saveAccount = saveAccount,
        )
        runLogin(onSuccess) {
            prepareWebVpn?.invoke()
            if (gatewayOnly) return@runLogin beginWebVpn(request, password)
            if (connectCampus != null && !connectCampus(account, password)) return@runLogin null
            try {
                signIn(request)
            } catch (_: WebVpnLoginRequiredException) {
                beginWebVpn(request, password)
            } catch (_: WebVpnAccountMismatchException) {
                beginWebVpn(request, password)
            }
        }
    }

    private suspend fun signIn(request: LoginRequest): SignInResult {
        val result = sessionManager.signIn(request)
        if (result is SignInResult.SecondClassroomFailed) {
            passwordInput.clearText()
            secondPasswordInput.clearText()
            connectionChanged(LoginTarget.SecondClassroom, gatewayOnly, waitingForCampus)
            retryUserId.value = request.userId
            reportError(
                result.reason.toLoginError(Res.string.second_classroom_sign_in_partial)
                    .copy(accountNotSaved = result.saveFailed)
            )
        }
        return result
    }

    private suspend fun beginWebVpn(request: LoginRequest, password: String): SignInResult? {
        if (!sessionManager.beginWebVpnForLogin(request.userId, password, request.saveAccount, gatewayOnly)) {
            reportError(LoginError(Res.string.webvpn_credentials_required))
            return null
        }
        // 切换网关后，原教务会话的验证码已失效。
        val next = request.copy(captcha = "")
        if (!isDemoMode) return continueAfterWebVpn(next)
        return if (gatewayOnly) SignInResult.Complete else signIn(next)
    }

    fun submitWebVpnVerification(code: String, onSuccess: (saveFailed: Boolean) -> Unit) {
        val pending = pendingLogin ?: return
        runLogin(onSuccess) {
            val state = webVpn.state.value
            if (state.revision != pending.revision || state.account != pending.request.userId) {
                discardPendingWebVpnLogin()
                reportError(LoginError(Res.string.webvpn_auth_failed))
                return@runLogin null
            }

            when (state.stage) {
                WebVpnStage.Verification -> webVpn.submitVerification(code.trim(), pending.revision)
                WebVpnStage.Captcha -> webVpn.submitCaptcha(code)
                else -> {
                    discardPendingWebVpnLogin()
                    reportError(LoginError(Res.string.webvpn_auth_failed))
                    return@runLogin null
                }
            }
            continueAfterWebVpn(pending.request)
        }
    }

    fun selectWebVpnVerification(method: CasVerificationMethod) {
        val pending = pendingLogin ?: return
        if (!isLoggingIn.value) viewModelScope.launch { webVpn.selectVerification(method, pending.revision) }
    }

    fun refreshWebVpnCaptcha() {
        val pending = pendingLogin ?: return
        runLogin(onSuccess = {}) {
            webVpn.refreshCaptcha(pending.revision)
            continueAfterWebVpn(pending.request)
        }
    }

    fun sendWebVpnVerificationCode() {
        val pending = pendingLogin ?: return
        runLogin(onSuccess = {}) {
            webVpn.sendVerificationCode(pending.revision)?.let(verificationFeedback::show)
            continueAfterWebVpn(pending.request)
        }
    }

    private suspend fun continueAfterWebVpn(request: LoginRequest): SignInResult? {
        val state = webVpn.state.value
        if (state.account == request.userId) {
            when (state.stage) {
                WebVpnStage.Connected -> {
                    discardPendingWebVpnLogin()
                    return if (gatewayOnly) SignInResult.Complete else signIn(request)
                }

                WebVpnStage.Captcha, WebVpnStage.Verification -> {
                    pendingLogin = PendingWebVpnLogin(request, state.revision)
                    isVerifyingWebVpn.value = true
                    state.message?.let { reportError(it.toLoginError()) }
                    return null
                }

                else -> Unit
            }
        }
        discardPendingWebVpnLogin()
        reportError(state.message?.toLoginError() ?: LoginError(Res.string.webvpn_auth_failed))
        return null
    }

    fun cancelWebVpnVerification() {
        if (isLoggingIn.value) return
        val revision = discardPendingWebVpnLogin() ?: return
        viewModelScope.launch { webVpn.cancelChallenge(revision) }
    }

    // 窗口变化和旋转会重建组合，只有导航条目真正移除时才结束这次认证。
    override fun onCleared() {
        discardPendingWebVpnLogin()?.let(webVpn::releaseChallenge)
    }

    private fun discardPendingWebVpnLogin(): Long? {
        val revision = pendingLogin?.revision
        pendingLogin = null
        isVerifyingWebVpn.value = false
        return revision
    }

    private fun runLogin(onSuccess: (saveFailed: Boolean) -> Unit, block: suspend () -> SignInResult?) {
        if (isLoggingIn.value) return
        isLoggingIn.value = true
        // 已显示的图片保留到提交完成，避免等待和成功动画期间闪出“重试”。
        if (captcha.value == LoginCaptcha.Loading) clearCaptcha()
        viewModelScope.launch {
            var refreshAfterFailure = false
            try {
                runSuspendCatching { block() }.onSuccess { result ->
                    if (result == null) clearCaptcha()
                    if (result == SignInResult.Complete || result == SignInResult.CompleteWithoutSaving) {
                        retryUserId.value = null
                        onSuccess(result == SignInResult.CompleteWithoutSaving)
                    }
                }.onFailure { failure ->
                    val revision = discardPendingWebVpnLogin()
                    if (revision != null) webVpn.cancelChallenge(revision)
                    if (retryUserId.value != null) {
                        reportError(failure.toLoginError(Res.string.second_classroom_sign_in_partial))
                    } else {
                        val reason = failure.loginMessageResource
                        if (reason == Res.string.login_captcha_manual_entry_required ||
                            reason == Res.string.login_captcha_invalid
                        ) {
                            manualCaptcha.value = true
                            reportError(LoginError(reason))
                        } else {
                            reportError(failure.toLoginError(Res.string.login_failed))
                        }
                        refreshAfterFailure = manualCaptcha.value
                    }
                }
            } finally {
                isLoggingIn.value = false
            }
            if (refreshAfterFailure) refreshCaptcha()
        }
    }

    private fun Throwable.toLoginError(title: StringResource): LoginError {
        val resource = loginMessageResource
        return if (resource == null) LoginError(title, message) else LoginError(title, detailResource = resource)
    }

    private fun WebVpnMessage.toLoginError(): LoginError = when (this) {
        is WebVpnMessage.Local -> LoginError(resource)
        is WebVpnMessage.Remote -> LoginError(Res.string.webvpn_auth_failed, text)
    }

    private class PendingWebVpnLogin(val request: LoginRequest, val revision: Long)
}
