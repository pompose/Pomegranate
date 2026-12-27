package com.chow.pomegranate.ui.component

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit

// 大部分短标题能直接用最大字号，只有放不下时才逐步缩小。
internal data class FitLabelSize(val minSize: TextUnit, val maxSize: TextUnit) : TextAutoSize {
    private val fallback = TextAutoSize.StepBased(minSize, maxSize)

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        if (!performLayout(constraints, text, maxSize).hasVisualOverflow) return maxSize
        return with(fallback) { getFontSize(constraints, text) }
    }
}
