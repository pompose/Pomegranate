package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.bundledNationalHoliday
import com.chow.pomegranate.repository.holidayMarkers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CampusCalendarLayoutTest {
    private val today = LocalDate(2026, 10, 1)
    private val months = calendarWeeks(
        LocalDate(2026, 9, 28)..LocalDate(2027, 1, 9),
        holidayMarkers(listOfNotNull(bundledNationalHoliday(2026), bundledNationalHoliday(2027))),
    ).groupBy { it.month }

    private fun calendar(
        state: LazyListState,
        width: Int,
        inset: Int = 0,
        fontScale: Float = 1f,
        selection: LocalDate? = null,
        colors: ColorScheme = lightColorScheme(),
    ): ImageComposeScene {
        val density = Density(1f, fontScale)
        val layout = density.calendarLayout(width.dp, 640.dp)
        return ImageComposeScene(width, 640, density = density) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme(colorScheme = colors) {
                    Surface { CalendarWeekList(state, months, emptyList(), layout, inset.dp, today, selection) {} }
                }
            }
        }
    }

    private fun labels(selection: LocalDate? = null, colors: ColorScheme = lightColorScheme()): IntArray {
        val state = LazyListState()
        return calendar(state, 412, selection = selection, colors = colors).use { scene ->
            scene.render(0).use { image ->
                val weeks = state.layoutInfo.visibleItemsInfo.filter { it.contentType == "week" }
                val png = checkNotNull(image.encodeToData()).use { it.bytes }
                val result = ImageIO.read(png.inputStream())
                // 第二周的下沿同时包含跨周国庆假期和补班色带。
                val start = weeks[1].offset + weeks[1].size * 2 / 3
                val end = weeks[1].offset + weeks[1].size
                result.getRGB(0, start, 412, end - start, null, 0, 412)
            }
        }
    }

    @Test
    fun holidayAndMakeupBandsFollowThemeColors() {
        val normal = labels()
        assertFalse(normal.contentEquals(labels(colors = lightColorScheme(primaryContainer = Color.Red))))
        assertFalse(normal.contentEquals(labels(colors = lightColorScheme(tertiaryContainer = Color.Green))))
    }

    @Test
    fun selectionKeepsHolidayAndMakeupBandsInPlace() {
        val initial = labels(null)
        assertTrue(initial.distinct().size > 1)
        assertContentEquals(initial, labels(LocalDate(2026, 10, 5)))
        assertContentEquals(initial, labels(LocalDate(2026, 10, 10)))
    }

    @Test
    fun widerWindowsKeepTheSameWeekSpacingAtTheSameFontSize() {
        fun weekHeight(width: Int, scale: Float = 1f): Int {
            val state = LazyListState()
            calendar(state, width, fontScale = scale).use { scene ->
                scene.render(0).close()
                val weeks = state.layoutInfo.visibleItemsInfo.filter { it.contentType == "week" }
                assertTrue(weeks.size >= 4)
                return weeks.map { it.size }.distinct().single()
            }
        }
        val regular = weekHeight(412)
        assertEquals(regular, weekHeight(860))
        assertTrue(weekHeight(860, 1.5f) > regular)
    }

    @Test
    fun navigationBarPaddingScrollsWithTheLastWeek() {
        for (inset in listOf(0, 24, 48)) {
            val state = LazyListState()
            calendar(state, 412, inset).use { scene ->
                scene.render(0).close()
                val initial = state.layoutInfo
                val bottomWeek = initial.visibleItemsInfo.last()
                assertTrue(bottomWeek.offset + bottomWeek.size >= initial.viewportEndOffset)
                runBlocking { state.scroll { scrollBy(10_000f) } }
                scene.render(500_000_000L).close()
                val info = state.layoutInfo
                val last = info.visibleItemsInfo.last()
                assertEquals(640, info.viewportSize.height)
                assertEquals(info.totalItemsCount - 1, last.index)
                assertEquals(16 + inset, info.viewportEndOffset - last.offset - last.size)
            }
        }
    }
}
