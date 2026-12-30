package com.chow.pomegranate.vpn

import java.net.NetworkInterface

private val tunnelName = Regex("^(u?tun|tap|ppp|wg|ipsec|tailscale)[0-9_-]*$", RegexOption.IGNORE_CASE)
private val tunnelDriver = Regex("vpn|wintun|wireguard|tap-windows|tailscale|zerotier|tunnel", RegexOption.IGNORE_CASE)

internal fun desktopConflict(name: String, driver: String, pointToPoint: Boolean, hardware: Boolean): VpnConflict =
    when {
        pointToPoint || tunnelName.matches(name) || tunnelDriver.containsMatchIn(driver) -> VpnConflict.Other
        !hardware -> VpnConflict.Unknown
        else -> VpnConflict.Clear
    }

internal fun desktopVpnNetwork(): VpnNetwork = try {
    val addresses = mutableListOf<String>()
    var conflict = VpnConflict.Clear
    for (link in NetworkInterface.getNetworkInterfaces().toList()) {
        if (!link.isUp || link.isLoopback) continue
        val ips = link.inetAddresses.toList().filterNot { it.isLinkLocalAddress || it.isLoopbackAddress }
        if (ips.isEmpty()) continue
        addresses += ips.map { link.name + "/" + it.hostAddress }
        val state = desktopConflict(link.name, link.displayName.orEmpty(), link.isPointToPoint, link.hardwareAddress != null)
        if (conflict == VpnConflict.Clear || state == VpnConflict.Other) conflict = state
    }
    val available = addresses.isNotEmpty()
    VpnNetwork(
        key = addresses.sorted().joinToString(","),
        online = available,
        conflict = conflict,
        prepared = if (MacVpn.embedded) MacVpn.prepared else desktopClient()?.let(::desktopScript) != null,
        available = available,
    )
} catch (_: Exception) {
    VpnNetwork("unknown", false, VpnConflict.Unknown)
}
