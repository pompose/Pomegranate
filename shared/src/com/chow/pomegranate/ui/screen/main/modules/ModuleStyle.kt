package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.module_style_cards
import com.chow.pomegranate.module_style_index
import com.chow.pomegranate.module_style_stickers
import com.chow.pomegranate.timetable_card_style_classic
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import org.jetbrains.compose.resources.StringResource

internal enum class ModuleStyle(val id: String, val title: StringResource) {
    Stickers("stickers", Res.string.module_style_stickers),
    Index("index", Res.string.module_style_index),
    Cards("cards", Res.string.module_style_cards),
    Classic2025("classic_2025", Res.string.timetable_card_style_classic);

    companion object {
        val Default = Stickers

        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Default
    }
}

internal val LocalModuleStyle = compositionLocalOf { ModuleStyle.Default }

internal fun Modifier.notebookDots(dark: Boolean) = drawWithCache {
    val spacing = 13.dp.toPx()
    val radius = 0.75.dp.toPx()
    val color = if (dark) Color(0x27FFE8C7) else Color(0x29AF895B)
    val columns = (size.width / spacing).toInt()
    val rows = (size.height / spacing).toInt()
    onDrawBehind {
        for (row in 0..rows) {
            for (column in 0..columns) {
                drawCircle(color, radius, Offset((column + 0.5f) * spacing, (row + 0.5f) * spacing))
            }
        }
    }
}

private data class BadgeColors(val paper: Color, val ink: Color)

private val indexColors = listOf(
    BadgeColors(Color(0xFFDFE9E7), Color(0xFF186559)),
    BadgeColors(Color(0xFFEDE4D8), Color(0xFF855936)),
    BadgeColors(Color(0xFFE1E5F5), Color(0xFF41498A)),
)

@Composable
internal fun ModuleBadge(
    module: Module,
    style: ModuleStyle,
    section: Int,
    pressed: Boolean,
    dark: Boolean,
) {
    val sticker = style == ModuleStyle.Stickers
    val colors = if (style == ModuleStyle.Index) indexColors[section] else null
    val size = when {
        sticker -> 44.dp
        style == ModuleStyle.Index -> 33.dp
        else -> 34.dp
    }
    ExpressiveIconBadge(
        icon = module.icon,
        variant = module.ordinal,
        pressed = pressed,
        modifier = Modifier.size(size),
        iconSize = if (size < 40.dp) 20.dp else 24.dp,
        containerColor = if (dark) colors?.ink else colors?.paper,
        contentColor = if (dark) colors?.paper else colors?.ink,
        border = if (sticker) BorderStroke(2.dp, if (dark) Color(0xFFDECFC1) else Color.White) else null,
        shadowElevation = if (sticker) 2.dp else 0.dp,
    )
}
