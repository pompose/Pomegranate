package com.chow.pomegranate.vpn

import com.chow.pomegranate.ui.screen.main.modules.AppleCampusVpn

internal actual fun stopNativeVpn() {
    AppleCampusVpn.host?.disconnect()
}
