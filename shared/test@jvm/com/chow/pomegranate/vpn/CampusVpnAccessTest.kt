package com.chow.pomegranate.vpn

import com.chow.pomegranate.session.LocalAccount
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.*

class CampusVpnAccessTest {
    @Test fun onlyCurrentAcademicAccountOnOfficialEndpointMayReadPassword() = runTest {
        val school = VpnSite()
        val account = LocalAccount("2026")
        var reads = 0
        val lookup: suspend (String) -> String? = { id -> reads++; assertEquals("2026", id); "saved" }
        assertEquals("saved", school.copy(name = "renamed").resolvePassword(" 2026 ", "", account, lookup))
        assertEquals("typed", school.resolvePassword("2026", "typed", account, lookup))
        assertNull(school.copy(port = 8443).resolvePassword("2026", "", account, lookup))
        assertNull(school.copy(host = "vpn.gdufe.edu.cn.example.org").resolvePassword("2026", "", account, lookup))
        assertNull(school.resolvePassword("2027", "", account, lookup))
        assertNull(school.resolvePassword("2026", "", account.copy(isDemo = true), lookup))
        assertNull(school.resolvePassword("2026", "", null, lookup))
        assertNull(school.resolvePassword("2026", "", account) { null })
        assertEquals(1, reads)
    }

    @Test fun desktopCountersAndErrorsAreStrictlyParsed() {
        val meter = VpnMeter()
        assertEquals(VpnSpeed(), desktopSpeed("POM_ARRAY_BYTES 1 2", meter, 0))
        assertNull(desktopSpeed("POM_ARRAY_BYTES -1 3", meter, 500))
        assertEquals(VpnSpeed(100, 50), desktopSpeed("POM_ARRAY_BYTES 201 102", meter, 2000))
        assertEquals(VpnStatus.InitialConfigReadError, desktopStatus("POM_ARRAY_ERROR 11"))
        assertEquals(VpnStatus.ConfigTooLarge, desktopStatus("POM_ARRAY_ERROR 14"))
        assertNull(desktopStatus("POM_ARRAY_ERROR 77"))
        val root = File("target").absoluteFile
        assertEquals(File(root, "app/campus-vpn/openconnect"), bundledClient(File(root, "MacOS/app"), "Mac OS X"))
        assertEquals(File(root, "lib/app/campus-vpn/openconnect"), bundledClient(File(root, "bin/app"), "Linux"))
        assertEquals(File(root, "app/campus-vpn/openconnect.exe"), bundledClient(File(root, "app.exe"), "Windows"))
    }

    @Test fun desktopUsesStdinWithArrayAndScopesIssuer() {
        val issuer = File("issuer.pem")
        val args = desktopArguments(VpnSite(), "account with spaces", issuer)
        assertContains(args, "--protocol=array")
        assertContains(args, "--form-entry=form:method=")
        assertContains(args, "--user=account with spaces")
        assertContains(args, "--passwd-on-stdin")
        assertContains(args, "--non-inter")
        assertContains(args, "--cafile=${issuer.absolutePath}")
        assertNotNull(DesktopTunnel::class.java.getResource("/campus-vpn/gateway-issuer.pem"))
        val custom = desktopArguments(VpnSite(host = "example.org", port = 444), "user", issuer)
        assertEquals("https://example.org:444/", custom.last())
        assertTrue(custom.none { "cafile" in it })
    }

    @Test fun arrayFailuresHaveDistinctLocalizedStatuses() {
        val examples = mapOf(
            "Unexpected 403 result from server" to VpnStatus.TunnelDenied,
            "Unexpected 302 result from server" to VpnStatus.SessionRejected,
            "Short write in Array JSON negotiation" to VpnStatus.ConfigWriteError,
            "Failed to read Array JSON response" to VpnStatus.NetworkConfigReadError,
            "Unexpected response to Array JSON request" to VpnStatus.ConfigHeaderError,
            "Failed to parse Array JSON response" to VpnStatus.ConfigParseError,
            "No IP address received. Aborting" to VpnStatus.NoIpv4,
        )
        for ((line, status) in examples) {
            assertEquals(status, desktopStatus(line))
            assertTrue(status.failure)
        }
        assertEquals(examples.size, examples.values.map { it.label }.distinct().size)
    }

    @Test fun desktopDoesNotClaimConnectedBeforeConfiguration() {
        assertNull(desktopStatus("Connected to HTTPS on vpn.gdufe.edu.cn"))
        val configured = "Configured as 192.0.2.10, with SSL connected"
        assertNull(desktopStatus(configured, bundled = true))
        assertEquals(VpnStatus.DesktopPermission, desktopStatus("Failed to connect utun unit: Operation not permitted"))
        assertEquals(VpnStatus.Online, desktopStatus(configured, bundled = false))
        assertEquals(VpnStatus.LoginError, desktopStatus("No ANsession cookie found"))
        assertEquals(VpnStatus.CertificateError, desktopStatus("Server certificate verify failed"))
        assertEquals(VpnStatus.DesktopPermission, desktopStatus("Failed to open tun: Operation not permitted"))
        assertEquals(VpnStatus.DesktopMissing, desktopStatus("Script '/etc/vpnc/vpnc-script' returned error 127"))
        assertEquals(VpnStatus.RouteError, desktopStatus("Script '/etc/vpnc/vpnc-script' returned error 1"))
        assertEquals(VpnStatus.DesktopMissing, desktopStatus("No --script argument provided; DNS and routing are not configured"))
    }
}
