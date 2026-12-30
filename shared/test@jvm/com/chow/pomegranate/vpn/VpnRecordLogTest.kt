package com.chow.pomegranate.vpn

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class VpnRecordLogTest {
    private val sample = "${(0xc000020aL shl 24) or (6L shl 16) or 443L},120,80,100"
    private val domains = mapOf("192.0.2.10" to listOf("campus.example"))

    @Test
    fun countsWithoutViewerAndRejectsStaleReplies() {
        val connection = VpnConnectionState {}
        val log = connection.records
        val history = log.history
        val modes = mutableListOf<Int>()
        log.configure = { modes += it }
        connection.transition(VpnStatus.Online)
        log.watch(true)
        assertEquals(0, history.value.mode)
        log.enable(true)
        val epoch = history.value.mode
        assertTrue(epoch > 0)
        assertEquals(epoch, modes.last())
        log.watch(true)
        assertEquals(-epoch, history.value.mode)
        log.watch(false)
        log.publish(epoch, sample, domains)
        assertEquals("192.0.2.10:443", history.value.entries.single().destination)
        assertEquals(listOf("campus.example"), history.value.entries.single().domains)
        log.enable(false)
        assertEquals(0, modes.last())
        assertTrue(history.value.entries.isEmpty())
        log.enable(true)
        assertNotEquals(epoch, history.value.mode)
        log.publish(epoch, sample, domains)
        assertTrue(history.value.entries.isEmpty())
        val second = history.value.epoch
        log.publish(second, sample, domains)
        connection.transition(VpnStatus.Idle)
        connection.transition(VpnStatus.Connecting)
        connection.transition(VpnStatus.Online)
        log.publish(second, sample, domains)
        assertTrue(history.value.entries.isEmpty())
        assertTrue(history.value.enabled)
        assertNotEquals(second, modes.last())
    }

    @Test
    fun malformedOrOversizedSnapshotsDoNotReplaceTheLastGoodOne() {
        val log = VpnRecordLog()
        log.enable(true)
        val epoch = log.history.value.epoch
        log.publish(epoch, sample, domains)
        for (invalid in listOf("", "0,1,2,3", "1,2,3,4,5", "1,2,x,4", List(97) { sample }.joinToString(","))) {
            log.publish(epoch, invalid, emptyMap())
            assertEquals(listOf("campus.example"), log.history.value.entries.single().domains)
        }
        assertNotEquals(vpnRecordPreferenceKey(true), vpnRecordPreferenceKey(false))
    }

    @Test
    fun desktopAutoConnectAvoidsTunnelAndUnknownInterfaces() {
        assertEquals(VpnConflict.Clear, desktopConflict("en0", "Wi-Fi", false, true))
        assertEquals(VpnConflict.Other, desktopConflict("utun4", "utun4", true, false))
        assertEquals(VpnConflict.Other, desktopConflict("eth1", "Wintun Userspace Tunnel", false, true))
        assertEquals(VpnConflict.Other, desktopConflict("wg0", "wg0", false, true))
        val unknown = desktopConflict("test", "test", false, false)
        assertFalse(VpnNetwork("test", true, unknown, prepared = true).mayAutoConnect(VpnPreference.Automatic))
    }
}
