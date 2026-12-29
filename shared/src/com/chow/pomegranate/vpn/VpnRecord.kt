package com.chow.pomegranate.vpn

internal data class VpnRecord(
    val address: String, val port: Int, val protocol: Int,
    val sent: Long, val received: Long, val lastActive: Long,
    val domains: List<String> = emptyList(),
) {
    val destination get() = if (port == 0) address else "$address:$port"
    val transport get() = when (protocol) {
        6 -> "TCP"
        17 -> "UDP"
        1 -> "ICMP"
        else -> "IP $protocol"
    }
}

// Snapshot format shared with flows.h. No hostname guesses for CDNs or shared IPs.
internal fun vpnRecords(rows: LongArray, domains: Map<String, List<String>> = emptyMap()): List<VpnRecord> {
    if (rows.size % 4 != 0 || rows.size > 4 * 96) return emptyList()
    return (rows.indices step 4).mapNotNull { i ->
        val key = rows[i]
        if (key !in 1 until (1L shl 56) || rows[i + 1] <= 0 || rows[i + 2] < 0 || rows[i + 3] <= 0) return@mapNotNull null
        val address = (6 downTo 3).joinToString(".") { ((key ushr (8 * it)) and 255).toString() }
        VpnRecord(address, key.toInt() and 65535, (key ushr 16).toInt() and 255, rows[i + 1], rows[i + 2], rows[i + 3],
            domains[address].orEmpty())
    }.sortedByDescending { it.lastActive }
}
