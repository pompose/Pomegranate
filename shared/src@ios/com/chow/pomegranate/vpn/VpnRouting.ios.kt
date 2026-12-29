package com.chow.pomegranate.vpn

import kotlinx.cinterop.*
import platform.posix.*

@OptIn(ExperimentalForeignApi::class)
internal actual fun lookupVpnIpv4(host: String): List<String> = memScoped {
    val result = alloc<CPointerVar<addrinfo>>()
    if (getaddrinfo(host, null, null, result.ptr) != 0) return@memScoped emptyList()
    try {
        val addresses = mutableListOf<String>()
        var node = result.value
        while (node != null) {
            val info = node.pointed
            if (info.ai_family == AF_INET) {
                val ip = info.ai_addr?.reinterpret<sockaddr_in>()?.pointed?.sin_addr
                if (ip != null) {
                    val bytes = ip.ptr.reinterpret<UByteVar>()
                    addresses += (0..3).joinToString(".") { bytes[it].toString() }
                }
            }
            node = info.ai_next
        }
        addresses
    } finally {
        freeaddrinfo(result.value)
    }
}
