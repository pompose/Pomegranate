package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import com.chow.pomegranate.Res
import com.chow.pomegranate.campus_vpn
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.service.electricity.DesktopPermission
import com.chow.pomegranate.service.electricity.notifications
import com.chow.pomegranate.vpn.*
import java.awt.Desktop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal actual val campusVpnAvailable = true
internal actual val supportsAutomaticVpn = true
internal actual val supportsVpnRecords by lazy { MacVpn.embedded || packagedVpnClient() != null }
internal actual val vpnNotificationControl = true

@Composable
internal actual fun rememberVpnAccess(settingsFailed: () -> Unit): VpnAccess {
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val focused = LocalWindowInfo.current.isWindowFocused
    var permission by remember { mutableStateOf<DesktopPermission?>(null) }
    LaunchedEffect(focused) {
        if (focused) permission = notifications.permission()
    }
    return VpnAccess(
        inspect = ::desktopVpnNetwork,
        authorize = { automatic, _ -> !automatic || desktopVpnNetwork().mayAutoConnect(VpnPreference.Automatic) },
        enableNotifications = if (permission == DesktopPermission.Blocked) ({
            scope.launch {
                try {
                    permission = notifications.permission(request = true)
                    if (permission != DesktopPermission.Allowed) {
                        notifications.settings?.let { Desktop.getDesktop().browse(it) } ?: settingsFailed()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    settingsFailed()
                }
            }
        }) else null,
        notifyStatus = { status ->
            try {
                if (notifications.permission() == DesktopPermission.Allowed) {
                    notifications.post("campus-vpn", language.text(Res.string.campus_vpn), language.text(status.label))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Losing the system tray must not affect a running tunnel.
            }
        },
        launch = DesktopTunnel::connect,
    )
}
