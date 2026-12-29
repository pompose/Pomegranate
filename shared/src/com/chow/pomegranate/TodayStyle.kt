package com.chow.pomegranate

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.chow.pomegranate.ui.theme.DEFAULT_PRIMARY_COLOR
import com.chow.pomegranate.ui.theme.ThemeMode
import com.chow.pomegranate.ui.theme.examColors
import com.materialkolor.dynamicColorScheme
import kotlinx.serialization.Serializable

// 小组件进程可能在应用关闭后切换深浅色，一并保存两套 Material 配色。
@Serializable
data class TodayTheme(val light: TodayStyle, val dark: TodayStyle, val forceDark: Boolean? = null) {
    fun resolve(systemDark: Boolean) = if (forceDark ?: systemDark) dark else light

    companion object {
        val Default by lazy { from(DEFAULT_PRIMARY_COLOR, ThemeMode.Auto) }

        internal fun from(primary: Color, mode: ThemeMode): TodayTheme {
            val forced = when (mode) {
                ThemeMode.Auto -> null
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            return TodayTheme(TodayStyle.from(primary, false), TodayStyle.from(primary, true), forced)
        }
    }
}

@Serializable
data class TodayStyle(
    val surface: Int, val text: Int, val secondary: Int, val quiet: Int,
    val accent: Int, val highlight: Int, val divider: Int, val stripeA: Int, val stripeB: Int,
    val examStripe: Int = accent, val onExamStripe: Int = surface,
    val examHighlight: Int = highlight, val examText: Int = accent,
    val finishedExamHighlight: Int = surface, val finishedExamText: Int = quiet, val finishedExamStripe: Int = divider,
) {
    companion object {
        internal fun from(primary: Color, dark: Boolean): TodayStyle {
            val colors = dynamicColorScheme(primary = primary, isDark = dark, isAmoled = true)
            val surface = colors.surfaceContainerLow
            val exam = colors.examColors(finished = false)
            val finished = colors.examColors(finished = true)
            return TodayStyle(
                surface.toArgb(), colors.onSurface.toArgb(), colors.onSurfaceVariant.toArgb(),
                colors.onSurface.copy(alpha = .68f).compositeOver(surface).toArgb(),
                colors.onPrimaryContainer.toArgb(), colors.primaryContainer.toArgb(),
                colors.outlineVariant.toArgb(), colors.secondary.toArgb(), colors.tertiary.toArgb(),
                examStripe = exam.badge.toArgb(), onExamStripe = exam.onBadge.toArgb(),
                examHighlight = exam.container.toArgb(), examText = exam.content.toArgb(),
                finishedExamHighlight = finished.container.toArgb(), finishedExamText = finished.content.toArgb(),
                finishedExamStripe = finished.badge.toArgb(),
            )
        }
    }

    data class Row(
        val primary: Int, val detail: Int, val stripe: Int, val background: Int,
        val active: Boolean, val finished: Boolean,
    )

    // 高亮位置只决定是否显示状态标签，不覆盖考试的专用配色。
    fun row(index: Int, focus: Int, finished: Boolean, exam: Boolean = false): Row = when {
        exam && finished -> Row(
            finishedExamText, finishedExamText, finishedExamStripe, finishedExamHighlight,
            active = false, finished = true,
        )
        exam -> Row(examText, examText, examStripe, examHighlight, active = index == focus, finished = false)
        finished -> Row(quiet, quiet, divider, surface, active = false, finished = true)
        index == focus -> Row(accent, accent, accent, highlight, active = true, finished = false)
        else -> Row(text, secondary, if (index % 2 == 0) stripeA else stripeB, surface, active = false, finished = false)
    }
}
