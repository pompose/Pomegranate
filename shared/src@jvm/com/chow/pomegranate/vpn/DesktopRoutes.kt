package com.chow.pomegranate.vpn

import java.io.File
import java.nio.file.Files

// Only use a sibling script for the app's own client, never from the working directory.
internal fun desktopScript(client: File): File? {
    val windows = File.separatorChar == '\\'
    if (client == packagedVpnClient()) {
        return File(client.parentFile, if (windows) "vpnc-script-win.js" else "vpnc-script")
            .takeIf { it.isFile && (windows || it.canExecute()) }
    }
    val candidates = if (windows) {
        val installed = listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"))
            .flatMap { listOf(File(it, "OpenConnect"), File(it, "OpenConnect-GUI")) }
        (listOf(client.parentFile) + installed).flatMap { dir ->
            listOf("vpnc-script-win.js", "vpnc-script.js").map { File(dir, it) }
        }
    } else {
        listOf(
            "/etc/vpnc/vpnc-script", "/usr/share/vpnc-scripts/vpnc-script", "/usr/local/etc/vpnc/vpnc-script",
            "/opt/homebrew/etc/vpnc/vpnc-script", "/opt/local/etc/vpnc/vpnc-script",
            "/usr/local/share/vpnc-scripts/vpnc-script", "/opt/homebrew/share/vpnc-scripts/vpnc-script",
        ).map(::File)
    }
    return candidates.firstOrNull { it.isFile && (windows || it.canExecute()) }
}

// OpenConnect overwrites routing variables in its child process. Override them in that child
// before vpnc-script runs, on connect, reconnect and teardown. Only canonical numbers cross over.
internal fun routeVariables(routes: Set<Ipv4Route>): Map<String, String> = buildMap {
    require(routes.size in 1..256 && routes.none { it.prefix == 0 })
    put("CISCO_SPLIT_INC", routes.size.toString())
    routes.forEachIndexed { index, route ->
        val prefix = "CISCO_SPLIT_INC_${index}_"
        put(prefix + "ADDR", route.host)
        put(prefix + "MASK", route.netmask)
        put(prefix + "MASKLEN", route.prefix.toString())
    }
}

internal fun createRouteWrapper(script: File, routes: Set<Ipv4Route>): File {
    val fields = routeVariables(routes)
    val clear = listOf(
        "CISCO_DEF_DOMAIN", "CISCO_PROXY_PAC", "CISCO_SPLIT_DNS", "INTERNAL_IP4_DNS", "INTERNAL_IP4_NBNS",
        // A mask without a net address causes vpnc-script to install an invalid "/32" route.
        // The interface itself already uses a host mask. Only install the explicit split routes.
        "INTERNAL_IP4_NETADDR", "INTERNAL_IP4_NETMASK", "INTERNAL_IP4_NETMASKLEN",
        "INTERNAL_IP6_ADDRESS", "INTERNAL_IP6_NETMASK", "INTERNAL_IP6_DNS",
        "CISCO_IPV6_SPLIT_INC", "CISCO_IPV6_SPLIT_EXC",
    )
    val windows = File.separatorChar == '\\'
    val content = buildString {
        if (windows) {
            appendLine("""var shell = new ActiveXObject("WScript.Shell");""")
            appendLine("""var env = shell.Environment("Process");""")
            clear.forEach { appendLine("""env.Remove("$it");""") }
            appendLine("""env("INTERNAL_IP4_NETMASK") = "255.255.255.255";""")
            fields.forEach { (key, value) -> appendLine("""env("$key") = "$value";""") }
            val target = script.absolutePath.replace("\\", "\\\\").replace("'", "\\'")
            appendLine("""WScript.Quit(shell.Run('cscript.exe //NoLogo "$target"', 0, true));""")
        } else {
            appendLine("set -eu")
            appendLine("unset " + clear.joinToString(" "))
            fields.forEach { (key, value) -> appendLine("export $key=$value") }
            appendLine("exec '" + script.absolutePath.replace("'", "'\\''") + "'")
        }
    }
    val file = Files.createTempFile("campus-routes-", if (windows) ".js" else ".sh").toFile()
    try {
        file.writeText(content)
        return file
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}
