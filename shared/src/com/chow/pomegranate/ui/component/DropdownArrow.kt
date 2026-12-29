package com.chow.pomegranate.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color

@Composable
internal fun DropdownArrow(
    expanded: Boolean,
    contentDescription: String? = null,
    tint: Color = LocalContentColor.current,
) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "Dropdown arrow")
    Icon(Icons.Rounded.ExpandMore, contentDescription, Modifier.rotate(angle), tint = tint)
}
