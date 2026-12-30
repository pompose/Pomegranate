package com.chow.pomegranate

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import com.chow.pomegranate.service.electricity.MacMeterNotifications
import com.chow.pomegranate.service.electricity.TrayNotifications
import com.chow.pomegranate.service.electricity.notifications
import com.chow.pomegranate.vpn.*
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.desktop.AppReopenedListener
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.function.IntConsumer
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.stringResource

internal data class TrayLabels(
    val app: String, val open: String, val quit: String, val vpn: String,
    val idle: String, val connecting: String, val online: String, val stopping: String,
    val disconnect: String, val cancel: String,
)

internal data class TrayDisplay(
    val status: String, val speed: String?, val stop: String, val canStop: Boolean, val online: Boolean,
)

internal fun TrayLabels.display(status: VpnStatus, speed: VpnSpeed?): TrayDisplay {
    val description = when (status) {
        VpnStatus.Connecting -> connecting
        VpnStatus.Online -> online
        VpnStatus.Stopping -> stopping
        else -> idle
    }
    return TrayDisplay(
        "$vpn · $description", speed?.label?.takeIf { status == VpnStatus.Online },
        if (status == VpnStatus.Connecting) cancel else disconnect, status.canStop, status == VpnStatus.Online,
    )
}

internal fun VpnConnectionState.stopFromTray() {
    // An action can be queued when the VPN has already started shutting down.
    if (status.value.canStop) stop()
}

@Composable
fun DesktopTrayHost(
    onOpen: () -> Unit, onExit: () -> Unit, onAvailable: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val open by rememberUpdatedState(onOpen)
    val exit by rememberUpdatedState(onExit)
    val available by rememberUpdatedState(onAvailable)
    val bind: @Composable (VpnConnectionState) -> Unit = remember {
        { connection -> TrayEffect(connection, { open() }, { exit() }, { available(it) }) }
    }
    CompositionLocalProvider(LocalVpnTray provides bind, content = content)
}

@Composable
private fun TrayEffect(
    connection: VpnConnectionState, open: () -> Unit, exit: () -> Unit, available: (Boolean) -> Unit,
) {
    val labels = TrayLabels(
        stringResource(Res.string.app_name), stringResource(Res.string.tray_open), stringResource(Res.string.tray_quit),
        stringResource(Res.string.campus_vpn), stringResource(Res.string.vpn_idle), stringResource(Res.string.connecting),
        stringResource(Res.string.vpn_online), stringResource(Res.string.vpn_stopping),
        stringResource(Res.string.disconnect), stringResource(Res.string.cancel),
    )
    val current by rememberUpdatedState(connection)
    val dark = isSystemInDarkTheme()
    var tray by remember { mutableStateOf<TrayBackend?>(null) }
    DisposableEffect(Unit) {
        var disposed = false
        // Shared with the AppKit menu tags in DesktopTray.m. All actions run on the AWT event queue.
        val actions = IntConsumer { action ->
            EventQueue.invokeLater {
                if (!disposed) when (action) {
                    0 -> available(true)
                    1 -> open()
                    2 -> current.stopFromTray()
                    3 -> exit()
                }
            }
        }
        MacVpn.restore()
        val installed = installTray(actions, dark)
        tray = installed
        val reopen = AppReopenedListener { actions.accept(1) }
        val desktop = runCatching {
            Desktop.getDesktop().apply { addAppEventListener(reopen) }
        }.getOrNull()
        onDispose {
            disposed = true
            val _ = runCatching { desktop?.removeAppEventListener(reopen) }
            installed?.close()
            available(false)
        }
    }
    // Keep observing the session when the main window is hidden. No additional timer or network requests.
    LaunchedEffect(tray, connection, labels, dark) {
        val backend = tray ?: return@LaunchedEffect
        if (backend is AwtTray) backend.setDarkTheme(dark)
        combine(connection.status, connection.traffic, labels::display)
            .distinctUntilChanged()
            .collect { backend.update(labels, it) }
    }
}

internal interface TrayBackend : AutoCloseable {
    fun update(labels: TrayLabels, display: TrayDisplay)
}

internal fun installTray(actions: IntConsumer, dark: Boolean): TrayBackend? {
    if (notifications === MacMeterNotifications && MacMeterNotifications.loadFailure == null) {
        try {
            MacTray.install(actions)
            return MacTray
        } catch (_: UnsatisfiedLinkError) {
            // An older native bridge can still use the AWT menu.
        }
    }
    return try {
        if (!SystemTray.isSupported()) null else AwtTray(SystemTray.getSystemTray(), actions, dark)
    } catch (_: Exception) {
        // Keep normal window-close behaviour on desktops without a working notification area.
        null
    }
}

private object MacTray : TrayBackend {
    external fun install(actions: IntConsumer)
    private external fun render(open: String, quit: String, status: String, stop: String, canStop: Boolean,
                                online: Boolean, speed: String?)
    external override fun close()
    override fun update(labels: TrayLabels, display: TrayDisplay) {
        render(labels.open, labels.quit, display.status, display.stop, display.canStop, display.online, display.speed)
    }
}

private class AwtTray(private val system: SystemTray, actions: IntConsumer, dark: Boolean) : TrayBackend {
    private val open = MenuItem().apply { addActionListener { actions.accept(1) } }
    private val status = MenuItem().apply { isEnabled = false }
    private val speed = MenuItem().apply { isEnabled = false }
    private val stop = MenuItem().apply { isEnabled = false; addActionListener { actions.accept(2) } }
    private val quit = MenuItem().apply { addActionListener { actions.accept(3) } }
    private val menu = PopupMenu().apply {
        add(open)
        addSeparator()
        add(status)
        add(stop)
        addSeparator()
        add(quit)
    }
    private var images = AwtTrayImages(system.trayIconSize, dark)
    private val icon: TrayIcon

    init {
        icon = TrayIcon(images.idle, "", menu).apply {
            isImageAutoSize = true
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    if (event.button == MouseEvent.BUTTON1 && event.clickCount == 1) actions.accept(1)
                }
            })
        }
        system.add(icon)
        (notifications as? TrayNotifications)?.icon = icon
        actions.accept(0)
    }

    fun setDarkTheme(dark: Boolean) {
        if (images.dark != dark) images = AwtTrayImages(system.trayIconSize, dark)
    }

    override fun update(labels: TrayLabels, display: TrayDisplay) {
        val image = if (display.online) images.online else images.idle
        if (icon.image !== image) icon.image = image
        open.label = labels.open
        quit.label = labels.quit
        status.label = display.status
        stop.label = display.stop
        stop.isEnabled = display.canStop
        if (display.speed != null) {
            speed.label = display.speed
            if (speed.parent == null) menu.insert(speed, 3)
        } else if (speed.parent != null) menu.remove(speed)
        icon.toolTip = listOfNotNull(labels.app, display.status, display.speed).joinToString("\n")
    }

    override fun close() {
        (notifications as? TrayNotifications)?.icon = null
        system.remove(icon)
    }
}
