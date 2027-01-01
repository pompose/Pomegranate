package com.chow.pomegranate.ui.screen.feature

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize

// 卡片高度逐帧变化，后续条目再做位移动画会遮住正在展开的详情。
internal fun LazyItemScope.courseCardAnimation(): Modifier = Modifier.animateItem(
    fadeInSpec = tween(120), placementSpec = null, fadeOutSpec = tween(90),
)

@Composable
internal fun ExpandableCourseDetails(
    expanded: Boolean,
    resize: FiniteAnimationSpec<IntSize> = tween(180),
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(resize, expandFrom = Alignment.Top) + fadeIn(tween(100)),
        exit = shrinkVertically(resize, shrinkTowards = Alignment.Top) + fadeOut(tween(90)),
    ) { content() }
}
