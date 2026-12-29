package com.chow.pomegranate.vpn

import com.chow.pomegranate.session.SecureStore
import kotlin.test.*

class VpnProfilesTest {
    private val school = VpnSite()
    private val custom = VpnSite("Lab", "vpn.example.org", 8443)

    @Test fun validatesTheActualTlsEndpoint() {
        assertEquals("https://vpn.gdufe.edu.cn:443/", school.url)
        assertEquals(custom, VpnSite.parse(" Lab ", "https://VPN.example.org/", "8443"))
        assertEquals("https://127.0.0.1:18443/", VpnSite.parse("test", "127.0.0.1", "18443")?.url)
        for (host in listOf("", "http://example.org", "a@b", "a:443", "a/b", "a?b", "a#b", "1.2.3.256", "-a", "a..b")) {
            assertNull(VpnSite.parse("site", host, "443"), host)
        }
        for (port in listOf("", "-1", "0", "65536", "80/")) assertNull(VpnSite.parse("site", "example.org", port))
        assertNull(VpnSite.parse(" ", "example.org", "443"))
    }

    @Test fun scopesPasswordsToUserAndEndpoint() {
        val alice = VpnAccount(school, "alice", "one")
        val bob = VpnAccount(school, "bob")
        val both = VpnProfiles().save(alice).save(bob)
        assertNull(both.selected?.password)
        assertEquals("one", both.save(alice).selected?.password)
        val moved = VpnAccount(custom, "alice")
        val edited = both.select(alice).edit(alice, moved)
        assertSame(moved, edited.selected)
        assertEquals(custom, edited.site)
        assertSame(bob, edited.accounts.first())
        assertNull(edited.selected?.password)
        assertEquals(school, edited.select(bob).site)
        val other = both.save(VpnAccount(custom, "alice", "two"))
        assertEquals(3, other.accounts.size)
        assertEquals("two", other.selected?.password)
        assertEquals("one", other.accounts.last().password)
        val updated = other.save(VpnAccount(custom, "alice"))
        assertEquals(3, updated.accounts.size)
        assertNull(updated.selected?.password)
        assertEquals("bob", updated.without(updated.selected!!).selected?.user)
        assertEquals("one", updated.without(bob).accounts.last().password)
    }

    @Test fun restoresSelectionAndForgetsDeletedCredentials() {
        val storage = object : SecureStore {
            var value: String? = null
            override fun get(key: String) = value
            override fun put(key: String, value: String) { this.value = value }
            override fun remove(key: String) { value = null }
        }
        VpnProfiles.read(storage).save(VpnAccount(custom, "user", "secret")).write(storage)
        val loaded = VpnProfiles.read(storage)
        assertEquals(custom, loaded.site)
        assertEquals("secret", loaded.selected?.password)
        val renamed = loaded.edit(loaded.selected!!, VpnAccount(custom.copy(name = "remote"), "user", "secret"))
        assertEquals("remote", renamed.selected?.site?.name)
        renamed.without(renamed.selected!!).write(storage)
        assertNull(VpnProfiles.read(storage).selected)
        assertFalse(storage.value!!.contains("secret"))
    }

    @Test fun selectionIsStableAndRenamingReplacesExactlyOneAccount() {
        val first = VpnAccount(school, "first")
        val second = VpnAccount(school, "second", "old")
        val other = VpnAccount(custom, "second", "remote")
        val profiles = VpnProfiles(school, listOf(first, second, other)).select(second)
        assertEquals(listOf(first, second, other), profiles.accounts)
        assertSame(second, profiles.selected)
        val replacement = VpnAccount(school, "updated")
        val updated = profiles.edit(second, replacement)
        assertEquals(listOf(first, replacement, other), updated.accounts)
        assertSame(replacement, updated.selected)
        assertSame(first, updated.without(replacement).selected)
        assertSame(replacement, updated.without(first).selected)
        assertFailsWith<IllegalArgumentException> { profiles.edit(second, first) }
        assertFailsWith<IllegalArgumentException> { profiles.edit(second, other) }
    }
}
