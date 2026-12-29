package com.chow.pomegranate.ui.screen.main.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.component.CourseCardColors
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.component.TimetableCourseCard
import com.chow.pomegranate.ui.component.encodePng
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.screen.main.MainRoute
import com.chow.pomegranate.ui.screen.main.mainEntry
import com.chow.pomegranate.ui.theme.ThemeMode
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.Json

class TimetableImageTest {
    private val first = TimetableCourse("高等数学", "张老师", "1-16周(单)", "A101", DayOfWeek.MONDAY, setOf(1, 2))
    private val timetable = Timetable("", Semester(2026, Semester.Term.First), listOf(
        first,
        first.copy(name = "大学物理实验", weeksString = "2-16周(双)", classroom = "B201"),
        first.copy(name = "计算机网络", dayOfWeek = DayOfWeek.WEDNESDAY, sections = setOf(3, 4, 5, 6)),
        first.copy(name = "软件工程", dayOfWeek = DayOfWeek.SUNDAY, sections = setOf(12), weeksString = "17-18周"),
    ), null)

    private val route = TimetableImageRoute(
        timetable, Campus.Canton, emptyMap(), TimetableCardStyle.Colorful, emptySet(),
        week = 8, topInset = 64, bottomInset = 24,
    )

    @Test
    fun addingExamsKeepsCourseColorsAndClassicBorders() {
        val exam = CourseExam(
            "A", "高等数学", LocalDateTime(2026, 10, 19, 8, 30), LocalDateTime(2026, 10, 19, 10, 30),
            Campus.Canton, "一教301",
        )
        val extra = exam.copy(courseName = "A new subject")
        for (scheme in listOf(lightColorScheme(), darkColorScheme())) {
            for (style in TimetableCardStyle.entries) {
                val original = style.courseColors(timetable.courses, scheme)
                val withExams = style.courseColors(timetable.courses, scheme, listOf(extra, exam))
                assertEquals(original, withExams.filterKeys { it != extra.courseName })
                if (style == TimetableCardStyle.Colorful) {
                    assertTrue(extra.courseName in withExams)
                } else {
                    assertEquals(original[first.name], withExams[extra.courseName])
                }
            }
        }
    }

    @Test
    fun weekAndDayExamsUseTertiaryInsteadOfTheCoursePalette() {
        val exam = CourseExam(
            "A", "数据结构", LocalDateTime(2026, 10, 19, 8, 30), LocalDateTime(2026, 10, 19, 10, 30),
            Campus.Canton, "一教301",
        )
        val now = LocalDateTime(2026, 10, 19, 8, 0)
        val display = TimetableDisplay.of(timetable.courses, week = 7)
        val marker = Color(0xFFADEFD6)
        val palette = CourseCardColors(Color.Magenta)
        val show = mutableStateOf(true)
        val scheme = lightColorScheme(tertiaryContainer = marker, tertiary = Color(0xFF064D32))
        ImageComposeScene(390, 720) {
            MaterialTheme(colorScheme = scheme) {
                Surface {
                    Column {
                        if (show.value) DayExamCard(exam, now, false, palette) {}
                        TimetableWeekPage(
                            display, timetable, emptyMap(), mapOf(exam.courseName to palette), 7, Campus.Canton,
                            exams = if (show.value) listOf(exam) else emptyList(),
                            examTime = now,
                            onClick = { _, _, _ -> },
                        )
                    }
                }
            }
        }.use { scene ->
            fun render() = scene.render().use { ImageIO.read(it.encodeToData()!!.bytes.inputStream()) }
            val image = render()
            fun pixels(from: Int, end: Int) = (from until end).sumOf { y ->
                (0 until image.width).count { x -> image.getRGB(x, y) == marker.toArgb() }
            }
            assertTrue(pixels(0, 80) > 1000)
            assertTrue(pixels(180, image.height) > 1000)
            for (range in listOf(0 until 80, 140 until image.height)) {
                assertTrue(range.any { y ->
                    (0 until image.width).any { x -> image.getRGB(x, y) == scheme.tertiary.toArgb() }
                }, "Missing exam badge in $range")
            }
            show.value = false
            val hidden = render()
            assertTrue((0 until hidden.height).none { y ->
                (0 until hidden.width).any { x -> hidden.getRGB(x, y) == marker.toArgb() }
            })
            assertEquals(first, display.coursesAt(0, DayOfWeek.MONDAY).single())
        }
    }

    @Test
    fun timestampPushesWeekCardsDownWithoutResizingThem() {
        val height = mutableStateOf(0)
        val measured = mutableStateOf(0)
        val display = TimetableDisplay.of(timetable.courses, week = 7)
        val marker = Color.Magenta
        val palette = mapOf("计算机网络" to CourseCardColors(marker))
        ImageComposeScene(420, 840) {
            MaterialTheme {
                Scaffold(topBar = {
                    Spacer(Modifier.height(height.value.dp).onSizeChanged { measured.value = it.height })
                }) { padding ->
                    Column(Modifier.padding(padding)) {
                        TimetableWeekPage(
                            display, timetable, emptyMap(), palette, 7, Campus.Canton,
                            timestampHeight = { measured.value.dp },
                            onClick = { _, _, _ -> },
                        )
                    }
                }
            }
        }.use { scene ->
            fun cardRows(): List<Int> {
                val png = scene.render().use { ImageIO.read(it.encodeToData()!!.bytes.inputStream()) }
                return (0 until png.height).filter { y ->
                    (0 until png.width).any { x -> png.getRGB(x, y) == marker.toArgb() }
                }
            }
            val initial = cardRows()
            assertTrue(initial.isNotEmpty())
            for (offset in listOf(12, 24, 40, 0)) {
                height.value = offset
                assertEquals(initial.map { it + offset }, cardRows())
            }
        }
    }

    @Test
    fun cardStylesPreserveTheirOwnPreferenceNames() {
        assertEquals(TimetableCardStyle.Colorful, TimetableCardStyle.fromPreference("Colorful"))
        assertEquals(TimetableCardStyle.Classic, TimetableCardStyle.fromPreference("Classic"))
        for (style in TimetableCardStyle.entries) {
            assertEquals(style, TimetableCardStyle.fromPreference(style.name))
        }
        assertEquals(null, TimetableCardStyle.fromPreference(null))
        assertEquals(null, TimetableCardStyle.fromPreference("unknown"))
    }

    @Test
    fun classicUsesPunicaColorsForEveryCourseInBothThemes() {
        for (scheme in listOf(lightColorScheme(), darkColorScheme())) {
            val colors = TimetableCardStyle.Classic.courseColors(timetable.courses, scheme)
            assertEquals(timetable.courses.map { it.name }.toSet(), colors.keys)
            val palette = colors.values.distinct().single()
            assertEquals(scheme.secondaryContainer.copy(alpha = .4f).compositeOver(scheme.surface), palette.container)
            assertEquals(scheme.primary, palette.content)
            assertEquals(BorderStroke(1.5.dp, scheme.surfaceVariant), palette.border)
        }
    }

    @Test
    fun classicCardHidesOverlappingOtherWeekAndStackIndicatorBehindItsFace() {
        for (scheme in listOf(lightColorScheme(), darkColorScheme())) {
            val palette = TimetableCardStyle.Classic.courseColors(listOf(first), scheme).getValue(first.name)
            fun render(overlap: Boolean) = ImageComposeScene(100, 180) {
                MaterialTheme(colorScheme = scheme) {
                    Surface {
                        Box {
                            if (overlap) TimetableCourseCard("大学物理", "B201", otherWeek = true) {}
                            TimetableCourseCard(
                                first.name, first.classroom, Modifier.height(100.dp),
                                count = if (overlap) 2 else 1, colorOverride = palette,
                            ) {}
                        }
                    }
                }
            }.use { scene ->
                scene.render().use { ImageIO.read(it.encodeToData()!!.bytes.inputStream()) }
            }
            val single = render(false)
            val stacked = render(true)
            // 前卡内部与单独显示时完全一致，下方仍露出非本周课程。
            assertContentEquals(
                single.getRGB(12, 12, 76, 76, null, 0, 76),
                stacked.getRGB(12, 12, 76, 76, null, 0, 76),
            )
            assertEquals(scheme.surfaceContainerLow.toArgb(), stacked.getRGB(50, 140))
        }
    }

    @Test
    fun exportIsABottomSheetAboveTheMainDestination() {
        val provider = entryProvider<NavKey> { mainEntry {} }
        val main = provider(MainRoute)
        val image = provider(route)
        val scene = with(BottomSheetSceneStrategy<NavKey>()) {
            SceneStrategyScope<NavKey>().calculateScene(listOf(main, image))
        }
        assertIs<OverlayScene<NavKey>>(scene)
        assertEquals(listOf(main), scene.previousEntries)
        assertEquals(listOf(main), scene.overlaidEntries)
        assertEquals(listOf(image), scene.entries)
    }

    @Test
    fun restoresSemesterImageDestination() {
        assertEquals(route, Json.decodeFromString<TimetableImageRoute>(Json.encodeToString(route)))
    }

    @Test
    fun generatingImageKeepsChipAndActionButtonColors() {
        fun render(enabled: Boolean) = ImageComposeScene(400, 180) {
            MaterialTheme {
                Column {
                    ExportOptionChip("App theme", selected = true, enabled = enabled) {}
                    ExportOptionChip("Dark", selected = false, enabled = enabled) {}
                    ExportActions(enabled, {}, {}, {})
                }
            }
        }.use { scene ->
            scene.render().use { image -> checkNotNull(image.encodeToData()).use { it.bytes } }
        }
        assertContentEquals(render(true), render(false))
    }

    @Test
    fun sheetRendersInAllLanguagesAcrossWindowSizes() {
        val sizes = listOf(320 to 640, 720 to 360, 1280 to 820)
        for (language in AppLanguage.entries) for ((width, height) in sizes) {
            ImageComposeScene(width, height) {
                ProvideAppLanguage(language) {
                    CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                        MaterialTheme { TimetableImageSheet(route) }
                    }
                }
            }.use { scene ->
                scene.render().use { image ->
                    assertEquals(width, image.width)
                    assertEquals(height, image.height)
                }
            }
        }
    }

    @Test
    fun fullSemesterPngFitsEveryRatioIndependentlyOfPreviewWidth() {
        for (ratio in ImageRatio.entries) {
            val capture = mutableStateOf<CompletableDeferred<Unit>?>(null)
            lateinit var expected: Set<Int>
            var hiddenColor = 0
            lateinit var layer: GraphicsLayer
            val mode = when (ratio) {
                ImageRatio.Phone -> ThemeMode.Dark
                ImageRatio.Landscape -> ThemeMode.Light
                else -> ThemeMode.Auto
            }
            val width = if (ratio == ImageRatio.Landscape) 840 else 320
            ImageComposeScene(width, 640) {
                TimetableImageTheme(mode) {
                    val colors = TimetableCardStyle.Colorful.courseColors(timetable.courses, MaterialTheme.colorScheme)
                    // 周一单双周重叠，第 8 周的双周课在前。非本周课程采用页面的虚线样式。
                    hiddenColor = colors.getValue(first.name).container.toArgb()
                    expected = setOf(
                        colors.getValue("大学物理实验").container.toArgb(),
                        MaterialTheme.colorScheme.surfaceContainerLow.toArgb(),
                    )
                    Column {
                        layer = rememberGraphicsLayer()
                        TimetableImagePreview(layer, capture, ratio, route.topInset, route.bottomInset) {
                            SemesterGrid(route, route.style)
                        }
                    }
                }
            }.use { scene ->
                scene.render().close()
                val ready = CompletableDeferred<Unit>()
                capture.value = ready
                scene.render().close()
                assertTrue(ready.isCompleted)
                val bytes = runBlocking { layer.toImageBitmap().encodePng() }
                val png = ImageIO.read(bytes.inputStream())
                assertEquals(ratio.size?.width ?: width, png.width)
                assertEquals(ratio.size?.height ?: 640, png.height)
                for (x in listOf(0, png.width - 1)) for (y in listOf(0, png.height - 1)) {
                    assertEquals(255, png.getRGB(x, y) ushr 24, "Preview clipping leaked into $ratio")
                }
                assertEquals(255, png.getRGB(32, 0) ushr 24)
                val brightness = png.getRGB(32, 0) and 255
                if (mode != ThemeMode.Auto) assertEquals(mode == ThemeMode.Light, brightness > 128)
                // 最后一张卡应紧靠右下角，避免把原图等比缩放后留出大片空白。
                val found = mutableSetOf<Int>()
                val top = if (ratio == ImageRatio.Auto) route.topInset else 0
                val bottom = if (ratio == ImageRatio.Auto) route.bottomInset else 0
                val background = png.getRGB(0, 0)
                var lastX = 0
                var lastY = 0
                for (y in 0 until png.height step 8) for (x in 0 until png.width step 8) {
                    val pixel = png.getRGB(x, y)
                    if (y < top || y >= png.height - bottom) assertEquals(background, pixel)
                    if (pixel == hiddenColor) found += pixel
                    if (pixel in expected) {
                        found += pixel
                        lastX = maxOf(lastX, x)
                        lastY = maxOf(lastY, y)
                    }
                }
                assertEquals(expected, found, "Missing course cards in $ratio")
                assertTrue(lastX > png.width * .97 && lastY > (png.height - bottom) * .97, "Unused space in $ratio")
            }
        }
    }
}
