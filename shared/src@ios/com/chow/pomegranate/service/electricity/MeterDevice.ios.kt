package com.chow.pomegranate.service.electricity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chow.pomegranate.data.local.createAppDatabase
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.MeterCalendarRepository
import com.chow.pomegranate.session.createSecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceStyle
import kotlin.coroutines.resume

interface AppleMeterHost {
    fun schedule(delayMillis: Long): Boolean
    fun backgroundRefreshAvailable(): Boolean
    fun notificationsEnabled(result: (Boolean, Boolean) -> Unit)
    fun openNotificationSettings()
    fun requestNotifications(result: (Boolean) -> Unit)
    fun post(id: String, title: String, message: String, result: (Boolean) -> Unit)
    fun connect(host: String, port: Int): MeterMailConnection?
}

object AppleMeterRefresh {
    internal lateinit var host: AppleMeterHost
    private var task: Job? = null

    fun install(delegate: AppleMeterHost) {
        host = delegate
    }

    fun start(completion: (Boolean) -> Unit) {
        task = CoroutineScope(Dispatchers.IO).launch {
            val database = createAppDatabase()
            try {
                val preferences = AppPreferenceRepository(database)
                if (preferences.get(METER_ACTIVE) != null) {
                    // 若系统提前终止当前任务，仍有下一次检查机会。
                    host.schedule(3_600_000L)
                    MeterAlerts(preferences, createSecureStore(), meterDevice(), MeterCalendarRepository(database))
                        .refresh(background = true)
                }
            } finally {
                database.close()
            }
        }.apply {
            val _ = invokeOnCompletion { completion(it == null) }
        }
    }

    fun cancel() {
        task?.cancel()
    }
}

@Composable
internal actual fun rememberMeterAccess(demo: Boolean): MeterAccess? {
    if (demo) return null
    val host = AppleMeterRefresh.host
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    var denied by remember { mutableStateOf(false) }
    var check by remember { mutableIntStateOf(0) }
    var backgroundAvailable by remember { mutableStateOf(host.backgroundRefreshAvailable()) }
    LifecycleResumeEffect(host) {
        backgroundAvailable = host.backgroundRefreshAvailable()
        var active = true
        host.notificationsEnabled { allowed, blocked ->
            if (active) {
                enabled = allowed
                denied = blocked
                check++
            }
        }
        onPauseOrDispose { active = false }
    }
    return MeterAccess(
        notificationsEnabled = enabled,
        notificationCheck = check,
        notificationSettingsRequired = { denied },
        backgroundRefreshAvailable = backgroundAvailable,
        openNotificationSettings = host::openNotificationSettings,
        requestNotifications = { result ->
            host.requestNotifications { granted ->
                enabled = granted
                denied = !granted
                result(granted)
            }
        },
    )
}

internal actual fun meterDevice(): MeterDevice = object : MeterDevice {
    override suspend fun isSystemDark() = withContext(Dispatchers.Main) {
        UIScreen.mainScreen.traitCollection.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark
    }

    override fun schedule(delayMillis: Long?) {
        check(AppleMeterRefresh.host.schedule(delayMillis ?: -1L))
    }

    override fun connect(host: String, port: Int) = AppleMeterRefresh.host.connect(host, port)

    override suspend fun notify(id: String, title: String, message: String): Boolean =
        suspendCancellableCoroutine { continuation ->
            AppleMeterRefresh.host.post(id, title, message) { continuation.resume(it) }
        }
}
