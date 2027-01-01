package com.chow.pomegranate.service.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.chow.pomegranate.Res
import com.chow.pomegranate.installer_opened
import com.chow.pomegranate.installer_saved_to
import com.chow.pomegranate.open_installer_file
import java.awt.Desktop
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path

val LocalExitForUpdate = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
internal actual fun rememberUpdateInstaller(): UpdateInstaller? {
    val exit = rememberUpdatedState(LocalExitForUpdate.current)
    return remember(exit.value != null) {
        desktopTarget()?.let { target ->
            val updater = if (exit.value == null) null else desktopSelfUpdate(target) { exit.value?.invoke() }
            DesktopUpdateInstaller(target, updater)
        }
    }
}

private fun desktopTarget(): UpdateTarget? {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val arch = System.getProperty("os.arch").orEmpty().lowercase()
    val x64 = arch == "amd64" || arch == "x86_64"
    return when {
        os.startsWith("windows") && x64 -> if (System.getProperty("pomegranate.distribution") == "app-image") {
            UpdateTarget.WindowsPortableX64
        } else {
            UpdateTarget.WindowsX64
        }
        os.startsWith("mac") && (arch == "aarch64" || arch == "arm64") -> UpdateTarget.MacArm64
        os.startsWith("linux") && x64 -> UpdateTarget.LinuxX64
        else -> null
    }
}

private class DesktopUpdateInstaller(
    override val target: UpdateTarget,
    override val selfUpdate: SelfUpdate?,
) : UpdateInstaller {
    override val directory = Path(
        System.getProperty("user.home"), ".pomegranate",
        if (target == UpdateTarget.WindowsPortableX64) "portable-updates" else "updates",
    )
    override val openLabel = Res.string.open_installer_file

    override val showInFolder: suspend (Path) -> Boolean = { path ->
        withContext(Dispatchers.IO) {
            val file = File(path.toString())
            val desktop = runCatching { Desktop.getDesktop() }.getOrNull() ?: return@withContext false
            runCatching { desktop.browseFileDirectory(file) }.isSuccess ||
                runCatching { desktop.open(file.parentFile) }.isSuccess
        }
    }

    override suspend fun open(path: Path): UpdateFeedback = withContext(Dispatchers.IO) {
        val file = File(path.toString())
        val message = UpdateFeedback(Res.string.installer_saved_to, path.toString())
        if (!Desktop.isDesktopSupported()) return@withContext message
        val desktop = Desktop.getDesktop()
        if (!desktop.isSupported(Desktop.Action.OPEN)) return@withContext message
        try {
            desktop.open(file)
            UpdateFeedback(Res.string.installer_opened)
        } catch (_: IOException) {
            runCatching { desktop.open(file.parentFile) }.onFailure {
                // The user can still open the installer via the saved path.
                println("Could not open the installer directory.")
            }
            message
        }
    }
}
