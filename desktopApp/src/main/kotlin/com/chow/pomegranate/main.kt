package com.chow.pomegranate

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.chow.pomegranate.service.update.LocalExitForUpdate

fun main() {
    if (java.lang.Boolean.getBoolean("compose.aot.training-run")) {
        trainDesktopStartup()
        return
    }
    launchDesktop()
}

private fun launchDesktop() = application {
    var appTitle by remember { mutableStateOf("") }
    var mainVisible by remember { mutableStateOf(true) }
    var trayAvailable by remember { mutableStateOf(false) }
    val today = remember { DesktopToday() }
    Window(
        visible = mainVisible,
        onCloseRequest = { if (today.visible || trayAvailable) mainVisible = false else exitApplication() },
        title = appTitle,
    ) {
        val openMain = {
            mainVisible = true
            window.extendedState = window.extendedState and java.awt.Frame.ICONIFIED.inv()
            window.toFront()
            window.requestFocus()
        }
        CompositionLocalProvider(LocalExitForUpdate provides ::exitApplication) {
            DesktopTrayHost(openMain, ::exitApplication, onAvailable = { trayAvailable = it }) {
                today.Host(onTitle = { appTitle = it }, onOpenMain = openMain)
            }
        }
    }
}
