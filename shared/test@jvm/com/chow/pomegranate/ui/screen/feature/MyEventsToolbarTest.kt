package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.component.AnimatedStudySearch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MyEventsToolbarTest {
    @Test
    fun scoreAndRecordTabsOnlyShowEachSnapshotOnce() {
        val page = mutableIntStateOf(0)
        val timestamp = mutableStateOf(1_700_000_000_000L)
        var height = 0
        ImageComposeScene(390, 160) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column(Modifier.onSizeChanged { height = it.height }) {
                        val state = StudyCatalogState(cachedAtMillis = timestamp.value, loading = false)
                        SecondClassroomFilters(
                            page.intValue, mapOf(0 to state, 2 to state), 0, QueryCacheStatus(),
                        ) {}
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun settle() = repeat(32) {
                time += 32_000_000L
                scene.render(time).close()
            }
            for (tab in listOf(0, 2)) {
                page.intValue = tab
                settle()
                assertTrue(height > 0)
            }
            for (tab in listOf(0, 2)) {
                page.intValue = tab
                settle()
                assertEquals(0, height)
            }
            timestamp.value++
            settle()
            assertTrue(height > 0)
        }
    }

    @Test
    fun filterRowStaysAboveTimestampWithSearchOpenOrClosed() {
        val page = mutableIntStateOf(3)
        val selected = mutableIntStateOf(0)
        val searching = mutableStateOf(false)
        val status = mutableStateOf(QueryCacheStatus())
        var height = 0
        ImageComposeScene(390, 240) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column(Modifier.onSizeChanged { height = it.height }) {
                        AnimatedStudySearch(searching.value, "", {}, hasFilters = true)
                        SecondClassroomFilters(page.intValue, emptyMap(), selected.intValue, status.value) {
                            selected.intValue = it
                        }
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = List(count) {
                time += 16_000_000L
                scene.render(time).close()
                height
            }
            fun settle() { frames(48) }
            settle()
            val full = height
            page.intValue = 2
            val closing = frames(48)
            assertTrue(closing.any { it in 1 until full })
            assertEquals(0, closing.last())
            page.intValue = 3
            val opening = frames(48)
            assertTrue(opening.any { it in 1 until full })
            assertEquals(full, opening.last())
            page.intValue = 2
            frames(5)
            page.intValue = 3
            settle()
            assertEquals(full, height)

            for (open in listOf(false, true)) {
                selected.intValue = 0
                searching.value = open
                settle()
                val filtersBottom = height
                status.value = QueryCacheStatus(if (open) 1_700_000_000_999L else 1_700_000_000_000L, updating = true)
                settle()
                assertTrue(height > filtersBottom)
                // 时间提示出现后，原筛选行上半部仍能点到“待开始”。
                val point = Offset(158f, filtersBottom - 34f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                settle()
                assertEquals(1, selected.intValue)
                assertEquals(filtersBottom, height)
                selected.intValue = 0
                settle()
                assertEquals(filtersBottom, height)
                page.intValue = 2
                settle()
                page.intValue = 3
                settle()
                assertEquals(filtersBottom, height)
                status.value = QueryCacheStatus()
            }
        }
    }
}
