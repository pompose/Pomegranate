package com.chow.pomegranate.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.close_named_item
import com.chow.pomegranate.search
import com.chow.pomegranate.search_course_or_code
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun StudySearchButton(searching: Boolean, query: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        val search = stringResource(Res.string.search)
        val active = query.isNotBlank()
        val label = when {
            searching -> stringResource(Res.string.close_named_item, search)
            active -> "$search · $query"
            else -> search
        }
        Icon(
            Icons.Rounded.Search, label,
            tint = if (active) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}

@Composable
internal fun AnimatedStudySearch(
    visible: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    hasFilters: Boolean = false,
    hint: StringResource = Res.string.search_course_or_code,
) {
    AnimatedSearchField(visible, Modifier.padding(toolbarSearchPadding(hasFilters))) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 284.dp * LocalDensity.current.fontScale
            StudySearch(query, { if (visible) onQueryChange(it) }, stringResource(if (compact) Res.string.search else hint))
        }
    }
}

/** 页签切换时保留退出中的筛选行，让内容高度从旧页平滑过渡到新页。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> AnimatedToolbarContent(
    tab: T,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = tab,
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
        transitionSpec = {
            (fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()))
                .using(SizeTransform { _, _ -> motion.fastSpatialSpec() })
        },
        label = "Tab filters",
    ) { page ->
        Column(Modifier.fillMaxWidth()) { content(page) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnimatedSearchField(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(motion.fastSpatialSpec(), expandFrom = Alignment.Top) +
            fadeIn(motion.fastEffectsSpec()),
        exit = shrinkVertically(motion.fastSpatialSpec(), shrinkTowards = Alignment.Top) +
            fadeOut(motion.fastEffectsSpec()),
    ) {
        val focus = remember { FocusRequester() }
        val manager = LocalFocusManager.current
        var focused by remember { mutableStateOf(false) }
        Box(modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.hasFocus }) { content() }
        // 退出动画期间输入框仍在组合中，快速重开时也要重新获取焦点。
        LaunchedEffect(visible) {
            if (visible) {
                // 等待自适应布局中的输入框完成首次测量。
                withFrameNanos { }
                focus.requestFocus()
            } else if (focused) manager.clearFocus()
        }
    }
}
