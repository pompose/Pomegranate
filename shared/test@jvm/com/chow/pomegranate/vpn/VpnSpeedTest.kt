package com.chow.pomegranate.vpn

import kotlin.test.Test
import kotlin.test.assertEquals

class VpnSpeedTest {
    @Test fun usesElapsedTimeAndHandlesIdleAndResets() {
        val meter = VpnMeter()
        assertEquals(VpnSpeed(), meter.sample(100, 10, 20))
        assertEquals(VpnSpeed(1024, 2048), meter.sample(1600, 1546, 3092))
        assertEquals(VpnSpeed(), meter.sample(2600, 1546, 3092))
        assertEquals(VpnSpeed(), meter.sample(3600, 0, 0))
        assertEquals(VpnSpeed(), meter.sample(3600, 20, 40))
    }

    @Test fun compactRatesKeepUnitsAndLimitPrecisionOnNarrowCards() {
        assertEquals("817 KB", vpnBytes(836608, compact = true))
        assertEquals("818 KB", vpnBytes(837222, compact = true))
        assertEquals("2.5 MB", vpnBytes(2621440, compact = true))
        assertEquals("817.0 KB", vpnBytes(836608))
    }

    @Test fun labelsUseUploadThenDownload() {
        assertEquals("↑ 0 B/s   ↓ 500 B/s", VpnSpeed(0, 500).label)
        assertEquals("↑ 1.5 KB/s   ↓ 2.0 MB/s", VpnSpeed(1536, 2097152).label)
    }
}
