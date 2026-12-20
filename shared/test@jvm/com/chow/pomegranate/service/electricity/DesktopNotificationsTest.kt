package com.chow.pomegranate.service.electricity

import com.chow.pomegranate.Res
import com.chow.pomegranate.meter_tray_unavailable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class DesktopNotificationsTest {
    @Test
    fun windowsOpensNotificationSettingsAndLinuxUsesTheTray() {
        val windows = assertIs<TrayNotifications>(desktopNotifications("Windows 11"))
        assertEquals("ms-settings:notifications", windows.settings.toString())
        assertNull(assertIs<TrayNotifications>(desktopNotifications("Linux")).settings)
    }

    @Test
    fun missingTrayDoesNotReportASuccessfulDelivery() = runTest {
        var supported = false
        val tray = TrayNotifications(null) { supported }
        assertEquals(Res.string.meter_tray_unavailable, tray.permission(request = true).unavailable)
        assertFalse(tray.post("test", "Test", "Message"))
        supported = true
        assertEquals(DesktopPermission.Allowed, tray.permission())
    }

    @Test
    fun macUsesTheAppIdentityAndNeverPromptsFromAnUnpackagedJvm() = runTest {
        val mac = assertIs<MacMeterNotifications>(desktopNotifications("Mac OS X"))
        assertEquals("id=com.chow.pomegranate", mac.settings.query ?: mac.settings.schemeSpecificPart.substringAfter('?'))
        assertEquals(DesktopPermission.NoMacApp, mac.permission())
        assertFalse(mac.post("test", "Test", "Message"))
    }
}
