package com.chow.pomegranate.vpn

import kotlin.test.*
import kotlinx.coroutines.test.runTest

class Ipv4RouteTest {
    private fun routes(vararg inputs: String) = inputs.map(Ipv4Route::parse).toSet()

    @Test fun normalizesAndSplitsNetworks() {
        val result = campusRoutes(
            routes("10.1.2.3/255.0.0.0"), routes("10.128.0.0/255.128.0.0")
        )
        assertEquals(routes("10.0.0.0/255.128.0.0"), result)
        assertEquals("192.168.0.53", Ipv4Route.parse("192.168.0.53").host)
    }

    @Test fun acceptsOnlyExactNamesAndCanonicalNetworks() {
        assertEquals(campusDefaults, parseVpnRules(campusDefaults.joinToString("\n")))
        assertEquals(
            listOf("jwxt.gdufe.edu.cn", "192.0.2.0/24", "192.0.2.10"),
            parseVpnRules(" JWXT.GDUFE.EDU.CN.\n192.0.2.16/24\n192.0.2.10\njwxt.gdufe.edu.cn"),
        )
        listOf("", "  ", "0.0.0.0/0", "1.2.3.4/0", "1.2.3.4/33", "1.2.3.4/-2", "*.edu.cn",
            "https://example.org", "host", "a..org", "1.2.999.4", "1.2.3", "host;echo", "example.org:443",
        ).forEach { assertNull(parseVpnRules(it), it) }
        assertNull(parseVpnRules((1..129).joinToString("\n") { "s$it.example.org" }))
    }

    @Test fun resolvesOnlyConfiguredDomainsAndKeepsOtherTrafficDirect() = runTest {
        val addresses = resolveVpnRules(listOf("jwxt.gdufe.edu.cn", "192.0.2.17/24")) {
            assertEquals("jwxt.gdufe.edu.cn", it)
            listOf("192.0.2.11", "198.51.100.1", "198.51.100.2", "198.51.100.1")
        }
        assertEquals(routes("192.0.2.0/24", "198.51.100.1", "198.51.100.2"), addresses.routes)
        assertEquals(listOf("jwxt.gdufe.edu.cn"), addresses.domains["192.0.2.11"])
        assertFalse(addresses.routes.any { it.contains(Ipv4Route.parse("203.0.113.9")) })
        assertTrue(resolveVpnRules(listOf("bad.example")) { emptyList() }.isEmpty())
        assertTrue(resolveVpnRules(emptyList()) { error("No DNS") }.isEmpty())
        assertTrue(resolveVpnRules(listOf("0.0.0.0/0")) { error("No DNS") }.isEmpty())
    }

    @Test fun recordLabelsAreLimitedToMatchingRulesInThisSession() = runTest {
        val resolution = resolveVpnRules(listOf("one.example", "two.example", "192.0.2.0/24")) {
            listOf("192.0.2.10", "192.0.2.10")
        }
        val row = longArrayOf((0xc000020aL shl 24) or (6L shl 16) or 80L, 1, 2, 3)
        assertEquals(listOf("one.example", "two.example"), vpnRecords(row, resolution.domains).single().domains)
        assertTrue(vpnRecords(row).single().domains.isEmpty())
        assertNull(resolution.domains["192.0.2.11"])
    }

    @Test fun desktopOverridesDefaultRouteAndUsesNoGlobalDns() {
        val fields = routeVariables(routes("192.0.2.0/24", "203.0.113.1"))
        assertEquals("2", fields["CISCO_SPLIT_INC"])
        assertEquals("255.255.255.0", fields["CISCO_SPLIT_INC_0_MASK"])
        assertEquals("32", fields["CISCO_SPLIT_INC_1_MASKLEN"])
        assertFailsWith<IllegalArgumentException> { routeVariables(emptySet()) }
        assertFailsWith<IllegalArgumentException> { routeVariables(routes("0.0.0.0/0")) }
        if (java.io.File.separatorChar == '/') {
            val wrapper = createRouteWrapper(java.io.File("/usr/bin/env"), routes("192.0.2.1"))
            try {
                val process = ProcessBuilder("/bin/sh", wrapper.absolutePath).apply {
                    environment().clear()
                    environment()["CISCO_SPLIT_INC"] = "0"
                    environment()["INTERNAL_IP4_DNS"] = "192.0.2.53"
                    environment()["INTERNAL_IP4_NETADDR"] = "192.0.2.0"
                    environment()["INTERNAL_IP4_NETMASK"] = "255.255.255.0"
                    environment()["INTERNAL_IP4_NETMASKLEN"] = "24"
                }.start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                assertEquals(0, process.waitFor())
                assertContains(output, "CISCO_SPLIT_INC_0_ADDR=192.0.2.1")
                assertFalse("INTERNAL_IP4_DNS" in output)
                assertFalse("INTERNAL_IP4_NET" in output)
            } finally {
                wrapper.delete()
            }
        }
    }

    @Test fun rejectsInvalidOrEmptyRoutes() {
        listOf("256.0.1.1", "1.2.3", "1.2.3.4/255.0.255.0", "host").forEach {
            assertFailsWith<IllegalArgumentException> { Ipv4Route.parse(it) }
        }
        assertFailsWith<IllegalArgumentException> { campusRoutes(emptySet(), emptySet()) }
        assertFailsWith<IllegalArgumentException> { campusRoutes(routes("0.0.0.0/0"), emptySet()) }
        assertFailsWith<IllegalArgumentException> { campusRoutes(routes("192.0.2.1"), routes("192.0.2.0/24")) }
    }
}
