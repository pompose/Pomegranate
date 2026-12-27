package com.chow.pomegranate

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.chow.pomegranate.ui.theme.DEFAULT_PRIMARY_COLOR
import com.chow.pomegranate.ui.theme.ThemeMode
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
) {
    companion object {
        internal fun from(primary: Color, dark: Boolean): TodayStyle {
            val colors = dynamicColorScheme(primary = primary, isDark = dark, isAmoled = true)
            val surface = colors.surfaceContainerLow
            return TodayStyle(
                surface.toArgb(), colors.onSurface.toArgb(), colors.onSurfaceVariant.toArgb(),
                colors.onSurface.copy(alpha = .68f).compositeOver(surface).toArgb(),
                colors.onPrimaryContainer.toArgb(), colors.primaryContainer.toArgb(),
                colors.outlineVariant.toArgb(), colors.secondary.toArgb(), colors.tertiary.toArgb(),
            )
        }
    }

    data class Row(
        val primary: Int, val detail: Int, val stripe: Int, val active: Boolean, val finished: Boolean,
    )

    // Index is always relative to the whole day, even when earlier lessons are hidden.
    fun row(index: Int, focus: Int, finished: Boolean): Row = when {
        finished -> Row(quiet, quiet, divider, active = false, finished = true)
        index == focus -> Row(accent, accent, accent, active = true, finished = false)
        else -> Row(text, secondary, if (index % 2 == 0) stripeA else stripeB, active = false, finished = false)
    }
}
