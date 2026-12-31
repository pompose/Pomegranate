package com.chow.pomegranate.ui.screen.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.first

internal fun splitAccountProfile(width: Dp, height: Dp, fontScale: Float): Boolean {
    if (height >= width) return false
    val minWidth = if (height < 480.dp) 568.dp else 740.dp
    return width >= minWidth * fontScale.coerceIn(1f, 1.4f)
}

/** 仅在宽、高都富余时拉开控件，分屏和手机横屏保留紧凑间距。 */
internal fun accountProfileRoom(width: Dp, height: Dp): Float =
    minOf((width - 540.dp) / 300.dp, (height - 500.dp) / 300.dp).coerceIn(0f, 1f)

/** 返回时从离开前的布局开始。首次进入、取消添加和普通切号不播放收放动效。 */
@Composable
internal fun rememberProfileExpansion(single: Boolean): State<Float> {
    var expanded by rememberSaveable { mutableStateOf(single) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(single, lifecycle) {
        if (expanded != single) {
            lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            expanded = single
        }
    }
    return animateFloatAsState(
        if (expanded) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "Account profile",
    )
}

/** 资料和登录按钮各保留一份。切换账号数量时复用它们，编辑区按展开宽度测量，避免文字逐帧换行。 */
@Composable
internal fun AccountProfileLayout(
    expansion: Float,
    split: Boolean,
    viewportHeight: Dp,
    identity: @Composable () -> Unit,
    editor: @Composable () -> Unit,
    sessionAction: @Composable () -> Unit,
    personalActions: (@Composable () -> Unit)? = null,
    editorAlpha: Float = 1f,
    room: Float = 0f,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Box { identity() }
            Column { if (expansion > 0f) editor() }
            Box { sessionAction() }
            Column { if (expansion > 0f) personalActions?.invoke() }
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val wide = personalActions != null
        val baseGap = if (viewportHeight < 400.dp) 12.dp else 24.dp
        val gap = lerp(baseGap, 56.dp, room).roundToPx()
        val sessionGap = lerp(baseGap, if (split) 88.dp else 112.dp, room).roundToPx()
        val columnGap = if (wide) lerp(40.dp, 72.dp, room).roundToPx() else gap
        val editorWidth = when {
            wide -> (width - columnGap) / 2
            split -> minOf((width * .57f).toInt(), 460.dp.roundToPx())
            else -> minOf(width, lerp(480.dp, 560.dp, room).roundToPx())
        }
        val leftWidth = width - editorWidth - columnGap
        val info = children[0].measure(Constraints.fixedWidth(if (split) lerp(width, leftWidth, expansion) else width))
        val edits = children[1].measure(Constraints.fixedWidth(editorWidth))
        val buttonWidth = lerp(minOf(width, 144.dp.roundToPx()), editorWidth, expansion)
        val button = children[2].measure(Constraints.fixedWidth(buttonWidth))
        val personal = children[3].measure(Constraints.fixedWidth(if (wide) leftWidth else 0))
        val infoHeight = info.height + if (wide) gap + personal.height else 0
        val compactTop = 12.dp.roundToPx()
        val compactButtonY = compactTop + info.height + 8.dp.roundToPx()
        val editHeight = edits.height + sessionGap + button.height
        val fullHeight = if (split) maxOf(infoHeight, editHeight) else info.height + gap + editHeight
        val space = (viewportHeight.roundToPx() - fullHeight).coerceAtLeast(0)
        val top = (space * (if (split) .42f else .3f)).toInt().coerceAtLeast(8.dp.roundToPx())
        val infoY = if (split) top + (fullHeight - infoHeight) / 2 else top
        val editY = if (split) top + (fullHeight - editHeight) / 2 else top + info.height + gap
        val editX = if (split) width - editorWidth else (width - editorWidth) / 2
        // 平板横屏将两列的末行底部对齐。短横屏的右列仍然整体居中。
        val actionBottom = if (wide) top + fullHeight else editY + editHeight
        val buttonY = lerp(compactButtonY, actionBottom - button.height, expansion)
        val height = lerp(compactButtonY + button.height + 17.dp.roundToPx(), top + fullHeight, expansion)
        layout(width, height) {
            if (editorAlpha > 0f && expansion > 0f) {
                if (wide) {
                    personal.placeRelativeWithLayer(0, actionBottom - personal.height) { alpha = editorAlpha }
                }
                edits.placeRelativeWithLayer(editX, editY) { alpha = editorAlpha }
            }
            info.placeRelative(0, lerp(compactTop, infoY, expansion))
            button.placeRelative(lerp((width - button.width) / 2, editX, expansion), buttonY)
        }
    }
}
