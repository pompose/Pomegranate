package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.runtime.Composable
import com.chow.pomegranate.vpn.DesktopTunnel

internal actual val campusVpnAvailable = true
internal actual val supportsAutomaticVpn = false
internal actual val supportsVpnRecords = false
internal actual val vpnNotificationControl = false

@Composable
internal actual fun rememberVpnAccess(settingsFailed: () -> Unit) = VpnAccess(launch = DesktopTunnel::connect)
