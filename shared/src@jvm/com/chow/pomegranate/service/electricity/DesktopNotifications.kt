package com.chow.pomegranate.service.electricity

import com.chow.pomegranate.Res
import com.chow.pomegranate.meter_mac_app_required
import com.chow.pomegranate.meter_mac_unavailable
import com.chow.pomegranate.meter_tray_unavailable
import java.awt.Color
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.net.URI
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource

internal enum class DesktopPermission(val unavailable: StringResource? = null) {
    Allowed,
    Blocked,
    NoTray(Res.string.meter_tray_unavailable),
    NoMacApp(Res.string.meter_mac_app_required),
    Unavailable(Res.string.meter_mac_unavailable),
}

internal interface DesktopNotifications {
    val settings: URI?
    suspend fun permission(request: Boolean = false): DesktopPermission
    suspend fun post(id: String, title: String, message: String): Boolean
}

internal fun desktopNotifications(os: String): DesktopNotifications = when {
    os.startsWith("Mac", ignoreCase = true) -> MacMeterNotifications
    os.startsWith("Windows", ignoreCase = true) -> TrayNotifications(URI("ms-settings:notifications"))
    else -> TrayNotifications(null)
}

internal object MacMeterNotifications : DesktopNotifications {
    override val settings = URI("x-apple.systempreferences:com.apple.Notifications-Settings.extension?id=com.chow.pomegranate")

    // 通过 jpackage 启动时，主程序在 Contents/MacOS，动态库在 Contents/app。
    private val loadFailure by lazy {
        val launcher = System.getProperty("jpackage.app-path") ?: return@lazy DesktopPermission.NoMacApp
        try {
            System.load(Path.of(launcher).parent.parent.resolve("app/libMeterNotifications.dylib").toString())
            null
        } catch (_: UnsatisfiedLinkError) {
            DesktopPermission.Unavailable
        }
    }

    private external fun authorization(request: Boolean): Int
    private external fun send(identifier: String, title: String, body: String): Boolean

    override suspend fun permission(request: Boolean) = withContext(Dispatchers.IO) {
        loadFailure?.let { return@withContext it }
        when (authorization(request)) {
            1 -> DesktopPermission.Allowed
            0 -> DesktopPermission.Blocked
            else -> DesktopPermission.Unavailable
        }
    }

    override suspend fun post(id: String, title: String, message: String) = withContext(Dispatchers.IO) {
        loadFailure == null && authorization(false) == 1 && send(id, title, message)
    }
}

internal class TrayNotifications(
    override val settings: URI?,
    private val supported: () -> Boolean = SystemTray::isSupported,
) : DesktopNotifications {
    private val icon by lazy {
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color(0xEF5440)
            fillOval(2, 4, 28, 28)
            color = Color(0xFFC145)
            fillRect(12, 0, 8, 6)
            dispose()
        }
        TrayIcon(image, "小石榴").apply {
            isImageAutoSize = true
            SystemTray.getSystemTray().add(this)
        }
    }

    override suspend fun permission(request: Boolean) =
        if (supported()) DesktopPermission.Allowed else DesktopPermission.NoTray

    override suspend fun post(id: String, title: String, message: String): Boolean {
        if (!supported()) return false
        return withContext(Dispatchers.Main) {
            icon.displayMessage(title, message, TrayIcon.MessageType.INFO)
            true
        }
    }
}
