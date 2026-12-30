package com.chow.pomegranate.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal fun vpnRecordPreferenceKey(demo: Boolean) =
    if (demo) "demo_campus_vpn_records" else "campus_vpn_records"

internal data class VpnHistory(
    val enabled: Boolean = false,
    val generation: Int = 0,
    val watching: Boolean = false,
    val entries: List<VpnRecord> = emptyList(),
) {
    val epoch get() = if (enabled) generation else 0
    val mode get() = if (watching) -epoch else epoch
}

// Only the tunnel counts packets. A visible screen requests snapshots of those counters.
// Generation changes also invalidate in-flight replies from a previous recording.
internal class VpnRecordLog {
    private val current = MutableStateFlow(VpnHistory())
    val history = current.asStateFlow()
    var configure: ((Int) -> Unit)? = null
    var refresh: (() -> Unit)? = null

    fun enable(enabled: Boolean) {
        if (current.value.enabled == enabled) return
        reset(enabled)
        sync()
    }

    fun sync() = configure?.invoke(current.value.epoch)

    fun reset(enabled: Boolean = current.value.enabled) {
        current.update {
            VpnHistory(enabled, if (it.generation == Int.MAX_VALUE) 1 else it.generation + 1, enabled && it.watching)
        }
    }

    fun watch(visible: Boolean) {
        current.update { it.copy(watching = visible && it.enabled) }
    }

    fun publish(epoch: Int, snapshot: String, domains: Map<String, List<String>>) {
        if (epoch <= 0 || current.value.epoch != epoch || snapshot.length > 96 * 4 * 21) return
        val fields = snapshot.split(',', limit = 96 * 4 + 1)
        if (fields.size % 4 != 0) return
        val rows = LongArray(fields.size)
        for (index in fields.indices) rows[index] = fields[index].toLongOrNull() ?: return
        publish(epoch, vpnRecords(rows, domains))
    }

    fun publish(epoch: Int, entries: List<VpnRecord>) {
        if (epoch <= 0 || entries.isEmpty()) return
        current.update { if (it.epoch == epoch) it.copy(entries = entries) else it }
    }
}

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
