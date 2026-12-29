package com.chow.pomegranate.vpn

import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException

internal actual fun lookupVpnIpv4(host: String): List<String> = try {
    InetAddress.getAllByName(host).filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
} catch (_: UnknownHostException) {
    emptyList()
}
