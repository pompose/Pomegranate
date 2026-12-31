package com.chow.pomegranate.mcp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.theme.DEFAULT_PRIMARY_COLOR
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.rememberDynamicMaterialThemeState
import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal fun exampleCourse(name: String = "数据结构", code: String = "CS201") = buildJsonObject {
    put("name", name)
    put("teacher", "林知远")
    put("time", "1–16周 星期一 第1–2节")
    put("room", "博学楼409")
    put("code", code)
    put("classId", "$code-02")
    put("term", "2026-2027-1")
    put("round", "第二轮选课")
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
internal fun previewPermissions(rules: Map<String, ToolPermission>) {
    val root = File("../build/screenshots/mcp").apply { mkdirs() }
    val permissions = McpPermissions()
    rules.forEach { (name, rule) ->
        permissions.register(name, rule.label, rule.write, online = rule.default == Access.Ask, rule.group)
    }
    val prompt = McpPrompt(ToolGroup.Selection, Res.string.drop_course, listOf(exampleCourse()), true, true)
    val running = McpStatus.Running("http://127.0.0.1:17686/mcp", "demo", permissions)
    for (mode in listOf("settings", "permissions", "drop", "port")) {
        var cancelled = false
        ImageComposeScene(945, when (mode) { "settings" -> 697; "permissions" -> 1280; "port" -> 618; else -> 1120 }, density = Density(1.5f)) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                    DynamicMaterialExpressiveTheme(
                        state = rememberDynamicMaterialThemeState(primary = DEFAULT_PRIMARY_COLOR, isDark = false, isAmoled = true),
                        motionScheme = MotionScheme.expressive(),
                    ) {
                        Surface(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                                Text("设置", style = MaterialTheme.typography.headlineMedium)
                                Spacer(Modifier.height(20.dp))
                                McpCard(if (mode == "port") McpStatus.Off else running, DEFAULT_PORT, {}, {}) {}
                            }
                        }
                        when (mode) {
                            "permissions" -> ModalBottomSheet(
                                onDismissRequest = {}, sheetMaxWidth = 620.dp,
                                sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
                            ) { McpPermissionsSheet(permissions, { cancelled = true }) { changes -> permissions.set(changes) } }
                            "drop" -> McpRequestDialog(prompt) {}
                            "port" -> McpPortDialog(DEFAULT_PORT, {}) {}
                        }
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun settle() = repeat(12) {
                time += 80_000_000L
                scene.render(time).close()
            }
            fun capture(name: String) {
                settle()
                scene.render(time + 1).use { frame ->
                    checkNotNull(frame.encodeToData()).use { png ->
                        File(root, "$name.png").writeBytes(png.bytes)
                    }
                }
            }
            fun tap(x: Float, y: Float) {
                for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(event, Offset(x, y), type = PointerType.Touch)
                }
                settle()
            }
            capture(mode)
            if (mode == "permissions") {
                for ((y, expected) in listOf(
                    796f to PermissionMode.ReadOnly, 908f to PermissionMode.AskBeforeChanges,
                    1020f to PermissionMode.Full, 684f to PermissionMode.Default,
                )) {
                    val previous = permissions.rules.value
                    tap(215f, y)
                    assertEquals(previous, permissions.rules.value)
                    tap(845f, 1220f)
                    assertEquals(expected, permissions.rules.value.permissionMode())
                }
                tap(215f, 1124f)
                capture("customize")
                tap(215f, 510f)
                tap(804f, 580f)
                capture("group-menu")
                tap(780f, 786f)
                capture("individual")
                tap(831f, 830f)
                capture("dropdown")
                tap(780f, 1109f)
                capture("exception")
                assertEquals(Access.Ask, permissions["select_course"])
                assertEquals(Access.Ask, permissions["drop_course"])
                tap(845f, 1220f)
                assertEquals(Access.Block, permissions["drop_course"])
                assertNull(permissions.rules.value.permissionMode())
                tap(78f, 488f)
                tap(78f, 310f)
                capture("custom-mode")
                tap(215f, 1020f)
                tap(618f, 1220f)
                assertEquals(true, cancelled)
                for ((name, rule) in permissions.rules.value) {
                    if (name == "drop_course") continue
                    assertEquals(if (rule.group == ToolGroup.Selection) Access.Always else rule.default, rule.access, name)
                }
            }
        }
    }
}
