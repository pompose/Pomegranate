package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.runtime.Composable
import com.chow.pomegranate.vpn.VpnMeter
import com.chow.pomegranate.vpn.VpnSite
import com.chow.pomegranate.vpn.VpnState
import com.chow.pomegranate.vpn.VpnStatus

internal actual val campusVpnAvailable = true
internal actual val supportsAutomaticVpn = false
internal actual val supportsVpnRecords = true
internal actual val vpnNotificationControl = false

interface CampusTunnelHost {
    fun connect(name: String, host: String, port: Int, account: String, password: String, routes: String)
    fun disconnect()
    fun setRecording(generation: Int)
    fun requestRecords()
    fun requestTraffic()
}

object AppleCampusVpn {
    internal var host: CampusTunnelHost? = null
        private set

    fun install(delegate: CampusTunnelHost) {
        host = delegate
        VpnState.records.configure = delegate::setRecording
        VpnState.records.refresh = delegate::requestRecords
        VpnState.records.sync()
        VpnState.refreshTraffic = delegate::requestTraffic
    }

    private var meter = VpnMeter()

    fun traffic(millis: Long, sent: Long, received: Long) {
        if (VpnState.status.value == VpnStatus.Online) {
            VpnState.traffic.value = meter.sample(millis, sent, received)
        }
    }

    fun records(generation: Int, snapshot: String) {
        if (VpnState.status.value == VpnStatus.Online) {
            VpnState.records.publish(generation, snapshot, VpnState.routeDomains)
        }
    }

    // Called by the main queue for the app's own NETunnelProviderManager.
    fun update(state: String, name: String?, server: String?, port: Int) {
        val status = VpnStatus.entries.find { it.name == state } ?: VpnStatus.InitError
        VpnState.activeSite = if (status.busy) {
            VpnSite.parse(name.orEmpty(), server.orEmpty(), port.toString()) ?: VpnState.activeSite
        } else null
        if (status != VpnStatus.Online) {
            meter = VpnMeter()
            VpnState.traffic.value = null
        }
        VpnState.transition(status)
    }
}

@Composable
internal actual fun rememberVpnAccess(settingsFailed: () -> Unit) = VpnAccess { site, user, secret, routes ->
    val host = AppleCampusVpn.host
    if (host == null) VpnState.report(VpnStatus.InitError)
    else {
        VpnState.activeSite = site
        VpnState.transition(VpnStatus.Connecting)
        val networks = routes.joinToString("\n") { "${it.host}/${it.netmask}" }
        host.connect(site.name, site.host, site.port, user, secret, networks)
    }
}
