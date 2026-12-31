package com.chow.pomegranate.mcp

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.Res
import com.chow.pomegranate.drop_course
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import kotlin.test.Test
import kotlin.test.assertEquals

class McpSettingsTest {
    @Test
    fun compactPermissionsCanRestoreAndSaveInEveryLanguage() {
        for (language in AppLanguage.entries) {
            for ((width, scale) in listOf(340 to 1.35f, 720 to 1f)) {
                val permissions = McpPermissions()
                permissions.register("drop_course", Res.string.drop_course, true, true, ToolGroup.Selection)
                permissions.set(mapOf("drop_course" to Access.Always))
                var saved = emptyMap<String, Access>()
                ImageComposeScene(width, 360, density = Density(1f, scale)) {
                    ProvideAppLanguage(language) {
                        MaterialTheme {
                            McpPermissionsSheet(permissions, {}) { saved = it }
                        }
                    }
                }.use { scene ->
                    fun tap(x: Float, y: Float) {
                        repeat(4) { scene.render().close() }
                        for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                            scene.sendPointerEvent(event, Offset(x, y), type = PointerType.Touch)
                        }
                    }
                    tap(100f, 72f) // Default mode
                    assertEquals(Access.Always, permissions.rules.value.getValue("drop_course").access)
                    tap(width - 60f, 320f) // Save below the scrolling list
                    assertEquals(mapOf("drop_course" to Access.Ask), saved, "$language at width $width")
                }
            }
        }
    }

    @Test
    fun switchIgnoresTransitionalStates() {
        for (language in AppLanguage.entries) {
            var status by mutableStateOf<McpStatus>(McpStatus.Off)
            val toggles = mutableListOf<Boolean>()
            val snackbar = SnackbarHostState()
            ImageComposeScene(340, 400) {
                ProvideAppLanguage(language) {
                    CompositionLocalProvider(LocalSnackbarHostState provides snackbar) {
                        MaterialTheme {
                            Column { McpCard(status, DEFAULT_PORT, {}, {}) { toggles.add(it) } }
                        }
                    }
                }
            }.use { scene ->
                fun tap() {
                    repeat(4) { scene.render().close() }
                    for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(event, Offset(180f, 26f), type = PointerType.Touch)
                    }
                }
                tap()
                status = McpStatus.Starting
                tap()
                assertEquals(listOf(true), toggles)
                status = McpStatus.Running("http://127.0.0.1:17686/mcp", "hidden")
                tap()
                status = McpStatus.Stopping
                tap()
                assertEquals(listOf(true, false), toggles)
            }
        }
    }
}
