package com.chow.pomegranate

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.theme.ThemeMode
import com.chow.pomegranate.ui.theme.examColors
import com.materialkolor.dynamicColorScheme
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class DesktopTodayTest {
    @Test
    fun widgetThemeSurvivesCacheAndRespectsAppMode() {
        val seed = Color(0xff00785b)
        val theme = TodayTheme.from(seed, ThemeMode.Auto)
        val schedule = TodaySchedule("今日课表", "上课中", "下一节", "已结束", "无课", "休息", "同步", emptyList(), theme = theme)
        assertEquals(schedule, TodaySchedule.decode(schedule.encode()))
        val oldCache = schedule.copy(theme = null).encode().dropLast(1) + ""","verify":"old"}"""
        assertEquals(schedule.copy(theme = null), TodaySchedule.decode(oldCache))
        for (night in listOf(false, true)) {
            val scheme = dynamicColorScheme(primary = seed, isDark = night, isAmoled = true)
            val colors = theme.resolve(night)
            assertEquals(scheme.primaryContainer.toArgb(), colors.highlight)
            assertEquals(scheme.onPrimaryContainer.toArgb(), colors.accent)
            assertNotEquals(TodayTheme.Default.resolve(night).highlight, colors.highlight)
            assertEquals(theme.dark, TodayTheme.from(seed, ThemeMode.Dark).resolve(night))
            assertEquals(theme.light, TodayTheme.from(seed, ThemeMode.Light).resolve(night))
        }
    }

    @Test
    fun examsKeepTertiaryColorsWhenFocusedAndDimWhenFinished() {
        val seed = Color(0xff00785b)
        val theme = TodayTheme.from(seed, ThemeMode.Auto)
        for (night in listOf(false, true)) {
            val scheme = dynamicColorScheme(primary = seed, isDark = night, isAmoled = true)
            val colors = theme.resolve(night)
            for (focus in listOf(-1, 0, 1)) {
                val exam = colors.row(0, focus, finished = false, exam = true)
                assertEquals(focus == 0, exam.active)
                assertEquals(scheme.tertiaryContainer.toArgb(), exam.background)
                assertEquals(scheme.onTertiaryContainer.toArgb(), exam.primary)
                assertEquals(exam.primary, exam.detail)
                assertEquals(scheme.tertiary.toArgb(), exam.stripe)
                assertEquals(scheme.onTertiary.toArgb(), colors.onExamStripe)
            }
            val past = colors.row(0, 0, finished = true, exam = true)
            assertFalse(past.active)
            assertEquals(scheme.examColors(true).container.toArgb(), past.background)
            assertNotEquals(colors.examHighlight, past.background)
            assertEquals(scheme.onSurfaceVariant.toArgb(), past.primary)
            assertEquals(colors.highlight, colors.row(0, 0, false).background)
            assertEquals(colors.surface, colors.row(0, 1, false).background)
        }
    }

    @Test
    fun stripesUseDayOrderAndFinishedOverlapsAreDimmed() {
        for (colors in listOf(TodayTheme.Default.light, TodayTheme.Default.dark)) {
            val rows = (0..3).map { colors.row(it, 1, false) }
            assertEquals(colors.accent, rows[1].primary)
            assertEquals(colors.quiet, colors.row(2, 1, true).detail)
            assertNotEquals(rows[2].stripe, rows[3].stripe)
            assertEquals(rows[0].stripe, rows[2].stripe)
            assertEquals(colors.divider, colors.row(0, 1, true).stripe)
        }
    }

    @Test
    fun rendersEmptyActiveAndFinishedInBothThemes() {
        val day = TodayDay("2026-10-21", "10月21日 周三", "第 8 周", listOf(
            TodayLesson("08:00", "09:40", "大学英语", "北四 206"),
            TodayLesson("10:00", "11:40", "数据结构", "一教 409"),
            TodayLesson("14:10", "15:50", "计算机网络", "北三 503"),
            TodayLesson("16:10", "17:50", "经济学导论", "北二 402"),
        ))
        val schedule = TodaySchedule("今日课表", "上课中", "下一节", "已结束", "无课", "休息", "同步", listOf(day))
        fun render(time: String, dark: Boolean, data: TodaySchedule = schedule) =
            ImageComposeScene(352, 376) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        TodayCard(data, day.date, time, dark, {}) { Text(data.title) }
                    }
                }
            }.use { scene -> scene.render().use { image -> checkNotNull(image.encodeToData()).use { it.bytes } } }

        for (dark in listOf(false, true)) {
            val live = render("10:35", dark)
            assertFalse(live.contentEquals(render("18:00", dark)))
            val empty = day.copy(lessons = emptyList())
            val withSyncDate = empty.copy(notice = "10/20 同步")
            assertContentEquals(
                render("10:35", dark, schedule.copy(days = listOf(empty))),
                render("10:35", dark, schedule.copy(days = listOf(withSyncDate))),
            )
            assertFalse(live.contentEquals(render("10:35", dark, schedule.copy(days = listOf(day.copy(lessons = emptyList()))))))
        }
    }
}
