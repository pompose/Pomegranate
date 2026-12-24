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
    Window(onCloseRequest = ::exitApplication, title = appTitle) {
        CompositionLocalProvider(LocalExitForUpdate provides ::exitApplication) {
            App(onTitleResolved = { appTitle = it })
        }
    }
}
