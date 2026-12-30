package com.chow.pomegranate.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

@Composable
internal fun ExpansionArrow(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = LocalContentColor.current,
) {
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "Expansion arrow",
    )
    Icon(Icons.Rounded.ExpandMore, contentDescription, modifier.graphicsLayer { rotationZ = rotation }, tint)
}

@Composable
internal fun ExpandableContent(expanded: Boolean, content: @Composable () -> Unit) {
    updateTransition(expanded, label = "Expandable content").ExpandableContent(content)
}

@Composable
internal fun Transition<Boolean>.ExpandableContent(content: @Composable () -> Unit) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = { it },
        enter = expandVertically(motion.defaultSpatialSpec(), expandFrom = Alignment.Top) +
            fadeIn(motion.fastEffectsSpec()),
        exit = shrinkVertically(motion.defaultSpatialSpec(), shrinkTowards = Alignment.Top) +
            fadeOut(motion.fastEffectsSpec()),
    ) { content() }
}
