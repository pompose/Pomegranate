package com.chow.pomegranate.vpn

import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Base64
import androidx.annotation.Keep
import java.io.File
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** One blocking call owns all OpenConnect callbacks and the borrowed file descriptors. */
@Keep
internal class ArrayTunnel(
    private val service: VpnService,
    private val site: VpnSite,
    private val routes: Set<Ipv4Route>,
    private val cancelled: () -> Boolean,
    private val registerCommand: (Int) -> Boolean,
    private val onTraffic: (Long, Long) -> Unit,
    private val onConnected: () -> Unit,
) {
    private var interfaceError: VpnStatus? = null
    private var address: String? = null
    private val excludes = mutableSetOf<Ipv4Route>()
    private var tun: ParcelFileDescriptor? = null

    private external fun runTunnel(
        endpoint: ByteArray, account: ByteArray, password: ByteArray, caFd: Int,
    ): Int

    fun run(account: ByteArray, password: ByteArray): VpnStatus {
        require(account.size in 1..256 && password.size in 1..1024)
        System.loadLibrary("campusvpn")
        return try {
            val roots = try { trustedRoots() } catch (_: Exception) { return VpnStatus.TrustStoreError }
            roots.use { ca ->
                if (cancelled()) return VpnStatus.Idle
                when (val result = runTunnel(site.url.encodeToByteArray(), account, password, ca.fd)) {
                    2 -> interfaceError ?: try {
                        if (!cancelled()) InetAddress.getAllByName(site.host)
                        VpnStatus.NetworkError
                    } catch (_: UnknownHostException) {
                        VpnStatus.GatewayDnsError
                    }
                    3 -> VpnStatus.CertificateError
                    4 -> VpnStatus.LoginError
                    5 -> interfaceError ?: VpnStatus.TunnelError
                    6 -> interfaceError ?: VpnStatus.RouteError
                    7 -> VpnStatus.Lost
                    in 8..18 -> arrayFailure(result) ?: VpnStatus.TunnelError
                    19 -> interfaceError ?: VpnStatus.InterfaceError
                    else -> VpnStatus.InitError
                }
            }
        } finally {
            tun?.close()
        }
    }

    // OpenSSL cannot use Android's hashed certificate directory directly. Only expose
    // trusted public roots via a private, immediately unlinked file for this connection.
    private fun trustedRoots(): ParcelFileDescriptor {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val roots = factory.trustManagers.filterIsInstance<X509TrustManager>().single().acceptedIssuers
        check(roots.isNotEmpty())
        val file = File.createTempFile("roots", ".pem", service.cacheDir)
        try {
            file.bufferedWriter().use { out ->
                for (cert in roots) {
                    out.appendLine("-----BEGIN CERTIFICATE-----")
                    out.appendLine(Base64.encodeToString(cert.encoded, Base64.NO_WRAP))
                    out.appendLine("-----END CERTIFICATE-----")
                }
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally {
            file.delete()
        }
    }

    private fun commandPipe(fd: Int) = registerCommand(fd)

    // Array opens a final TLS connection to sign out after OC_CMD_CANCEL.
    private fun protectSocket(fd: Int): Boolean = service.protect(fd).also {
        if (!it) interfaceError = VpnStatus.InterfaceError
    }

    private fun configure(kind: Int, value: String): Boolean = try {
        require(excludes.size < 2048)
        val route = Ipv4Route.parse(value)
        when (kind) {
            0 -> address = route.host
            1, 2 -> Unit // Keep system DNS and only install the account allowlist.
            3 -> excludes.add(route)
            else -> error("Unknown network option")
        }
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun establish(mtu: Int): Int {
        if (cancelled()) return -1
        return try {
            val builder = service.Builder()
                .setSession(site.name)
                .setMtu(mtu.coerceIn(1280, 1500))
                .addAddress(requireNotNull(address), 32)
                .allowFamily(OsConstants.AF_INET6)
            // No application allowlist. All apps in this Android user profile participate.
            campusRoutes(routes, excludes).forEach { builder.addRoute(it.host, it.prefix) }
            interfaceError = VpnStatus.InterfaceError
            tun = builder.establish()
            interfaceError = if (tun == null) VpnStatus.Denied else null
            tun?.fd ?: -1
        } catch (_: SecurityException) {
            interfaceError = VpnStatus.Denied
            -1
        } catch (_: RuntimeException) {
            -1
        }
    }

    private fun traffic(upload: Long, download: Long) = onTraffic(upload, download)

    private fun recordMode(): Int = VpnState.records.history.value.mode

    private fun records(generation: Int, rows: LongArray) {
        VpnState.records.publish(generation, vpnRecords(rows, VpnState.routeDomains))
    }

    private fun connected() = onConnected()
}
