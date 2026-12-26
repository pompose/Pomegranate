package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EmptyContentLayoutTest {
    @Test
    fun onlyMessagesWithoutActionsShowTheBadge() {
        fun height(withIcon: Boolean, withAction: Boolean): Int {
            val list = LazyListState()
            ImageComposeScene(360, 480) {
                MaterialTheme {
                    LazyColumn(state = list) {
                        item {
                            val action: @Composable () -> Unit = {
                                FileImportButton("导入全校课表", enabled = true, onClick = {})
                            }
                            if (withIcon) EmptyMessage("暂无本地课表", actions = action.takeIf { withAction })
                            else EmptyMessage("暂无本地课表", icon = null, actions = action.takeIf { withAction })
                        }
                    }
                }
            }.use { scene ->
                scene.render(0).close()
                return list.layoutInfo.visibleItemsInfo.single().size
            }
        }
        assertTrue(height(true, false) > height(false, false))
        assertEquals(height(false, true), height(true, true))
    }

    @Test
    fun actionsAreCenteredInTheAvailableAreaAndRemainClickable() {
        for (width in listOf(360, 1000)) {
            var center = Offset.Zero
            var login = Offset.Zero
            var clicked = false
            ImageComposeScene(width, 760, density = Density(1f, 1.5f)) {
                MaterialTheme {
                    EmptyContent(
                        contentPadding = PaddingValues(start = 40.dp, top = 120.dp, bottom = 32.dp),
                        message = "暂无本地课表",
                        description = "Import a timetable file or sign in to download one",
                    ) {
                        Button(
                            onClick = { clicked = true },
                            modifier = Modifier.onGloballyPositioned { center = it.boundsInRoot().center },
                        ) { Text("导入全校课表") }
                        TextButton(
                            onClick = {},
                            modifier = Modifier.onGloballyPositioned { login = it.boundsInRoot().center },
                        ) { Text("登录") }
                    }
                }
            }.use { scene ->
                scene.render(0).close()
                assertEquals((width + 40) / 2f, center.x, 1f)
                assertEquals(center.x, login.x, 1f)
                assertTrue(login.y > center.y)
                val middle = (760 + 120 - 32) / 2f
                assertTrue(center.y in middle..(middle + 160))
                scene.sendPointerEvent(PointerEventType.Press, center, type = PointerType.Touch)
                scene.render(20_000_000).close()
                scene.sendPointerEvent(PointerEventType.Release, center, type = PointerType.Touch)
                scene.render(100_000_000).close()
                assertTrue(clicked)
            }
        }
    }

    @Test
    fun inlineMessageGrowsWithTextAndScrollsWithTheParent() {
        fun measure(description: String?): Int {
            val list = LazyListState()
            ImageComposeScene(320, 160, density = Density(1f, 1.6f)) {
                MaterialTheme {
                    LazyColumn(state = list) {
                        item { EmptyMessage("暂无记录", description = description) }
                    }
                }
            }.use { scene ->
                scene.render(0).close()
                val item = list.layoutInfo.visibleItemsInfo.single()
                if (description != null) assertTrue(list.canScrollForward)
                return item.size
            }
        }
        assertTrue(measure("Try another search or change the selected filters.") > measure(null))
    }
}
