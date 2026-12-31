package com.chow.pomegranate.session

import com.chow.pomegranate.Res
import com.chow.pomegranate.login_captcha_invalid
import com.chow.pomegranate.network.NetworkService
import com.chow.pomegranate.network.WebVpnLoginRequiredException
import com.chow.pomegranate.network.WebVpnStage
import com.chow.pomegranate.network.needsSignInFor
import com.chow.pomegranate.password_required
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.presetDemoIds
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.LoginParam
import com.chow.pomegranate.service.academic.affairs.model.LoginResult
import com.chow.pomegranate.service.extracurricular.demo.MockExtracurricularActivity
import com.chow.pomegranate.username_required
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 演示会话仅存在于内存中，不读写真实账号、密码或 Cookie。 */
class DemoSessionManager(
    private val real: SessionManager,
    private val demo: MockAcademicAffairs,
    private val mode: DemoModeRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val second: MockExtracurricularActivity = MockExtracurricularActivity(),
) : SessionManager {
    private val demoMutex = Mutex()
    override val isDemoMode: Boolean get() = mode.enabled.value == true
    private val activeDemo = mode.demoAccount
    private val demoUserId = activeDemo.map { it?.userId }
    private val demoAccounts = MutableStateFlow(presetDemoIds.mapIndexed { index, id ->
        Account(id, false, LoginTarget.entries[index % LoginTarget.entries.size], isDemo = true)
    })

    override val userId =
        combine(mode.enabled, real.userId, demoUserId) { enabled, userId, demoId ->
            when (enabled) {
                true -> demoId
                false -> userId
                null -> null
            }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    override val state = serviceState(real.state, secondClassroom = false)
    override val secondClassroomState = serviceState(real.secondClassroomState, secondClassroom = true)

    private fun Account?.hasService(secondClassroom: Boolean) =
        if (secondClassroom) this?.target?.secondClassroom == true else this?.target?.academic == true

    private fun serviceState(realState: StateFlow<SessionState>, secondClassroom: Boolean) =
        combine(mode.enabled, realState, activeDemo) { enabled, state, active ->
            when (enabled) {
                true -> if (active.hasService(secondClassroom)) SessionState.Active else SessionState.Inactive
                false -> state
                null -> SessionState.Inactive
            }
        }.stateIn(scope, SharingStarted.Eagerly, SessionState.Inactive)

    override val accounts =
        combine(mode.enabled, real.accounts, activeDemo, demoAccounts) { enabled, accounts, active, saved ->
            if (enabled != true) accounts else buildList {
                // 未勾选保存时，本次登录的服务不能作为可复用的凭据。
                saved.firstOrNull { it.userId == active?.userId }?.let { add(it.copy(isActive = true)) }
                saved.filterTo(this) { it.userId != active?.userId }
            }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val localAccount = combine(mode.enabled, real.localAccount, demoUserId) { enabled, account, demoId ->
        when (enabled) {
            true -> demoId?.let { LocalAccount(it, isDemo = true) }
            false -> account
            null -> null
        }
    }

    private suspend fun signInDemo(request: LoginRequest) = demoMutex.withLock {
        val id = request.userId.trim()
        if (id.isBlank()) throw LoginInputException(Res.string.username_required)
        require(id.length in 1..11 && id.all(Char::isDigit))
        val service = if (request.target.academic) NetworkService.Academic else NetworkService.SecondClassroom
        if (mode.webVpn.value.needsSignInFor(id, service)) throw WebVpnLoginRequiredException()
        val saved = demoAccounts.value.firstOrNull { it.userId == id }
        // 只模拟已保存凭据的可用性，不保留或转发用户输入的密码。
        if (request.target.academic) {
            if (request.password.isBlank() && saved?.target?.academic != true) {
                throw LoginInputException(Res.string.password_required)
            }
            when (val result = demo.auth.login(LoginParam(id, "", request.captcha))) {
                LoginResult.Success -> Unit
                LoginResult.Fail.CaptchaError -> throw LoginException(Res.string.login_captcha_invalid)
                is LoginResult.Fail.Unknow -> throw result.throwable
            }
        }
        if (request.target.secondClassroom) second.auth.login(id, "")

        val previous = activeDemo.value?.takeIf { it.userId == id }
        if (request.saveAccount) {
            val account = Account(id, false, mergeTargets(saved?.target, request.target), isDemo = true)
            demoAccounts.update { accounts ->
                if (saved == null) accounts + account else accounts.map { if (it.userId == id) account else it }
            }
        }
        activeDemo.value = Account(id, true, mergeTargets(previous?.target, request.target), isDemo = true)
    }

    override suspend fun signIn(request: LoginRequest): SignInResult {
        if (!mode.isEnabled()) return real.signIn(request)
        signInDemo(request)
        return SignInResult.Complete
    }

    override suspend fun updateSavedPassword(owner: LocalAccount, target: LoginTarget, password: String) {
        if (!mode.isEnabled()) return real.updateSavedPassword(owner, target, password)
        demoMutex.withLock {
            // 演示账号只模拟保存成功，不记录输入的密码。
            val current = activeDemo.value?.let { LocalAccount(it.userId, isDemo = true) }
            val saved = demoAccounts.value.firstOrNull { it.userId == owner.userId }
            owner.checkPasswordUpdate(current, saved?.target, target, password)
        }
    }

    override suspend fun beginWebVpnForLogin(
        userId: String, password: String, saveAccount: Boolean, gatewayOnly: Boolean,
    ): Boolean {
        if (!mode.isEnabled()) return real.beginWebVpnForLogin(userId, password, saveAccount, gatewayOnly)
        if (userId.isBlank()) return false
        if (password.isBlank() && demoAccounts.value.none { it.userId == userId && it.target.academic }) return false
        mode.webVpn.update { it.copy(stage = WebVpnStage.Connected, account = userId, revision = it.revision + 1) }
        return true
    }

    override suspend fun currentAcademicPassword(userId: String): String? =
        if (mode.isEnabled()) null else real.currentAcademicPassword(userId)

    override suspend fun awaitSecondClassroomLogin(): Boolean? =
        prepareLogin(secondClassroom = true, manual = false)

    override suspend fun getCaptcha(): ByteArray =
        if (mode.isEnabled()) demo.auth.getCaptcha() else real.getCaptcha()

    override suspend fun login(
        userId: String,
        password: String,
        secondClassroomPassword: String,
        captcha: String
    ) {
        if (mode.isEnabled()) signInDemo(LoginRequest(userId, password, secondClassroomPassword, captcha))
        else real.login(userId, password, secondClassroomPassword, captcha)
    }

    override suspend fun autoLogin() {
        if (!mode.isEnabled()) real.autoLogin()
    }

    override suspend fun switchAccount(userId: String) {
        if (mode.isEnabled()) demoMutex.withLock {
            val saved = checkNotNull(demoAccounts.value.firstOrNull { it.userId == userId }) {
                "请先关闭演示模式再切换真实账号。"
            }
            activeDemo.value = saved.copy(isActive = true)
        } else real.switchAccount(userId)
    }

    override suspend fun deleteAccount(userId: String) {
        check(deleteSavedAccount(userId, isDemo = mode.isEnabled(), allowActive = true)) { "账号不存在。" }
    }

    override suspend fun deleteSavedAccount(userId: String, isDemo: Boolean, allowActive: Boolean): Boolean {
        if (mode.isEnabled() != isDemo) return false
        if (!isDemo) return real.deleteSavedAccount(userId, isDemo = false, allowActive = allowActive)
        return demoMutex.withLock {
            val active = activeDemo.value?.userId == userId
            if (active && !allowActive) return@withLock false
            val saved = demoAccounts.value
            val remaining = saved.filterNot { it.userId == userId }
            if (active) activeDemo.value = remaining.firstOrNull()?.copy(isActive = true)
            demoAccounts.value = remaining
            active || remaining.size < saved.size
        }
    }

    override val academicRevision get() = real.academicRevision

    override suspend fun refreshIfCurrent(owner: String, revision: Long) {
        if (!mode.isEnabled()) real.refreshIfCurrent(owner, revision)
    }

    override suspend fun rejectAcademicSession(owner: String, revision: Long) {
        if (!mode.isEnabled()) real.rejectAcademicSession(owner, revision)
    }

    override suspend fun prepareLogin(secondClassroom: Boolean, manual: Boolean): Boolean? {
        if (mode.isEnabled()) return if (activeDemo.value.hasService(secondClassroom)) false else null
        val result = real.prepareLogin(secondClassroom, manual) ?: return null
        // 等待镜像状态发布，避免首次按需登录成功后立即被 canSync 判为未登录。
        val owner = real.userId.value ?: return null
        val service = if (secondClassroom) secondClassroomState else state
        val _ = combine(userId, service) { id, status -> id == owner && status == SessionState.Active }.first { it }
        return result
    }

    override suspend fun refresh() {
        if (!mode.isEnabled()) real.refresh()
    }

    override suspend fun logout() {
        if (!mode.isEnabled()) return real.logout()
        demoMutex.withLock {
            val id = activeDemo.value?.userId ?: return
            demoAccounts.update { saved ->
                if (saved.none { it.userId == id }) saved
                else saved.map { it.copy(isLastUsed = it.userId == id) }
            }
            activeDemo.value = null
        }
    }

    override suspend fun awaitLogin(): Boolean? =
        prepareLogin(secondClassroom = false, manual = false)
}
