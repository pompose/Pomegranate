package com.chow.pomegranate.repository

import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.network.WebVpnState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.annotation.Single

internal const val DEFAULT_DEMO_ID = "20250000001"
internal val presetDemoIds = List(12) { (DEFAULT_DEMO_ID.toLong() + it).toString() }

/** 演示模式统一入口；读取完成前不允许启动真实会话。 */
@Single
class DemoModeRepository(private val preferences: AppPreferenceRepository) {
    // 仅用于本次演示，模拟服务和登录页共享当前学号。
    internal val demoAccount = MutableStateFlow<Account?>(Account(DEFAULT_DEMO_ID, true, isDemo = true))
    internal val webVpn = MutableStateFlow(WebVpnState())
    internal val demoDataOwner: String get() = demoAccount.value?.userId ?: DEFAULT_DEMO_ID
    private val mutex = Mutex()
    private val mutableEnabled = MutableStateFlow<Boolean?>(null)
    val enabled: StateFlow<Boolean?> = mutableEnabled

    suspend fun isEnabled(): Boolean = mutex.withLock {
        mutableEnabled.value ?: (preferences.get(PreferenceKeys.DEMO_MODE) == "true")
            .also { mutableEnabled.value = it }
    }

    suspend fun setEnabled(enabled: Boolean) = mutex.withLock {
        preferences.set(PreferenceKeys.DEMO_MODE, enabled.toString())
        if (enabled != mutableEnabled.value) webVpn.value = WebVpnState()
        mutableEnabled.value = enabled
    }
}
