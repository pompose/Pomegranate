package com.chow.pomegranate.vpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

// Explicit service names used by the modules. Never guess school network blocks from an address.
internal val campusDefaults = listOf(
    "gdufe.edu.cn", "www.gdufe.edu.cn", "authserver.gdufe.edu.cn", "jwxt.gdufe.edu.cn",
    "2ketang.gdufe.edu.cn", "lib.gdufe.edu.cn", "cardsp.gdufe.edu.cn", "jwc.gdufe.edu.cn",
    "bb.gdufe.edu.cn", "bw.gdufe.edu.cn", "cw.gdufe.edu.cn", "cwsfxt.gdufe.edu.cn",
    "finance.gdufe.edu.cn", "gctzy.gdufe.edu.cn", "grad.gdufe.edu.cn", "gsjm.gdufe.edu.cn",
    "hqc.gdufe.edu.cn", "imy.gdufe.edu.cn", "kjxy.gdufe.edu.cn", "law.gdufe.edu.cn",
    "mba.gdufe.edu.cn", "mzb.gdufe.edu.cn", "rlzy.gdufe.edu.cn", "sec.gdufe.edu.cn",
    "ss.gdufe.edu.cn", "sxzz.gdufe.edu.cn", "wy.gdufe.edu.cn", "xgb.gdufe.edu.cn",
    "xxb.gdufe.edu.cn", "yjsc.gdufe.edu.cn",
)

internal fun parseVpnRules(text: String): List<String>? {
    val rules = linkedSetOf<String>()
    for (raw in text.lineSequence()) {
        val line = raw.trim().lowercase()
        if (line.isEmpty()) continue
        if (line.length > 253) return null
        if ('/' in line || line.all { it.isDigit() || it == '.' }) {
            val route = try { Ipv4Route.parse(line) } catch (_: IllegalArgumentException) { return null }
            if (route.prefix == 0 || route.host == "0.0.0.0") return null
            rules += if (route.prefix == 32) route.host else route.cidr
        } else {
            val host = line.removeSuffix(".")
            if ('.' !in host || host.substringAfterLast('.').none { it in 'a'..'z' } ||
                !host.split('.').all(hostLabel::matches)
            ) return null
            rules += host
        }
        if (rules.size > 128) return null
    }
    return rules.toList().takeIf { it.isNotEmpty() }
}

internal expect fun lookupVpnIpv4(host: String): List<String>

private val lookupDispatcher = Dispatchers.IO.limitedParallelism(8)

// Preserve only exact rule-to-address matches from the lookup used to install
// this tunnel. CIDR membership alone cannot identify a service.
internal data class ResolvedVpnRoutes(
    val routes: Set<Ipv4Route> = emptySet(),
    val domains: Map<String, List<String>> = emptyMap(),
) {
    fun isEmpty() = routes.isEmpty()
}

internal suspend fun resolveVpnRules(
    rules: List<String>,
    lookup: (String) -> List<String> = ::lookupVpnIpv4,
): ResolvedVpnRoutes = coroutineScope {
    val validated = parseVpnRules(rules.joinToString("\n")) ?: return@coroutineScope ResolvedVpnRoutes()
    val matches = validated.map { rule ->
        async(lookupDispatcher) {
            if ('/' in rule || rule.all { it.isDigit() || it == '.' }) listOf(Ipv4Route.parse(rule) to null)
            else lookup(rule).distinct().map(Ipv4Route::parse)
                .filter { it.prefix == 32 && it.address != 0 }.map { it to rule }
        }
    }.awaitAll().flatten()
    val routes = linkedSetOf<Ipv4Route>()
    for (route in matches.map { it.first }.distinct().sortedBy { it.prefix }) {
        if (routes.none { it.contains(route) }) routes += route
        if (routes.size > 256) return@coroutineScope ResolvedVpnRoutes()
    }
    val domains = matches.mapNotNull { (route, name) -> name?.let { route.host to it } }
        .groupBy({ it.first }, { it.second })
    ResolvedVpnRoutes(routes, domains)
}
