package com.chow.pomegranate.ui.navigation

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.DialogProperties

@OptIn(ExperimentalComposeUiApi::class)
internal actual val navigationDialogProperties = DialogProperties(
    usePlatformDefaultWidth = false,
    animateTransition = false,
)
