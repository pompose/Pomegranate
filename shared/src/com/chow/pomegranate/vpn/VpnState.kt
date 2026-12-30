package com.chow.pomegranate.vpn

import com.chow.pomegranate.*
import com.chow.pomegranate.session.LocalAccount
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.StringResource

internal enum class VpnStatus(val label: StringResource) {
    Idle(Res.string.vpn_idle),
    Connecting(Res.string.connecting),
    Online(Res.string.vpn_online),
    Paused(Res.string.vpn_paused),
    Stopping(Res.string.vpn_stopping),
    Denied(Res.string.vpn_denied),
    NetworkChanged(Res.string.vpn_network_changed),
    Offline(Res.string.vpn_offline),
    GatewayDnsError(Res.string.vpn_gateway_dns_error),
    ServiceError(Res.string.vpn_service_error),
    LibraryError(Res.string.vpn_library_error),
    TrustStoreError(Res.string.vpn_trust_store_error),
    InterfaceError(Res.string.vpn_interface_error),
    PasswordRequired(Res.string.password_required),
    DesktopMissing(Res.string.vpn_desktop_missing),
    DesktopPermission(Res.string.vpn_desktop_permission),
    MacLocation(Res.string.vpn_mac_location),
    MacRestart(Res.string.vpn_mac_restart),
    Invalid(Res.string.vpn_invalid),
    InitError(Res.string.vpn_init_error),
    NetworkError(Res.string.vpn_network_error),
    CertificateError(Res.string.vpn_cert_error),
    LoginError(Res.string.vpn_auth_error),
    TunnelError(Res.string.vpn_tunnel_error),
    TunnelDenied(Res.string.vpn_tunnel_denied),
    SessionRejected(Res.string.vpn_session_rejected),
    GatewayError(Res.string.vpn_gateway_error),
    InitialConfigReadError(Res.string.vpn_initial_config_read_error),
    NetworkConfigReadError(Res.string.vpn_network_config_read_error),
    ConfigHeaderError(Res.string.vpn_config_header_error),
    ConfigTooLarge(Res.string.vpn_config_too_large),
    ConfigParseError(Res.string.vpn_config_parse_error),
    NoIpv4(Res.string.vpn_no_ipv4),
    TunnelIoError(Res.string.vpn_tunnel_io_error),
    ConfigWriteError(Res.string.vpn_config_write_error),
    RouteError(Res.string.vpn_route_error),
    Lost(Res.string.vpn_lost),
    Timeout(Res.string.vpn_timeout);

    val canStop get() = this == Connecting || this == Online
    val busy get() = canStop || this == Stopping
    val failure get() = !busy && this != Idle && this != Paused && this != PasswordRequired
}

// Shared with tunnel-result.h, passed directly by JNI or the packaged desktop client.
internal fun arrayFailure(code: Int): VpnStatus? = when (code) {
    8 -> VpnStatus.TunnelDenied
    9 -> VpnStatus.SessionRejected
    10 -> VpnStatus.GatewayError
    11 -> VpnStatus.InitialConfigReadError
    12 -> VpnStatus.NetworkConfigReadError
    13 -> VpnStatus.ConfigHeaderError
    14 -> VpnStatus.ConfigTooLarge
    15 -> VpnStatus.ConfigParseError
    16 -> VpnStatus.NoIpv4
    17 -> VpnStatus.TunnelIoError
    18 -> VpnStatus.ConfigWriteError
    else -> null
}

internal expect fun stopNativeVpn()

internal object VpnState : VpnConnectionState(::stopNativeVpn)

internal open class VpnConnectionState(val stop: () -> Unit) {
    private val current = MutableStateFlow(VpnStatus.Idle)
    val status = current.asStateFlow()
    // A failed attempt may leave the same status as the preceding attempt. Each gets
    // its own message, without replaying the last error when a screen is reopened.
    private val feedback = MutableSharedFlow<StringResource?>(
        extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages = feedback.asSharedFlow()
    var automaticSession = false
        private set
    private var silentStart = false
    val traffic = MutableStateFlow<VpnSpeed?>(null)
    var routeDomains: Map<String, List<String>> = emptyMap()
    val records = VpnRecordLog()
    var refreshTraffic: (() -> Unit)? = null
    var activeSite: VpnSite? = null
    var activeUser: String? = null

    fun message(resource: StringResource?) {
        val _ = feedback.tryEmit(resource)
    }

    fun begin(automatic: Boolean) {
        automaticSession = automatic
        silentStart = automatic
        if (!automatic) message(null)
    }

    fun transition(next: VpnStatus) {
        if (!next.busy) {
            activeUser = null
            routeDomains = emptyMap()
            if (current.value.busy) records.reset()
        }
        if (next == VpnStatus.Online && current.value != next) records.sync()
        current.value = next
        if (next.failure && !silentStart) message(next.label)
        if (!next.busy || next == VpnStatus.Online) silentStart = false
    }

    fun report(error: VpnStatus) {
        if (!current.value.busy) transition(error)
    }
}

internal fun VpnSite.canReusePassword(user: String, account: LocalAccount?): Boolean =
    address == VpnSite().address && account != null && !account.isDemo &&
        user.isNotBlank() && user.trim() == account.userId

internal suspend fun VpnSite.resolvePassword(
    user: String, typed: String, account: LocalAccount?, lookup: suspend (String) -> String?,
): String? {
    if (typed.isNotEmpty()) return typed
    if (!canReusePassword(user, account)) return null
    return lookup(user.trim())?.takeIf { it.isNotBlank() }
}
