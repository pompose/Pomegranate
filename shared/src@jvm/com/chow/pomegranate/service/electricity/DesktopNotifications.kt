package com.chow.pomegranate.service.electricity

import com.chow.pomegranate.Res
import com.chow.pomegranate.meter_mac_app_required
import com.chow.pomegranate.meter_mac_unavailable
import com.chow.pomegranate.meter_tray_unavailable
import java.awt.TrayIcon
import java.net.URI
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource

internal enum class DesktopPermission(val unavailable: StringResource? = null) {
    Allowed,
    Blocked,
    Denied,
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
    val loadFailure by lazy {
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
            -2 -> DesktopPermission.Denied
            else -> DesktopPermission.Unavailable
        }
    }

    override suspend fun post(id: String, title: String, message: String) = withContext(Dispatchers.IO) {
        loadFailure == null && authorization(false) == 1 && send(id, title, message)
    }
}

internal class TrayNotifications(
    override val settings: URI?,
    private val supported: (() -> Boolean)? = null,
) : DesktopNotifications {
    // The application owns the one tray icon shared by VPN and meter alerts.
    @Volatile var icon: TrayIcon? = null
    private val available get() = supported?.invoke() ?: (icon != null)

    override suspend fun permission(request: Boolean) =
        if (available) DesktopPermission.Allowed else DesktopPermission.NoTray

    override suspend fun post(id: String, title: String, message: String): Boolean {
        if (!available) return false
        return withContext(Dispatchers.Main) {
            val current = icon ?: return@withContext false
            current.displayMessage(title, message, TrayIcon.MessageType.INFO)
            true
        }
    }
}
