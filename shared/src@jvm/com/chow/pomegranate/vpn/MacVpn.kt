package com.chow.pomegranate.vpn

import com.chow.pomegranate.Res
import com.chow.pomegranate.vpn_mac_approval
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import java.awt.EventQueue
import java.io.File

internal fun interface MacVpnEvent : Callback {
    fun invoke(kind: String, name: String?, server: String?, port: Int, millis: Long, sent: Long, received: Long)
}

internal interface MacVpnLibrary : Library {
    fun pom_vpn_install(event: MacVpnEvent)
    fun pom_vpn_connect(name: String, host: String, port: Int, user: String, password: String, routes: String)
    fun pom_vpn_stop()
    fun pom_vpn_record(generation: Int)
    fun pom_vpn_snapshot()
}

// Only the macOS app signed with the Packet Tunnel entitlement embeds this bridge.
internal object MacVpn {
    private val contents = System.getProperty("jpackage.app-path")
        ?.takeIf { System.getProperty("os.name").startsWith("Mac", ignoreCase = true) }
        ?.let { File(it).parentFile?.parentFile }
    val embedded = contents?.resolve("Library/SystemExtensions/com.chow.pomegranate.MacCampusTunnel.systemextension")?.isDirectory == true
    @Volatile var prepared = false
        private set
    private var meter = VpnMeter()

    // Keep a strong reference for the lifetime of the native delegate.
    private val callback = MacVpnEvent { kind, name, server, port, millis, sent, received ->
        EventQueue.invokeLater {
            when (kind) {
                "approval" -> {
                    prepared = false
                    VpnState.message(Res.string.vpn_mac_approval)
                }
                "traffic" -> if (VpnState.status.value == VpnStatus.Online) {
                    VpnState.traffic.value = meter.sample(millis, sent, received)
                }
                "records" -> if (name != null && VpnState.status.value == VpnStatus.Online) {
                    VpnState.records.publish(port, name, VpnState.routeDomains)
                }
                else -> {
                    val status = VpnStatus.entries.find { it.name == kind } ?: VpnStatus.InitError
                    if (status == VpnStatus.Online) prepared = true
                    if (status == VpnStatus.Denied || status == VpnStatus.DesktopPermission) prepared = false
                    if (status != VpnStatus.Online) {
                        meter = VpnMeter()
                        VpnState.traffic.value = null
                    }
                    if (!status.busy) VpnState.activeSite = null
                    else if (VpnState.activeSite == null) {
                        VpnState.activeSite = VpnSite.parse(name.orEmpty(), server.orEmpty(), port.toString())
                    }
                    VpnState.transition(status)
                }
            }
        }
    }

    private val library by lazy {
        if (!embedded) return@lazy null
        val path = requireNotNull(contents).resolve("Frameworks/libCampusVPN.dylib")
        try {
            val api = Native.load(path.absolutePath, MacVpnLibrary::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
            api.pom_vpn_install(callback)
            VpnState.records.configure = api::pom_vpn_record
            VpnState.records.refresh = api::pom_vpn_snapshot
            VpnState.records.sync()
            api
        } catch (_: LinkageError) {
            null
        }
    }

    fun restore() {
        if (embedded) library
    }

    fun connect(site: VpnSite, user: String, password: String, routes: Set<Ipv4Route>) {
        if (VpnState.status.value.busy) return
        val api = library ?: return VpnState.report(VpnStatus.LibraryError)
        if ('\u0000' in user || '\u0000' in password) return VpnState.report(VpnStatus.Invalid)
        VpnState.activeSite = site
        VpnState.transition(VpnStatus.Connecting)
        val networks = routes.joinToString("\n") { "${it.host}/${it.netmask}" }
        api.pom_vpn_connect(site.name, site.host, site.port, user, password, networks)
    }

    fun stop() {
        if (!VpnState.status.value.canStop) return
        VpnState.transition(VpnStatus.Stopping)
        library?.pom_vpn_stop()
    }
}
