package com.chow.pomegranate.vpn

/** Array sends dotted masks. Android only accepts canonical network prefixes. */
@ConsistentCopyVisibility
internal data class Ipv4Route private constructor(val address: Int, val prefix: Int) {
    val host get() = listOf(24, 16, 8, 0).joinToString(".") { ((address ushr it) and 255).toString() }

    val netmask get() = Ipv4Route(mask(prefix), 32).host
    val cidr get() = "$host/$prefix"

    fun contains(other: Ipv4Route) =
        prefix <= other.prefix && (other.address and mask(prefix)) == address

    // VpnService.Builder.excludeRoute is unavailable on Android 11 and 12.
    fun without(excluded: Ipv4Route): List<Ipv4Route> {
        if (excluded.contains(this)) return emptyList()
        if (!contains(excluded)) return listOf(this)
        val left = Ipv4Route(address, prefix + 1)
        val right = Ipv4Route(address or (1 shl (31 - prefix)), prefix + 1)
        return left.without(excluded) + right.without(excluded)
    }

    companion object {
        private fun mask(bits: Int) = if (bits == 0) 0 else -1 shl (32 - bits)
        private fun ipv4(text: String): Int {
            val octets = text.split('.')
            require(octets.size == 4)
            return octets.fold(0) { ip, part ->
                val n = part.toInt()
                require(n in 0..255 && n.toString() == part)
                (ip shl 8) or n
            }
        }

        fun parse(text: String): Ipv4Route {
            val ip = ipv4(text.substringBefore('/'))
            val suffix = text.substringAfter('/', "32")
            if ('.' !in suffix) {
                val bits = suffix.toInt()
                require(bits in 0..32 && suffix == bits.toString())
                return Ipv4Route(ip and mask(bits), bits)
            }
            val netmask = ipv4(suffix)
            val prefix = netmask.countOneBits()
            require(mask(prefix) == netmask)
            return Ipv4Route(ip and netmask, prefix)
        }
    }
}

/** Never turn an empty allowlist or failed DNS lookup into a default route. */
internal fun campusRoutes(include: Set<Ipv4Route>, exclude: Set<Ipv4Route>): Set<Ipv4Route> {
    require(include.size in 1..2048 && include.none { it.prefix == 0 })
    return exclude.fold(include) { routes, skip ->
        routes.flatMapTo(mutableSetOf()) { it.without(skip) }.also { require(it.size <= 2048) }
    }.also { require(it.isNotEmpty()) }
}
