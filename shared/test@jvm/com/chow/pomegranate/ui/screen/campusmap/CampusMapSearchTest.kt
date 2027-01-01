package com.chow.pomegranate.ui.screen.campusmap

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.ui.component.PomSearchBar
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CampusMapSearchTest {
    @Test
    fun draggingCategoriesUsesTheGutterButKeepsTheMapInset() {
        for (sidePanel in listOf(false, true)) {
            val width = if (sidePanel) 740 else 390
            val height = if (sidePanel) 280 else 640
            val edge = if (sidePanel) 16 else 0
            val y = if (sidePanel) 52 else 24
            var viewportX = 0f
            ImageComposeScene(width, height) {
                MaterialTheme(colorScheme = lightColorScheme(secondaryContainer = Color.Red)) {
                    CampusMapBody(
                        modifier = Modifier.fillMaxSize(),
                        searching = false,
                        search = {},
                        filters = { wrap, inset -> CampusMapFilters(PlaceGroup.All, wrap, inset) {} },
                        viewport = { Box(it.onGloballyPositioned { pos -> viewportX = pos.positionInRoot().x }) },
                        summary = {},
                        searchResults = null,
                    )
                }
            }.use { scene ->
                var time = 0L
                fun frame() {
                    time += 16_000_000L
                    scene.render(time).close()
                }
                fun edgePixels() = scene.render(time).use { image ->
                    checkNotNull(image.encodeToData()).use { png ->
                        ImageIO.read(png.bytes.inputStream()).getRGB(edge + 2, y - 10, 6, 20, null, 0, 6)
                            .count { it == Color.Red.toArgb() }
                    }
                }
                fun touch(type: PointerEventType, x: Float) {
                    scene.sendPointerEvent(type, Offset(edge + x, y.toFloat()), type = PointerType.Touch)
                    frame()
                }
                repeat(10) { frame() }
                val initialX = viewportX
                if (!sidePanel) assertEquals(16f, initialX)
                assertEquals(0, edgePixels())
                touch(PointerEventType.Press, 160f)
                touch(PointerEventType.Move, 135f)
                touch(PointerEventType.Move, 110f)
                repeat(3) { frame() }
                assertTrue(edgePixels() > 0, "No chip at the scrolling edge, sidePanel=$sidePanel")
                assertEquals(initialX, viewportX)
                touch(PointerEventType.Release, 110f)
            }
        }
    }

    @Test
    fun closingSearchRemovesItsPaddingOnPhoneAndInSidePanel() {
        for ((width, top) in listOf(390 to 0f, 840 to 28f)) {
            val searching = mutableStateOf(false)
            var filterTop = -1f
            ImageComposeScene(width, 640) {
                MaterialTheme {
                    CampusMapBody(
                        modifier = Modifier.fillMaxSize(),
                        searching = searching.value,
                        search = { PomSearchBar("", {}) },
                        filters = { _, _ ->
                            Box(Modifier.height(48.dp).onGloballyPositioned { filterTop = it.positionInRoot().y })
                        },
                        viewport = { Box(it) },
                        summary = {},
                        searchResults = null,
                    )
                }
            }.use { scene ->
                var time = 0L
                fun frames() = List(32) {
                    time += 16_000_000L
                    scene.render(time).close()
                    filterTop
                }
                assertEquals(top, frames().last())
                searching.value = true
                val expanded = frames().last()
                assertEquals(top + 64f, expanded)
                searching.value = false
                val closing = frames()
                assertTrue(closing.any { it > top && it < expanded })
                assertEquals(top, closing.last())
            }
        }
    }
}
