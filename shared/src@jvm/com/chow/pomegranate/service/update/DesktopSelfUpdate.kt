package com.chow.pomegranate.service.update

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path

private const val APP_ID = "com.chow.pomegranate"

internal enum class DesktopDistribution(val target: UpdateTarget, val format: String) {
    Msi(UpdateTarget.WindowsX64, "msi"),
    Portable(UpdateTarget.WindowsPortableX64, "app-image"),
    Mac(UpdateTarget.MacArm64, "dmg"),
    Deb(UpdateTarget.LinuxX64, "deb");

    fun supports(launcher: File): Boolean = when (this) {
        Msi, Portable -> launcher.name == "$APP_ID.exe"
        Mac -> launcher.name == APP_ID && launcher.parentFile?.name == "MacOS" &&
            launcher.parentFile.parentFile?.name == "Contents" &&
            launcher.parentFile.parentFile.parentFile?.name?.endsWith(".app") == true
        Deb -> launcher.path == "/opt/$APP_ID/bin/$APP_ID"
    }
}

internal fun desktopSelfUpdate(target: UpdateTarget, exit: () -> Unit): SelfUpdate? {
    val launcher = System.getProperty("jpackage.app-path")?.let(::File) ?: return null
    val format = System.getProperty("pomegranate.distribution")
    val distribution = DesktopDistribution.entries.singleOrNull {
        it.target == target && it.format == format && it.supports(launcher)
    } ?: return null
    return DesktopSelfUpdate(distribution, launcher, exit)
}

private class DesktopSelfUpdate(
    private val distribution: DesktopDistribution,
    private val launcher: File,
    private val exit: () -> Unit,
) : SelfUpdate {
    override val packageSuffix = distribution.target.packageSuffixes.first()

    override suspend fun restart(path: Path, asset: UpdatePackage) {
        withContext(Dispatchers.IO) {
            val file = File(path.toString())
            require(file.isAbsolute && file.name == asset.name && file.name.endsWith("-$packageSuffix"))
            require(launcher.isFile && !Files.isSymbolicLink(launcher.toPath()))
            val ready = File.createTempFile("updater-", ".ready", file.parentFile)
            try {
                val builder = command()
                builder.environment().putAll(
                    mapOf(
                        "POM_PID" to ProcessHandle.current().pid().toString(),
                        "POM_LAUNCHER" to launcher.path,
                        "POM_PACKAGE" to file.path,
                        "POM_SHA256" to asset.sha256,
                        "POM_READY" to ready.path,
                    )
                )
                // Keep the helper outside the installation tree, including its working directory.
                val process = builder.directory(file.parentFile).redirectErrorStream(true)
                    .redirectOutput(File(file.parentFile, "install.log")).start()
                try {
                    val started = withTimeoutOrNull(120_000) {
                        while (process.isAlive && ready.length() == 0L) delay(100)
                        process.isAlive && ready.length() > 0L
                    }
                    check(started == true)
                } catch (error: Throwable) {
                    process.destroy()
                    throw error
                }
            } finally {
                ready.delete()
            }
        }
        exit()
    }

    private fun command(): ProcessBuilder {
        val windows = distribution == DesktopDistribution.Msi || distribution == DesktopDistribution.Portable
        val script = if (windows) "windows.ps1" else "unix.sh"
        val source = checkNotNull(javaClass.getResourceAsStream("/update/$script")).bufferedReader().use {
            it.readText()
        }
        // Paths are passed as data, never interpolated into shell source.
        if (!windows) return ProcessBuilder("/bin/sh", "-c", source, "update", distribution.format)
        val system = File(checkNotNull(System.getenv("SystemRoot")), "System32")
        val shell = File(system, "WindowsPowerShell/v1.0/powershell.exe")
        return ProcessBuilder(shell.path, "-NoProfile", "-NonInteractive", "-Command", source)
    }
}
