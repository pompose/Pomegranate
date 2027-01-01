package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.use
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PomSearchTopBarTest {
    @Test
    fun searchAndFiltersShareMarginsWithoutExtraVerticalPadding() {
        for (withTabs in listOf(false, true)) for (withFilters in listOf(true, false)) {
            val query = mutableStateOf("")
            var primary = 0
            var toolbar = Rect.Zero
            var search = Rect.Zero
            var filter = Rect.Zero
            var tabs = Rect.Zero
            val width = if (withTabs && !withFilters) 740 else 390
            val height = if (withTabs && !withFilters) 280 else 400
            ImageComposeScene(width, height) {
                MaterialTheme {
                    primary = MaterialTheme.colorScheme.primary.toArgb()
                    val campusTabs: @Composable () -> Unit = {
                        Box(Modifier.onGloballyPositioned { tabs = it.boundsInRoot() }) {
                            StudyTabs(listOf("校内宣讲会", "校外宣讲会"), 0) {}
                        }
                    }
                    val filters: @Composable () -> Unit = {
                        ToolbarFilterRow {
                            item {
                                Box(Modifier.onGloballyPositioned { filter = it.boundsInRoot() }) {
                                    FilterChip(true, {}, { Text("全部") })
                                }
                            }
                        }
                    }
                    Column {
                        PomSearchTopBar(
                            title = { Text("教学通知") },
                            modifier = Modifier.onGloballyPositioned { toolbar = it.boundsInRoot() },
                            tabs = campusTabs.takeIf { withTabs },
                            query = query.value,
                            searchBar = {
                                PomSearchBar(
                                    query.value, { query.value = it },
                                    Modifier.onGloballyPositioned { search = it.boundsInRoot() },
                                )
                            },
                            footer = filters.takeIf { withFilters },
                        )
                    }
                }
            }.use { scene ->
                var time = 0L
                fun settle() = repeat(24) {
                    time += 32_000_000L
                    scene.render(time).close()
                }
                fun tap(point: Offset) {
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                    settle()
                }
                // 点击涟漪会叠加半透明颜色，按 RGB 分量判断图标是否接近主题色。
                fun hasPrimaryIcon() = scene.render(time).use { image ->
                    checkNotNull(image.encodeToData()).use { png ->
                        val pixels = ImageIO.read(png.bytes.inputStream()).getRGB(width - 40, 20, 24, 24, null, 0, 24)
                        pixels.any { pixel ->
                            (0..16 step 8).all { shift ->
                                abs(((pixel shr shift) and 255) - ((primary shr shift) and 255)) <= 12
                            }
                        }
                    }
                }
                val icon = Offset(width - 28f, 32f)
                settle()
                val collapsed = toolbar
                val initialTabs = tabs
                assertFalse(hasPrimaryIcon())
                assertEquals(Rect.Zero, search)
                tap(icon)
                if (withTabs) {
                    assertEquals(initialTabs, tabs)
                    assertEquals(tabs.bottom + 8f, search.top)
                }
                assertEquals(16f, search.left)
                assertEquals(16f, toolbar.right - search.right)
                if (withFilters) {
                    assertEquals(search.left, filter.left)
                    assertEquals(search.bottom, filter.top)
                    assertEquals(filter.bottom, toolbar.bottom)
                } else {
                    assertEquals(8f, toolbar.bottom - search.bottom)
                }
                val expanded = toolbar
                query.value = "选课"
                settle()
                tap(icon)
                assertEquals(collapsed, toolbar)
                assertEquals(initialTabs, tabs)
                assertEquals("选课", query.value)
                assertTrue(hasPrimaryIcon())
                tap(icon)
                assertEquals(expanded, toolbar)
                tap(Offset(search.right - 24f, search.center.y))
                assertEquals("", query.value)
                tap(icon)
                assertFalse(hasPrimaryIcon())
            }
        }
    }
}
