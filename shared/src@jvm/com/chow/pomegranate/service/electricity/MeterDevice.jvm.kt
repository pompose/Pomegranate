package com.chow.pomegranate.service.electricity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import java.awt.Desktop
import kotlinx.coroutines.launch
import org.jetbrains.skiko.SystemTheme
import org.jetbrains.skiko.currentSystemTheme

internal val notifications by lazy { desktopNotifications(System.getProperty("os.name")) }

internal actual fun meterDevice(): MeterDevice = DesktopMeter

@Composable
internal actual fun rememberMeterAccess(demo: Boolean): MeterAccess? {
    if (demo) return null
    val scope = rememberCoroutineScope()
    var permission by remember { mutableStateOf<DesktopPermission?>(null) }
    var requesting by remember { mutableStateOf(false) }
    var check by remember { mutableIntStateOf(0) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, requesting) {
        if (focused && !requesting) {
            permission = notifications.permission()
            check++
        }
    }
    return MeterAccess(
        notificationsEnabled = permission?.let { it == DesktopPermission.Allowed },
        notificationCheck = check,
        notificationSettingsRequired = { permission == DesktopPermission.Denied },
        notificationUnavailable = permission?.unavailable,
        requestNotifications = { result ->
            requesting = true
            scope.launch {
                try {
                    val status = notifications.permission(request = true)
                    permission = status
                    result(status == DesktopPermission.Allowed)
                } finally {
                    requesting = false
                }
            }
        },
        openNotificationSettings = notifications.settings?.let { uri ->
            { Desktop.getDesktop().browse(uri) }
        },
        showNotificationSettingsMenu = notifications.settings != null,
    )
}

private object DesktopMeter : MeterDevice {
    override suspend fun isSystemDark() = currentSystemTheme == SystemTheme.DARK

    // Desktop refresh runs while the application is open.
    override fun schedule(delayMillis: Long?) = Unit
    override fun connect(host: String, port: Int) = tlsMailConnection(host, port)
    override suspend fun notify(id: String, title: String, message: String) = notifications.post(id, title, message)
}
