package com.chow.pomegranate.vpn

import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.CertPathValidator
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

// Never search the current directory or invoke a shell with form input.
internal fun bundledClient(launcher: File, os: String): File {
    require(launcher.isAbsolute)
    val bin = launcher.parentFile
    return when {
        os.startsWith("Windows", true) -> File(bin, "app/campus-vpn/openconnect.exe")
        os.startsWith("Mac", true) -> File(bin.parentFile, "app/campus-vpn/openconnect")
        else -> File(bin.parentFile, "lib/app/campus-vpn/openconnect")
    }
}

internal fun packagedVpnClient(): File? = System.getProperty("jpackage.app-path")?.let { path ->
    bundledClient(File(path), System.getProperty("os.name")).takeIf { it.isFile && it.canExecute() }
}

internal fun desktopClient(): File? {
    packagedVpnClient()?.let { return it }
    val candidates = if (File.separatorChar == '\\') {
        listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)")).flatMap {
            listOf(File(it, "OpenConnect/openconnect.exe"), File(it, "OpenConnect-GUI/openconnect.exe"))
        }
    } else listOf("/usr/sbin", "/usr/bin", "/opt/homebrew/bin", "/opt/homebrew/sbin",
        "/usr/local/bin", "/usr/local/sbin", "/opt/local/sbin").map { File(it, "openconnect") }
    return candidates.firstOrNull { it.isFile && it.canExecute() }
}

internal fun desktopArguments(site: VpnSite, user: String, ca: File?) = buildList {
    add("--protocol=array")
    add("--non-inter")
    add("--no-dtls")
    add("--form-entry=form:method=")
    add("--user=$user")
    add("--passwd-on-stdin")
    if (ca != null && site.address == VpnSite().address) add("--cafile=${ca.absolutePath}")
    add(site.url)
}

internal fun desktopStatus(line: String, bundled: Boolean = true): VpnStatus? = when {
    line.startsWith("POM_ARRAY_ERROR ") -> line.substringAfter(' ').toIntOrNull()?.let(::arrayFailure)
    // OpenConnect prints this before opening utun. Only legacy system clients lack the TUN counters.
    !bundled && line.startsWith("Configured as ") -> VpnStatus.Online
    "Server certificate verify failed" in line || "certificate verification failed" in line -> VpnStatus.CertificateError
    "No ANsession cookie" in line || "obtain return -1" == line || "Invalid credentials" in line -> VpnStatus.LoginError
    "Permission denied" in line || "Operation not permitted" in line || "Failed to open tun" in line ||
        "Failed to create tun" in line || "Failed to configure" in line -> VpnStatus.DesktopPermission
    "Unknown VPN protocol" in line || "unrecognized option" in line || "Failed to spawn script" in line ||
        "DNS and routing are not configured" in line || (line.startsWith("Script '") && "returned error 127" in line) ->
        VpnStatus.DesktopMissing
    line.startsWith("Script '") && ("returned error" in line || "exited abnormally" in line) -> VpnStatus.RouteError
    "Unexpected 403 result from server" in line -> VpnStatus.TunnelDenied
    "Unexpected 401 result from server" in line || "Unexpected 302 result from server" in line -> VpnStatus.SessionRejected
    "Short write in Array JSON negotiation" in line -> VpnStatus.ConfigWriteError
    "Failed to read Array JSON response" in line -> VpnStatus.NetworkConfigReadError
    "Unexpected response to Array JSON request" in line -> VpnStatus.ConfigHeaderError
    "Failed to parse Array JSON response" in line -> VpnStatus.ConfigParseError
    "No IP address received. Aborting" in line -> VpnStatus.NoIpv4
    "Creating SSL connection failed" in line -> VpnStatus.TunnelError
    else -> null
}

// Only supply the school intermediate if its certificate path validates against a JVM trust anchor.
private fun schoolIssuer(roots: Array<java.security.cert.X509Certificate>): ByteArray? = runCatching {
    val encoded = checkNotNull(DesktopTunnel::class.java.getResourceAsStream("/campus-vpn/gateway-issuer.pem"))
        .use { it.readBytes() }
    val certificates = CertificateFactory.getInstance("X.509")
    val issuer = certificates.generateCertificate(encoded.inputStream())
    val options = PKIXParameters(roots.map { TrustAnchor(it, null) }.toSet()).apply { isRevocationEnabled = false }
    CertPathValidator.getInstance("PKIX").validate(certificates.generateCertPath(listOf(issuer)), options)
    encoded
}.getOrNull()

// Standalone OpenSSL builds may lack a default CA path. Supply the JVM roots.
private fun desktopTrust(school: Boolean): File {
    val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    managers.init(null as KeyStore?)
    val roots = managers.trustManagers.filterIsInstance<X509TrustManager>().single().acceptedIssuers
    check(roots.isNotEmpty())
    val encoder = Base64.getMimeEncoder(64, byteArrayOf(10))
    val file = Files.createTempFile("pomegranate-vpn-", ".pem").toFile()
    try {
        file.bufferedWriter().use { out ->
            roots.forEach {
                out.appendLine("-----BEGIN CERTIFICATE-----")
                out.appendLine(encoder.encodeToString(it.encoded))
                out.appendLine("-----END CERTIFICATE-----")
            }
            if (school) schoolIssuer(roots)?.let { out.appendLine(it.decodeToString()) }
        }
        return file
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}

internal fun desktopSpeed(line: String, meter: VpnMeter, millis: Long): VpnSpeed? {
    if (!line.startsWith("POM_ARRAY_BYTES ")) return null
    val parts = line.split(' ')
    if (parts.size != 3) return null
    val tx = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val rx = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    return meter.sample(millis, tx, rx)
}

internal actual fun stopNativeVpn() = if (MacVpn.embedded) MacVpn.stop() else DesktopTunnel.stop()

internal object DesktopTunnel {
    private class Attempt {
        @Volatile var process: Process? = null
        @Volatile var end: VpnStatus? = null
    }
    @Volatile private var active: Attempt? = null

    init {
        Runtime.getRuntime().addShutdownHook(Thread {
            active?.process?.let {
                it.destroy()
                if (!it.waitFor(4, TimeUnit.SECONDS)) it.destroyForcibly()
            }
        })
    }

    @Synchronized
    fun connect(site: VpnSite, user: String, password: String, routes: Set<Ipv4Route>) {
        if (MacVpn.embedded) return MacVpn.connect(site, user, password, routes)
        if (active != null) return
        if ('\n' in password || '\r' in password) return VpnState.report(VpnStatus.Invalid)
        val client = desktopClient() ?: return VpnState.report(VpnStatus.DesktopMissing)
        val attempt = Attempt()
        active = attempt
        VpnState.activeSite = site
        VpnState.transition(VpnStatus.Connecting)
        val bytes = password.encodeToByteArray()
        thread(isDaemon = true, name = "CampusVPN") { run(attempt, client, site, user, bytes, routes) }
    }

    @Synchronized
    fun stop() {
        active?.let { cancel(it, VpnStatus.Idle) }
    }

    @Synchronized
    private fun cancel(attempt: Attempt, reason: VpnStatus) {
        if (active !== attempt || attempt.end != null) return
        if (reason == VpnStatus.Timeout && VpnState.status.value != VpnStatus.Connecting) return
        attempt.end = reason
        VpnState.transition(VpnStatus.Stopping)
        attempt.process?.let { process ->
            thread(isDaemon = true) {
                process.destroy()
                if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            }
        }
    }

    private fun run(
        attempt: Attempt, client: File, site: VpnSite, user: String, bytes: ByteArray, routes: Set<Ipv4Route>,
    ) {
        var ca: File? = null
        var wrapper: File? = null
        var result = VpnStatus.NetworkError
        val timeout = thread(isDaemon = true) {
            try {
                Thread.sleep(35000)
                cancel(attempt, VpnStatus.Timeout)
            } catch (_: InterruptedException) { /* completed */ }
        }
        try {
            ca = try { desktopTrust(site.address == VpnSite().address) } catch (_: Exception) {
                result = VpnStatus.TrustStoreError
                return
            }
            val script = desktopScript(client) ?: run {
                result = VpnStatus.DesktopMissing
                return
            }
            wrapper = createRouteWrapper(script, routes)
            val command = if (File.separatorChar == '\\') wrapper.absolutePath
                else "/bin/sh '" + wrapper.absolutePath.replace("'", "'\\''") + "'"
            val args = desktopArguments(site, user, ca)
            val builder = ProcessBuilder(listOf(client.absolutePath, "--script=$command") + args)
                .redirectErrorStream(true).directory(client.parentFile)
            builder.environment()["LC_ALL"] = "C"
            builder.environment()["SSL_CERT_FILE"] = ca.absolutePath
            val bundled = client == packagedVpnClient()
            var recording = VpnState.records.history.value.epoch
            if (bundled) builder.environment()["POM_RECORD_EPOCH"] = recording.toString()
            val meter = VpnMeter()
            val process = synchronized(this) {
                if (attempt.end != null) return
                builder.start().also { attempt.process = it }
            }
            try {
                process.outputStream.apply {
                    write(bytes)
                    write(10)
                    flush()
                    if (!bundled) close()
                }
            } finally {
                bytes.fill(0)
            }
            // Only a bundled client reads controls after consuming the password.
            val controls = if (bundled) DataOutputStream(process.outputStream) else null
            // Never forward client output to logs. Only expose known state changes.
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.startsWith("POM_ARRAY_RECORDS ")) {
                        if (bundled) {
                            val fields = line.split(' ', limit = 3)
                            val epoch = fields.getOrNull(1)?.toIntOrNull()
                            if (epoch != null && fields.size == 3) {
                                VpnState.records.publish(epoch, fields[2], VpnState.routeDomains)
                            }
                        }
                        return@forEach
                    }
                    val status = if (line.startsWith("POM_ARRAY_BYTES ")) {
                        val speed = desktopSpeed(line, meter, System.nanoTime() / 1_000_000) ?: return@forEach
                        val history = VpnState.records.history.value
                        if (controls != null && (recording != history.epoch || history.watching)) {
                            // A closing process can stop reading before its final status is delivered.
                            try {
                                controls.writeInt(if (history.watching) history.epoch or Int.MIN_VALUE else history.epoch)
                                controls.flush()
                                recording = history.epoch
                            } catch (_: java.io.IOException) {
                                // Keep draining exit diagnostics.
                            }
                        }
                        if (VpnState.status.value == VpnStatus.Online) {
                            VpnState.traffic.value = speed
                            return@forEach
                        }
                        // The packaged mainloop publishes its first sample only after tun_is_up().
                        if (!bundled || VpnState.status.value != VpnStatus.Connecting) return@forEach
                        VpnStatus.Online
                    } else desktopStatus(line, bundled) ?: return@forEach
                    if (status == VpnStatus.DesktopMissing || status == VpnStatus.DesktopPermission ||
                        status == VpnStatus.RouteError
                    ) {
                        // Some clients continue printing "Configured as" even when the script failed.
                        cancel(attempt, status)
                    } else if (status == VpnStatus.Online) {
                        synchronized(this) {
                            if (attempt.end == null) VpnState.transition(status)
                        }
                        timeout.interrupt()
                        result = VpnStatus.Lost
                    } else if (result == VpnStatus.NetworkError) result = status
                }
            }
            process.waitFor()
        } catch (_: Exception) {
            result = VpnStatus.InitError
        } finally {
            bytes.fill(0)
            timeout.interrupt()
            attempt.process?.takeIf { it.isAlive }?.destroy()
            wrapper?.delete()
            ca?.delete()
            synchronized(this) {
                active = null
                VpnState.traffic.value = null
                VpnState.activeSite = null
                VpnState.transition(attempt.end ?: result)
            }
        }
    }
}
