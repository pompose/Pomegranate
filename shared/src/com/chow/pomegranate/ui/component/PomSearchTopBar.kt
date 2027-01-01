package com.chow.pomegranate.ui.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.academic_notice
import com.chow.pomegranate.ui.theme.PomegranateExpressiveTheme
import org.jetbrains.compose.resources.stringResource

internal fun toolbarSearchPadding(hasFilters: Boolean) = PaddingValues(
    start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (hasFilters) 0.dp else 8.dp,
)

/** 两端留白跟随标签滚动，选中靠边的标签时将它完整移入视口。 */
@Composable
internal fun ScrollableChipRow(
    count: Int,
    selected: Int,
    horizontalPadding: Dp = 16.dp,
    chip: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(count) { index ->
            val requester = remember { BringIntoViewRequester() }
            val active = selected == index
            LaunchedEffect(active) { if (active) requester.bringIntoView() }
            chip(index, Modifier.bringIntoViewRequester(requester))
        }
    }
}

/** 筛选标签的触控区域已包含上下留白。 */
@Composable
internal fun ToolbarFilterRow(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    content: LazyListScope.() -> Unit,
) {
    AnimatedLazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/**
 * 融合搜索栏的顶部导航。
 *
 * 标题栏、搜索栏和 [footer] 共用同一层顶栏背景。
 *
 * @param title 标题
 * @param tabs 搜索栏上方的页签
 * @param searchBar 搜索栏，外边距由顶栏提供，`null` 表示不展示
 * @param query 折叠时保留搜索条件，并以主题色提示当前关键词
 * @param footer 搜索栏下方的附加内容，例如筛选标签行
 * @param navigationIcon 左侧导航图标
 * @param actions 右侧操作
 * @param shadowElevation 容器阴影
 */
@Composable
fun PomSearchTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    searchBar: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    shadowElevation: Dp = ToolbarShadowElevation,
    query: String = "",
    tabs: (@Composable () -> Unit)? = null,
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    PomTopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = {
            if (searchBar != null) StudySearchButton(searching, query) { searching = !searching }
            actions()
        },
        shadowElevation = shadowElevation,
        footer = {
            tabs?.invoke()
            if (searchBar != null) {
                AnimatedSearchField(searching, Modifier.padding(toolbarSearchPadding(footer != null)), searchBar)
            }
            footer?.invoke()
        },
    )
}

@Preview
@Composable
private fun PomSearchTopBarPreview() {
    PomegranateExpressiveTheme {
        PomSearchTopBar(
            title = { Text(stringResource(Res.string.academic_notice)) },
            searchBar = {
                PomSearchBar(
                    query = "",
                    onQueryChange = {},
                )
            },
            footer = {
                Text(
                    "全部 · 标题 · 日期",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            },
        )
    }
}
