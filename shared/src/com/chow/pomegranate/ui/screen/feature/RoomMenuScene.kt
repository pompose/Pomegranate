package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.DpSize
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.coroutines.flow.first

// 锚点跟随当前窗口布局，导航恢复和旋转后重新测量，不保存像素坐标。
internal class RoomMenuAnchor {
    var campus by mutableStateOf<IntRect?>(null)
    var date by mutableStateOf<IntRect?>(null)
}

internal val LocalRoomMenuAnchor = staticCompositionLocalOf<RoomMenuAnchor?> { null }

internal object RoomMenuSceneStrategy : SceneStrategy<NavKey> {
    private const val Menu = "pomegranate.roomMenu"
    fun menu(route: RoomPickerRoute): Map<String, Any> = mapOf(Menu to route)

    override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): OverlayScene<NavKey>? {
        if (entries.size < 2) return null
        val entry = entries.last()
        val route = entry.metadata[Menu] as? RoomPickerRoute ?: return null
        return RoomMenuScene(route, entry, entries.dropLast(1))
    }
}

private data class RoomMenuScene(
    val route: RoomPickerRoute,
    val entry: NavEntry<NavKey>,
    override val previousEntries: List<NavEntry<NavKey>>,
) : OverlayScene<NavKey> {
    override val key = entry.contentKey
    override val entries = listOf(entry)
    override val overlaidEntries = previousEntries
    private var expanded by mutableStateOf(true)
    private var visible by mutableStateOf(false)

    override val content: @Composable () -> Unit = {
        val stack = LocalBackStack.current
        RoomMenuPopup(route, expanded, dismiss = {
            if (expanded && stack.lastOrNull() == route) stack.popDestination()
        }) {
            DisposableEffect(Unit) {
                visible = true
                onDispose { visible = false }
            }
            entry.Content()
        }
    }

    override suspend fun onRemove() {
        // 让 Material 菜单完成收起动画后再释放导航内容，快速关闭时也无需固定延时。
        expanded = false
        snapshotFlow { visible }.first { !it }
    }
}

@Composable
internal fun RoomMenuPopup(
    route: RoomPickerRoute,
    expanded: Boolean,
    dismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val anchors = LocalRoomMenuAnchor.current ?: return
    val bounds = (if (route.picker == RoomPicker.Campus) anchors.campus else anchors.date) ?: return
    // 导航场景和按钮不在同一父布局，使用按钮实际边界作为默认菜单的锚点。
    val size = with(LocalDensity.current) { DpSize(bounds.width.toDp(), bounds.height.toDp()) }
    Box(Modifier.absoluteOffset { bounds.topLeft }.size(size)) {
        DropdownMenu(expanded = expanded, onDismissRequest = dismiss) { content() }
    }
}
