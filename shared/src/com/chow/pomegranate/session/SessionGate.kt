package com.chow.pomegranate.session

import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

// Only user-initiated reads may ask for VPN access. Login retries and scheduled syncs
// can bypass the login cooldown independently of this flag.
internal object AcademicAction : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<AcademicAction>
}

internal fun academicAction(manual: Boolean): CoroutineContext =
    if (manual) AcademicAction else EmptyCoroutineContext

/** 给首次按需登录预留验证码和提交表单的时间。 */
private const val LOGIN_WAIT_TIMEOUT_MILLIS = 45_000L

suspend fun SessionManager.isLoggedInWithWait(manual: Boolean = false): Boolean =
    withTimeoutOrNull(LOGIN_WAIT_TIMEOUT_MILLIS) {
        if (manual) prepareLogin(false, true) else awaitLogin()
    } != null

suspend fun SessionManager.isSecondClassroomLoggedInWithWait(manual: Boolean = false): Boolean =
    withTimeoutOrNull(LOGIN_WAIT_TIMEOUT_MILLIS) {
        if (manual) prepareLogin(true, true) else awaitSecondClassroomLogin()
    } != null
