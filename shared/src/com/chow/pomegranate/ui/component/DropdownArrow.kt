package com.chow.pomegranate.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun DropdownArrow(
    expanded: Boolean,
    contentDescription: String? = null,
    tint: Color = LocalContentColor.current,
) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "Dropdown arrow")
    Icon(Icons.Rounded.ExpandMore, contentDescription, Modifier.rotate(angle), tint = tint)
}

// 弹层可能在按下时就收到外部点击。由同一个菜单锚点处理整次手势，避免抬手时再次打开。
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.SuggestionArrow(expanded: Boolean, enabled: Boolean, label: String) {
    Box(
        Modifier.size(48.dp).semantics { contentDescription = label }
            .menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable, enabled),
        contentAlignment = Alignment.Center,
    ) {
        DropdownArrow(expanded)
    }
}
