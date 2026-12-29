package com.chow.pomegranate.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal data class ExamColors(
    val container: Color,
    val content: Color,
    val badge: Color,
    val onBadge: Color,
)

// 课表与小组件共用。结束后向中性色过渡，避免整张卡片降低透明度影响文字对比度。
internal fun ColorScheme.examColors(finished: Boolean): ExamColors = if (finished) {
    ExamColors(
        lerp(tertiaryContainer, surface, .55f),
        onSurfaceVariant,
        lerp(tertiary, onSurfaceVariant, .55f),
        onTertiary,
    )
} else {
    ExamColors(tertiaryContainer, onTertiaryContainer, tertiary, onTertiary)
}
