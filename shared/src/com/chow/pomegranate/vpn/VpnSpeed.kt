package com.chow.pomegranate.vpn

internal data class VpnSpeed(val upload: Long = 0, val download: Long = 0) {
    val label get() = "↑ ${vpnBytes(upload)}/s   ↓ ${vpnBytes(download)}/s"
}

internal fun vpnBytes(bytes: Long, compact: Boolean = false): String {
    if (bytes < 1024) return "$bytes B"
    val scale = when {
        bytes >= 1L shl 30 -> 30
        bytes >= 1L shl 20 -> 20
        else -> 10
    }
    val unit = when (scale) {
        30 -> "GB"
        20 -> "MB"
        else -> "KB"
    }
    val value = bytes.toDouble() / (1L shl scale)
    if (compact && value >= 99.95) return "${(value + 0.5).toLong()} $unit"
    val tenths = (value * 10 + 0.5).toLong()
    return "${tenths / 10}.${tenths % 10} $unit"
}

// OpenConnect reports cumulative tunnel bytes. Use elapsed time, including delayed samples.
internal class VpnMeter {
    private var time = -1L
    private var sent = 0L
    private var received = 0L

    fun sample(nowMillis: Long, upload: Long, download: Long): VpnSpeed {
        val elapsed = nowMillis - time
        fun perSecond(delta: Long) = (delta.coerceAtLeast(0) * 1000.0 / elapsed).toLong()
        val speed = if (time < 0 || elapsed <= 0) VpnSpeed()
        else VpnSpeed(perSecond(upload - sent), perSecond(download - received))
        time = nowMillis
        sent = upload
        received = download
        return speed
    }
}
