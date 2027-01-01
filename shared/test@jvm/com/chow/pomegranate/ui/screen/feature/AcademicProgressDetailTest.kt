package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.component.AnimatedStudySearch
import com.chow.pomegranate.ui.component.StudyAcademicProgress
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.component.StudyProgressCourse
import com.chow.pomegranate.ui.navigation.LocalBackStack
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AcademicProgressDetailTest {
    @Test
    fun repeatedSearchTogglesKeepTheSummaryCollapsedAndCoursesInPlace() {
        val rows = List(40) { index ->
            ProgressCourseRow(index, StudyProgressCourse("CS$index", "课程 $index", "必修", 3.0, 0.0, "1", null))
        }
        val searching = mutableStateOf(false)
        val state = LazyStaggeredGridState(10, 9)
        val header = TopAppBarState(-124f, -124f, 0f)
        ImageComposeScene(390, 560) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme(motionScheme = MotionScheme.expressive()) {
                    ProgressCourseList(
                        id = "search", courses = rows, hasUnconfirmed = false,
                        listState = state, bottomInset = 0.dp, headerState = header,
                        header = { Spacer(Modifier.height(100.dp)) },
                        search = { AnimatedStudySearch(searching.value, "", {}, hasFilters = true) },
                    )
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = List(count) {
                time += 16_000_000L
                scene.render(time).close()
                assertEquals(header.heightOffsetLimit, header.heightOffset)
                assertEquals(10, state.firstVisibleItemIndex)
                assertEquals(9, state.firstVisibleItemScrollOffset)
                state.layoutInfo.viewportSize.height
            }
            val closed = frames(3).last()
            repeat(10) { index ->
                searching.value = true
                val opening = frames(if (index % 2 == 0) 30 else 6)
                assertTrue(opening.any { it in (closed - 63) until closed })
                searching.value = false
                frames(if (index % 2 == 0) 5 else 30)
            }
            assertEquals(closed, frames(24).last())
        }
    }

    @Test
    fun toolbarBackLeavesTheDetailWithSearchOpen() {
        val route = StudyDetailRoute("module", "专业课", academicProgress = StudyAcademicProgress(1.0, 2.0, emptyList()))
        val stack = NavBackStack<NavKey>(AcademicProgressRoute, route)
        ImageComposeScene(390, 640) {
            CompositionLocalProvider(LocalBackStack provides stack) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme { AcademicProgressDetailScreen(route) }
                }
            }
        }.use { scene ->
            var time = 0L
            fun advance() {
                repeat(16) {
                    time += 32_000_000L
                    scene.render(time).close()
                }
            }
            fun tap(x: Float) {
                val point = Offset(x, 32f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                advance()
            }
            advance()
            tap(362f)
            assertEquals(route, stack.last())
            tap(28f)
            assertEquals(AcademicProgressRoute, stack.single())
        }
    }

    @Test
    fun completionFiltersDoNotScrollToTheFilterBar() {
        val rows = List(40) { index ->
            val earned = if (index < 20) 0.0 else 3.0
            val name = "CS${100 + index}"
            ProgressCourseRow(index, StudyProgressCourse(name, name, "必修", 3.0, earned, "1", null))
        }
        val state = LazyStaggeredGridState()
        ImageComposeScene(390, 560) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    ProgressCourseList(
                        id = "progress", courses = rows, hasUnconfirmed = false,
                        listState = state, bottomInset = 0.dp,
                        header = { Spacer(Modifier.height(100.dp)) },
                    )
                }
            }
        }.use { scene ->
            var time = 0L
            fun advance() {
                repeat(12) {
                    time += 32_000_000L
                    scene.render(time).close()
                }
            }
            fun select(x: Float, expectedCourses: Int) {
                val point = Offset(x, 560 - state.layoutInfo.viewportSize.height - 24f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                advance()
                assertEquals(expectedCourses, state.layoutInfo.totalItemsCount)
            }
            advance()
            select(125f, 20) // 未完成
            assertEquals(0, state.firstVisibleItemIndex)
            select(220f, 20) // 已完成
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.key == rows[20].key })
            assertEquals(0, state.firstVisibleItemIndex)
            select(44f, 40) // 全部
            state.requestScrollToItem(7, 13)
            advance()
            val offset = state.layoutInfo.visibleItemsInfo.single { it.index == 7 }.offset
            fun checkPosition(courseIndex: Int) {
                val item = state.layoutInfo.visibleItemsInfo.single { it.key == rows[courseIndex].key }
                assertEquals(offset, item.offset)
            }
            select(125f, 20)
            checkPosition(7)
            select(125f, 20) // 重复点击已选项
            checkPosition(7)
            select(220f, 20) // 课程集合完全变化，仍保留原来的滚动位置
            checkPosition(27)
            select(44f, 40)
            checkPosition(7)
        }
    }

    @Test
    fun scrollingCollapsesTheSummaryAndFilteringToOneCourseKeepsItCollapsed() {
        val rows = List(24) { index ->
            val name = "CS${100 + index}"
            val earned = if (index == 0) 0.0 else 3.0
            ProgressCourseRow(index, StudyProgressCourse(name, name, "必修", 3.0, earned, "1", null))
        }
        val state = LazyStaggeredGridState()
        val searching = mutableStateOf(false)
        ImageComposeScene(390, 560) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    val header = rememberTopAppBarState()
                    Scaffold(floatingActionButton = { ProgressBackToTopButton(state, header) }) { _ ->
                        ProgressCourseList(
                            id = "collapse", courses = rows, hasUnconfirmed = false,
                            listState = state, bottomInset = 0.dp, headerState = header,
                            header = { Spacer(Modifier.height(100.dp)) },
                            search = { AnimatedStudySearch(searching.value, "", {}, hasFilters = true) },
                        )
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                time += 25_000_000L
                scene.render(time).close()
            }
            fun touch(type: PointerEventType, y: Float) {
                scene.sendPointerEvent(type, Offset(122f, y), type = PointerType.Touch, timeMillis = time / 1_000_000)
                frame()
            }
            fun swipe(start: Float, step: Float) {
                touch(PointerEventType.Press, start)
                for (i in 1..12) touch(PointerEventType.Move, start + step * i)
                touch(PointerEventType.Release, start + step * 12)
                repeat(32) { frame() }
            }
            fun barHeight() = 560 - state.layoutInfo.viewportSize.height
            repeat(3) { frame() }
            val expanded = barHeight()
            swipe(440f, -25f)
            val collapsed = barHeight()
            assertTrue(collapsed < expanded)
            searching.value = true
            repeat(24) { frame() }
            val withSearch = barHeight()
            assertEquals(collapsed + 64, withSearch)
            touch(PointerEventType.Press, 88f)
            touch(PointerEventType.Release, 88f)
            repeat(20) { frame() }
            assertEquals(1, state.layoutInfo.totalItemsCount)
            assertEquals(withSearch, barHeight())
            assertTrue(!state.canScrollBackward)
            val button = Offset(354f, 524f)
            scene.sendPointerEvent(PointerEventType.Press, button, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, button, type = PointerType.Touch)
            repeat(40) { frame() }
            assertEquals(expanded + 64, barHeight())
            searching.value = false
            repeat(24) { frame() }
            assertEquals(expanded, barHeight())
            swipe(440f, -25f)
            assertEquals(collapsed, barHeight())
            swipe(120f, 25f)
            assertEquals(expanded, barHeight())
        }
    }

    @Test
    fun courseRowsExpandIndependentlyAndStaySeparated() {
        val courses = listOf(
            StudyProgressCourse("CS101", "程序设计", "必修", 3.0, 3.0, "1", "已通过免修审核"),
            StudyProgressCourse("CS102", "数据结构", "必修", 4.0, 0.0, "2", null),
            StudyProgressCourse("CS103", "计算机网络", "选修", 2.0, 0.0, "3", "  "),
        )
        val state = LazyStaggeredGridState()
        val items = StudyAcademicProgress(3.0, 9.0, courses).filteredCourses("")
        val colors = lightColorScheme()
        ImageComposeScene(390, 900) {
            MaterialTheme(colorScheme = colors, motionScheme = MotionScheme.expressive()) {
                ProgressCourseList(
                    id = "progress", courses = items, hasUnconfirmed = false,
                    listState = state, bottomInset = 0.dp, header = {},
                )
            }
        }.use { scene ->
            var time = 0L
            fun frame(): List<IntRange> {
                time += 16_000_000L
                return scene.render(time).use { image ->
                    Bitmap.makeFromImage(image).use { bitmap ->
                        // 展开时逐帧检查课程行和实际绘制的状态图标，防止相邻行被遮挡。
                        val listTop = 900 - state.layoutInfo.viewportSize.height - state.layoutInfo.viewportStartOffset
                        state.layoutInfo.visibleItemsInfo.map { item ->
                            val top = listTop + item.offset.y
                            val center = top + 24
                            // 图标边缘有抗锯齿和点击波纹，比较局部亮度，避免依赖单个像素的精确色值。
                            val background = bitmap.getColor(23, center) shr 8 and 255
                            val ink = (center - 9..center + 9).minOf { y ->
                                (26..42).minOf { x -> bitmap.getColor(x, y) shr 8 and 255 }
                            }
                            assertTrue(background - ink > 50, "Row ${item.key} at $center: $background / $ink")
                            top until top + item.size.height
                        }
                    }
                }
            }
            fun tap(row: IntRange) {
                val point = Offset(90f, row.first + 24f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
            }
            repeat(3) { frame() }
            val initial = frame()
            assertEquals(3, initial.size)
            fun toggle(row: IntRange): List<IntRange> {
                tap(row)
                var rows = initial
                repeat(15) {
                    rows = frame()
                    assertEquals(3, rows.size)
                    assertEquals(initial.first().first, rows.first().first)
                    for ((a, b) in rows.zipWithNext()) assertEquals(a.last + 1 + 8, b.first)
                }
                return rows
            }
            val firstOpen = toggle(initial.first())
            assertTrue(firstOpen[1].first > initial[1].first)
            val bothOpen = toggle(firstOpen[1])
            assertEquals(firstOpen[0], bothOpen[0])
            assertTrue(bothOpen[2].first > firstOpen[2].first)
            // 前两门分别是 null 和空白，只有最后一门有免修说明。
            assertEquals(bothOpen[0].count(), bothOpen[1].count())
            val secondOpen = toggle(bothOpen.first())
            assertEquals(initial.first(), secondOpen.first())
            assertTrue(secondOpen[2].first > initial[2].first)
            assertEquals(initial, toggle(secondOpen[1]))
            val withExemption = toggle(initial.last())
            assertTrue(withExemption.last().count() > firstOpen.first().count())
        }
    }
}
