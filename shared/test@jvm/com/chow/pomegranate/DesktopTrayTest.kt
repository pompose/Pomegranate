package com.chow.pomegranate

import com.chow.pomegranate.vpn.VpnConnectionState
import com.chow.pomegranate.vpn.VpnSpeed
import com.chow.pomegranate.vpn.VpnStatus
import java.awt.Dimension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopTrayTest {
    private val labels = TrayLabels("App", "Open", "Quit", "VPN", "Idle", "Connecting",
        "Online", "Stopping", "Disconnect", "Cancel")
    private val speed = VpnSpeed(12_800, 1_572_864)

    @Test
    fun trayGlyphKeepsItsSilhouetteAndCutsOutTheOnlineCheck() {
        for (side in listOf(16, 20, 22, 24, 32, 48)) {
            for (dark in listOf(false, true)) {
                val icons = AwtTrayImages(Dimension(side, side), dark)
                val foreground = if (dark) -1 else 0xff000000.toInt()
                assertEquals(foreground, icons.idle.getRGB(side / 2, side / 2))
                assertEquals(0, icons.online.getRGB(0, 0))
                val cutout = (0 until side).sumOf { x ->
                    (0 until side).count { y ->
                        val idle = icons.idle.getRGB(x, y) ushr 24
                        val online = icons.online.getRGB(x, y) ushr 24
                        if (y < side / 3 || y > side * 4 / 5) assertEquals(idle, online)
                        idle == 255 && online < 128
                    }
                }
                assertTrue(cutout > side / 3)
            }
        }
    }

    @Test
    fun speedAndActionsFollowTheSession() {
        val online = labels.display(VpnStatus.Online, speed)
        assertEquals("VPN · Online", online.status)
        assertEquals("↑ 12.5 KB/s   ↓ 1.5 MB/s", online.speed)
        assertTrue(online.canStop)
        assertEquals("Disconnect", online.stop)
        val connecting = labels.display(VpnStatus.Connecting, speed)
        assertEquals("Cancel", connecting.stop)
        assertTrue(connecting.canStop)
        assertNull(connecting.speed)
        for (state in VpnStatus.entries.filterNot { it.canStop }) {
            val display = labels.display(state, speed)
            assertNull(display.speed)
            assertFalse(display.online)
            assertFalse(display.canStop)
        }
    }

    @Test
    fun queuedDisconnectOnlyStopsAnActiveSession() {
        var stops = 0
        val connection = VpnConnectionState { stops++ }
        connection.stopFromTray()
        connection.transition(VpnStatus.Connecting)
        connection.stopFromTray()
        assertEquals(1, stops)
        connection.transition(VpnStatus.Stopping)
        connection.stopFromTray()
        connection.transition(VpnStatus.DesktopPermission)
        connection.stopFromTray()
        assertEquals(1, stops)
        connection.transition(VpnStatus.Online)
        connection.stopFromTray()
        assertEquals(2, stops)
    }
}
