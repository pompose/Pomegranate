package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.StudyGroup
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.component.AnimatedStudySearch
import com.chow.pomegranate.ui.component.LocalProgressWavesEnabled
import com.chow.pomegranate.ui.component.StudyAcademicProgress
import com.chow.pomegranate.ui.component.StudyAchievement
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.component.StudyProgressCourse
import com.chow.pomegranate.ui.component.StudyRecord
import com.chow.pomegranate.ui.component.creditStatusLabel
import com.chow.pomegranate.ui.component.progressCourseCount
import com.chow.pomegranate.ui.component.progressCreditFraction
import java.awt.event.KeyEvent as AwtKeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AcademicProgressAdaptiveTest {
    @Test
    fun switchingFromModulesToCategoriesReusesCardsAndPausesHiddenWaves() {
        val labels = listOf("模块总览", "课程类别", "按学期")
        val creations = IntArray(labels.size)
        val waves = BooleanArray(labels.size)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        lateinit var pager: PagerState
        ImageComposeScene(390, 640) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                pager = rememberPagerState { labels.size }
                Column {
                    StudyCatalogTabs(labels, pager)
                    StudyCatalogPager(pager, academicProgress = true, Modifier.fillMaxSize()) { page ->
                        DisposableEffect(page) {
                            creations[page]++
                            onDispose { waves[page] = false }
                        }
                        val enabled = LocalProgressWavesEnabled.current
                        SideEffect { waves[page] = enabled }
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = repeat(count) {
                time += 16_000_000L
                scene.render(time).close()
            }
            frames(24)
            assertEquals(listOf(1, 0, 0), creations.toList())
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            frames(8)
            assertEquals(listOf(1, 1, 0), creations.toList())
            for (target in listOf(1, 0, 1, 2)) {
                val point = Offset(65f + 130f * target, 24f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                frames(3)
                assertEquals(target, pager.targetPage)
                assertTrue(pager.isScrollInProgress)
                frames(45)
                assertEquals(target, pager.settledPage)
                assertEquals(labels.indices.map { it == target }, waves.toList())
                assertEquals(if (target == 2) listOf(1, 1, 1) else listOf(1, 1, 0), creations.toList())
            }
        }
    }

    @Test
    fun countsFollowTheSelectedLanguageAndEnglishSingular() {
        val language = mutableStateOf(AppLanguage.SimplifiedChinese)
        var labels = emptyList<String>()
        ImageComposeScene(320, 320) {
            ProvideAppLanguage(language.value) {
                labels = listOf(
                    progressCourseCount(1), progressCourseCount(3), progressCreditFraction(1.0, 1.0),
                    creditStatusLabel(StudyAchievement(2.0, 3.0)),
                    creditStatusLabel(StudyAchievement(1.5, 3.0)),
                )
            }
        }.use { scene ->
            scene.render().close()
            assertEquals(listOf("1 门课程", "3 门课程", "1 / 1 学分", "还差 1 学分", "还差 1.5 学分"), labels)
            language.value = AppLanguage.TraditionalChinese
            scene.render().close()
            assertEquals(listOf("1 門課程", "3 門課程", "1 / 1 學分", "還差 1 學分", "還差 1.5 學分"), labels)
            language.value = AppLanguage.English
            scene.render().close()
            assertEquals(listOf("1 course", "3 courses", "1 / 1 credit", "1 credit short", "1.5 credits short"), labels)
        }
    }

    @Test
    fun semesterPickerShowsTheAcademicYearWhenAdmissionIsKnown() {
        var labels = emptyList<String>()
        ImageComposeScene(390, 640) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                labels = listOf(
                    semesterPickerLabel(2021, 6), semesterPickerLabel(null, 6),
                    semesterPickerLabel(2021, null), semesterPickerLabel(2021, 0),
                )
            }
        }.use { scene ->
            scene.render().close()
            assertEquals(listOf("2023-2024-2", "第 6 学期", "全部学期", "未明确"), labels)
        }
    }

    @Test
    fun allSemesterRowsShowEachAcademicYear() {
        val course = StudyProgressCourse("CS", "程序设计", "必修", 3.0, 0.0, "4,6", null)
        val converted = course.copy(suggestedSemesters = listOf(
            Semester(2022, Semester.Term.Second), Semester(2023, Semester.Term.Second),
        ))
        var labels = emptyList<String>()
        ImageComposeScene(390, 640) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                labels = listOf(converted.suggestedTermLabel(), course.suggestedTermLabel())
            }
        }.use { scene ->
            scene.render().close()
            assertEquals(listOf("建议学期 2022-2023-2 / 2023-2024-2", "第 4,6 学期"), labels)
        }
    }

    @Test
    fun searchAnimatesItsWholeHeightAndCanReopenWhileClosing() {
        for (hasFilters in listOf(false, true)) {
            val visible = mutableStateOf(false)
            var height = 0
            ImageComposeScene(390, 320) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        Column(Modifier.onSizeChanged { height = it.height }) {
                            AnimatedStudySearch(visible.value, "", {}, hasFilters = hasFilters)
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
                assertEquals(0, frames(3).last())
                visible.value = true
                val opening = frames(45)
                val full = opening.last()
                assertEquals(if (hasFilters) 64 else 72, full)
                assertTrue(opening.any { it in 1 until full })
                visible.value = false
                val closing = frames(5)
                assertTrue(closing.any { it in 1 until full })
                visible.value = true
                assertEquals(full, frames(45).last())
                visible.value = false
                assertEquals(0, frames(45).last())
            }
        }
    }

    @Test
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun toolbarSearchKeepsTheQueryWhenChoosingASemester() {
        val courses = listOf(
            StudyProgressCourse("CS7", "程序设计", "必修", 3.0, 0.0, "1", null),
            StudyProgressCourse("CS8", "英语", "必修", 3.0, 0.0, "1", null),
            StudyProgressCourse("IT7", "数据结构", "必修", 3.0, 0.0, "2", null),
        )
        val detail = StudyDetailRoute("module", "专业课", academicProgress = StudyAcademicProgress(0.0, 9.0, courses))
        val groups = listOf(StudyGroup("模块总览", listOf(StudyRecord("module", "专业课", detail = detail))))
        val state = LazyStaggeredGridState()
        val query = mutableStateOf("")
        ImageComposeScene(390, 640) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column {
                        AnimatedStudySearch(true, query.value, { query.value = it }, hasFilters = true)
                        AcademicProgressSemesterPage(groups, 2021, state, 0.dp, Semester(2021, Semester.Term.Second), query.value)
                    }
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
            fun tap(x: Float, y: Float) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Touch)
                advance()
            }
            advance()
            val viewport = state.layoutInfo.viewportSize
            assertEquals("2:IT7", state.layoutInfo.visibleItemsInfo.single().key)
            tap(368f, 88f) // 学期和完成状态共用一行。
            assertEquals("empty", state.layoutInfo.visibleItemsInfo.single().key)
            tap(180f, 88f)
            assertEquals("2:IT7", state.layoutInfo.visibleItemsInfo.single().key)
            tap(88f, 88f)
            tap(95f, 136f) // 手动改为全部学期，输入关键词后也保留此选择。
            assertEquals(3, state.layoutInfo.totalItemsCount)
            tap(90f, 36f)
            val event = AwtKeyEvent(java.awt.Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, '7')
            scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, '7'.code, nativeEvent = event))
            advance()
            assertEquals(2, state.layoutInfo.totalItemsCount)
            assertEquals(viewport, state.layoutInfo.viewportSize)
            tap(88f, 88f)
            tap(95f, 184f)
            assertEquals("0:CS7", state.layoutInfo.visibleItemsInfo.single().key)
            assertEquals(viewport, state.layoutInfo.viewportSize)
            tap(350f, 38f)
            assertEquals(2, state.layoutInfo.totalItemsCount)
            assertEquals(viewport, state.layoutInfo.viewportSize)
        }
    }

    @Test
    fun semesterControlsStayInPlaceWhenFilteringMidListAndSwitchingTerms() {
        val courses = List(40) {
            StudyProgressCourse("CS$it", "Course $it", "必修", 3.0, if (it < 20) 0.0 else 3.0, "${it % 2 + 1}", null)
        }
        val detail = StudyDetailRoute("module", "专业课", academicProgress = StudyAcademicProgress(60.0, 120.0, courses))
        val groups = listOf(StudyGroup("模块总览", listOf(StudyRecord("module", "专业课", detail = detail))))
        val state = LazyStaggeredGridState()
        ImageComposeScene(740, 440) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme { AcademicProgressSemesterPage(groups, 2021, state, 0.dp, Semester(2022, Semester.Term.First), "") }
            }
        }.use { scene ->
            var time = 0L
            fun advance() {
                repeat(12) {
                    time += 32_000_000L
                    scene.render(time).close()
                }
            }
            fun tap(x: Float, y: Float) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Touch)
                advance()
            }
            advance()
            val header = 440 - state.layoutInfo.viewportSize.height
            assertEquals(40, state.layoutInfo.totalItemsCount)
            state.requestScrollToItem(6, 11)
            advance()
            for (x in listOf(246f, 336f)) {
                tap(x, header - 24f)
                assertEquals(20, state.layoutInfo.totalItemsCount)
                assertEquals(6, state.firstVisibleItemIndex)
                assertEquals(11, state.firstVisibleItemScrollOffset)
                assertEquals(header, 440 - state.layoutInfo.viewportSize.height)
            }
            tap(68f, 24f)
            tap(95f, 120f)
            assertEquals(10, state.layoutInfo.totalItemsCount)
            assertEquals(0, state.firstVisibleItemIndex)
            assertTrue(state.layoutInfo.visibleItemsInfo.all { it.key.toString().substringBefore(':').toInt() % 2 == 0 })
            tap(68f, 24f)
            tap(95f, 168f)
            assertTrue(state.layoutInfo.visibleItemsInfo.all { it.key.toString().substringBefore(':').toInt() % 2 == 1 })
            tap(68f, 24f)
            tap(95f, 120f)
            assertTrue(state.layoutInfo.visibleItemsInfo.all { it.key.toString().substringBefore(':').toInt() % 2 == 0 })
        }
    }

    @Test
    fun semesterPageAdaptsToPaneSizeWithoutResettingExpandedCourses() {
        val courses = List(20) {
            StudyProgressCourse("CS$it", "Course $it", "必修", 3.0, 0.0, "1,2", null)
        }
        val detail = StudyDetailRoute("module", "专业课", academicProgress = StudyAcademicProgress(0.0, 60.0, courses))
        val groups = listOf(StudyGroup("模块总览", listOf(StudyRecord("module", "专业课", detail = detail))))
        for (scale in listOf(1f, 1.5f)) {
            val state = LazyStaggeredGridState()
            val language = mutableStateOf(AppLanguage.English)
            val size = mutableStateOf(320.dp to 760.dp)
            var pinned: Boolean? = null
            ImageComposeScene(1200, 760, density = Density(1f, scale)) {
                ProvideAppLanguage(language.value) {
                    MaterialTheme {
                        Box(Modifier.size(size.value.first, size.value.second)) {
                            AcademicProgressSemesterPage(groups, 2021, state, 0.dp, Semester(2022, Semester.Term.First), "") {
                                pinned = it
                            }
                        }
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
                fun item(key: String) = state.layoutInfo.visibleItemsInfo.single { it.key == key }
                advance()
                val first = item("0:CS0")
                assertEquals(1, state.layoutInfo.visibleItemsInfo.map { it.offset.x }.distinct().size)
                assertEquals(true, pinned)
                val headerHeight = 760 - state.layoutInfo.viewportSize.height
                assertTrue(headerHeight > 0)
                val point = Offset(70f, headerHeight + first.offset.y + 24f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                advance()
                assertTrue(item("0:CS0").size.height > first.size.height)
                language.value = AppLanguage.TraditionalChinese
                size.value = 840.dp to 760.dp
                advance()
                assertTrue(item("0:CS0").size.height > item("1:CS1").size.height)
                val lanes = state.layoutInfo.visibleItemsInfo.map { it.offset.x }.distinct()
                assertEquals(if (scale == 1f) 2 else 1, lanes.size)
                if (scale == 1f) {
                    assertEquals(item("0:CS0").offset.y, item("1:CS1").offset.y)
                    val third = state.layoutInfo.visibleItemsInfo.single { it.index == 2 }
                    assertEquals(item("1:CS1").offset.y + item("1:CS1").size.height + 8, third.offset.y)
                    assertEquals(item("1:CS1").offset.x, third.offset.x)
                }
                assertTrue(state.layoutInfo.visibleItemsInfo.none { it.key == "filters" })
                if (scale == 1f) assertEquals(48, 760 - state.layoutInfo.viewportSize.height)
                size.value = 1200.dp to 760.dp
                advance()
                assertEquals(if (scale == 1f) 3 else 2, state.layoutInfo.visibleItemsInfo.map { it.offset.x }.distinct().size)
                assertTrue(item("0:CS0").size.height > item("1:CS1").size.height)
                size.value = 360.dp to 180.dp
                advance()
                assertEquals(false, pinned)
                state.requestScrollToItem(8)
                advance()
                assertTrue(state.layoutInfo.visibleItemsInfo.none { it.key == "filters" })
                assertEquals(21, state.layoutInfo.totalItemsCount)
            }
        }
    }
}
