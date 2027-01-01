package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.component.AnimatedToolbarContent
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CourseSelectionTabsTest {
    @Test
    fun indicatorMovesWithPagerAndBothFilterRowsCollapse() {
        lateinit var pager: PagerState
        var tabHeight = 0
        var contentTop = 0f
        ImageComposeScene(390, 480) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme(colorScheme = lightColorScheme(primary = Color.Red)) {
                    pager = rememberPagerState(initialPage = 1) { CourseSelectionTab.entries.size }
                    Column {
                        CourseSelectionTabs(pager, Modifier.onSizeChanged { tabHeight = it.height })
                        AnimatedToolbarContent(CourseSelectionTab.entries[pager.targetPage]) { page ->
                            when (page) {
                                CourseSelectionTab.Favorites -> Spacer(Modifier.height(96.dp))
                                CourseSelectionTab.Select -> Spacer(Modifier.height(48.dp))
                                else -> Unit
                            }
                        }
                        HorizontalPager(pager, Modifier.fillMaxSize().onGloballyPositioned {
                            contentTop = it.positionInRoot().y
                        }) { Spacer(Modifier.fillMaxSize()) }
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = List(count) {
                time += 16_000_000L
                scene.render(time).close()
                contentTop - tabHeight
            }
            fun indicatorX() = scene.render(time).use { image ->
                checkNotNull(image.encodeToData()).use { png ->
                    val row = ImageIO.read(png.bytes.inputStream()).getRGB(0, tabHeight - 2, 390, 1, null, 0, 390)
                    row.indices.filter { row[it] == 0xffff0000.toInt() }.average()
                }
            }
            fun tap(index: Int) {
                val point = Offset(61f + 90f * index, tabHeight / 2f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
            }
            assertEquals(48f, frames(8).last())
            val start = indicatorX()
            tap(2)
            val opening = frames(5)
            val middle = indicatorX()
            val closing = opening + frames(35)
            val end = indicatorX()
            assertTrue(start in 148.0..154.0 && end in 238.0..244.0 && start < middle && middle < end, "indicator: $start, $middle, $end")
            assertTrue(closing.any { it > 0 && it < 48 })
            assertEquals(0f, closing.last())
            tap(0)
            assertEquals(96f, frames(40).last())
            tap(2)
            val leavingFavorites = frames(40)
            assertTrue(leavingFavorites.any { it > 0 && it < 96 })
            assertEquals(0f, leavingFavorites.last())
            tap(1)
            frames(3)
            tap(0)
            frames(40)
            assertEquals(0, pager.settledPage)
            assertEquals(96f, contentTop - tabHeight)
        }
    }
}
