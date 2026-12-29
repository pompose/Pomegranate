package com.chow.pomegranate.vpn

import com.chow.pomegranate.session.SecureStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val hostLabel = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")

@Serializable
internal data class VpnSite(
    val name: String = "GDUFE",
    val host: String = "vpn.gdufe.edu.cn",
    val port: Int = 443,
    val rules: List<String> = campusDefaults,
) {
    val address get() = "$host:$port"
    val url get() = "https://$address/"

    init {
        require(name.isNotBlank() && name.length <= 64 && name.none(Char::isISOControl))
        require(port in 1..65535 && host.length in 1..253 && host.split('.').all(hostLabel::matches))
        if (host.all { it.isDigit() || it == '.' }) Ipv4Route.parse(host)
    }

    companion object {
        fun parse(name: String, input: String, port: String): VpnSite? = try {
            val host = input.trim().lowercase().removePrefix("https://").removeSuffix("/")
            require(port.length in 1..5 && port.all { it in '0'..'9' })
            VpnSite(name.trim(), host, port.toInt())
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

@Serializable
internal class VpnAccount(val site: VpnSite, val user: String, val password: String? = null) {
    init {
        require(user.isNotBlank() && user.encodeToByteArray().size <= 256 && '\u0000' !in user)
        require(password == null || password.encodeToByteArray().size in 1..1024 && '\u0000' !in password)
    }

    fun matches(target: VpnSite, account: String) = site.address == target.address && user == account.trim()
}

// New accounts go first. Selecting a different account keeps the list order stable.
@Serializable
internal class VpnProfiles(
    val site: VpnSite = VpnSite(),
    val accounts: List<VpnAccount> = emptyList(),
    private val selectedUser: String? = null,
) {
    val selected get() = if (selectedUser == null) accounts.firstOrNull()?.takeIf { it.site.address == site.address }
        else accounts.firstOrNull { it.matches(site, selectedUser) }

    fun select(value: VpnAccount) = VpnProfiles(value.site, accounts, value.user)

    fun edit(original: VpnAccount, value: VpnAccount): VpnProfiles {
        require(original in accounts)
        require(accounts.none { it !== original && it.matches(value.site, value.user) })
        val updated = accounts.map { if (it === original) value else it }
        return if (selected === original) VpnProfiles(value.site, updated, value.user)
        else VpnProfiles(site, updated, selectedUser)
    }

    fun save(value: VpnAccount) = VpnProfiles(
        value.site, listOf(value) + accounts.filterNot { it.matches(value.site, value.user) },
    )

    fun without(value: VpnAccount): VpnProfiles {
        val remaining = accounts.filterNot { it.matches(value.site, value.user) }
        if (selected !== value) return VpnProfiles(site, remaining, selectedUser)
        val next = remaining.firstOrNull { it.site.address == site.address } ?: remaining.firstOrNull()
        return VpnProfiles(next?.site ?: VpnSite(), remaining, next?.user)
    }

    fun write(store: SecureStore) = store.put(KEY, Json.encodeToString(this))

    companion object {
        private const val KEY = "campus_vpn_profiles_v1"

        fun read(store: SecureStore): VpnProfiles =
            store.get(KEY)?.let { Json.decodeFromString<VpnProfiles>(it) } ?: VpnProfiles()
    }
}
