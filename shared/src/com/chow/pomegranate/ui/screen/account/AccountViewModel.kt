package com.chow.pomegranate.ui.screen.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.koin.core.annotation.KoinViewModel

/**
 * 账号管理 ViewModel。
 *
 * 登出与切号必须放在这里，而不是弹窗的 `rememberCoroutineScope`：这两个动作的结果
 * 都是"关掉弹窗"，弹窗一离开组合，它的 scope 就被取消——服务端可能已经登出，
 * 本地却停在登录态；切号同理会被打断。
 */
@KoinViewModel
class AccountViewModel(
    private val sessionManager: SessionManager,
) : ViewModel() {
    val switchingUserId: StateFlow<String?>
        field = MutableStateFlow<String?>(null)

    /**
     * 退出登录。
     *
     * @param onResult 完成回调，参数为失败原因；`null` 表示成功
     */
    fun logout(onResult: (Throwable?) -> Unit = {}) {
        viewModelScope.launch {
            val failure = runSuspendCatching { sessionManager.logout() }.exceptionOrNull()

            onResult(failure)
        }
    }

    /**
     * 切换到 [userId] 账号。
     *
     * @param onResult 完成回调，参数为失败原因；`null` 表示成功
     */
    fun switchAccount(
        userId: String,
        onResult: (Throwable?) -> Unit = {},
    ) {
        if (switchingUserId.value != null) return
        switchingUserId.value = userId
        viewModelScope.launch {
            try {
                val failure = runSuspendCatching { sessionManager.switchAccount(userId) }.exceptionOrNull()
                onResult(failure)
            } finally {
                switchingUserId.value = null
            }
        }
    }

    internal fun updateSavedPassword(
        owner: LocalAccount,
        target: LoginTarget,
        password: String,
        onResult: (Throwable?) -> Unit,
    ) {
        viewModelScope.launch {
            val result = runSuspendCatching { sessionManager.updateSavedPassword(owner, target, password) }
            onResult(result.exceptionOrNull())
        }
    }

    /**
     * 删除账号。
     *
     * @param onResult 完成回调，参数为失败原因；`null` 表示成功
     */
    fun deleteAccount(
        userId: String,
        isDemo: Boolean,
        onResult: (Throwable?) -> Unit = {},
    ) {
        viewModelScope.launch {
            val failure = runSuspendCatching {
                if (!sessionManager.deleteSavedAccount(userId, isDemo, allowActive = true)) throw IllegalStateException()
            }.exceptionOrNull()

            onResult(failure)
        }
    }

    internal val deleting = MutableStateFlow(false)

    internal fun deleteSelected(route: AccountBatchDeleteRoute, onResult: (AccountDeleteResult) -> Unit) {
        if (!deleting.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val ids = route.ids.distinct()
                val failed = ids.filterNot { id ->
                    runSuspendCatching { sessionManager.deleteSavedAccount(id, route.isDemo) }.getOrDefault(false)
                }
                onResult(AccountDeleteResult(ids.size - failed.size, failed))
            } finally {
                deleting.value = false
            }
        }
    }
}
