package com.chow.pomegranate.ui.navigation

import androidx.compose.ui.window.DialogProperties
import androidx.navigation3.scene.DialogSceneStrategy

internal expect val navigationDialogProperties: DialogProperties

internal fun navigationDialog(): Map<String, Any> = DialogSceneStrategy.dialog(navigationDialogProperties)
