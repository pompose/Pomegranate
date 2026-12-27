package com.chow.pomegranate.ui.screen.notice

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.service.academic.notice.model.BasicNotice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoticeListTest {
    @Test
    fun shortCardsStayCompactAndBrowserButtonOpensOnlyTheLink() {
        val notices = listOf(
            BasicNotice("教学安排", "2026-09-28", "https://example.org/1"),
            BasicNotice("关于组织开展本科生学科竞赛项目申报及材料审核工作的通知", "2026-09-25", "https://example.org/2"),
        )
        val state = NoticeUiState(notices = notices, isInitialLoading = false, canLoadMore = false)
        for ((width, scale) in listOf(390 to 1f, 320 to 1.4f, 740 to 1f)) {
            val grid = LazyStaggeredGridState()
            val links = mutableListOf<String>()
            val details = mutableListOf<BasicNotice>()
            ImageComposeScene(width, 600, density = Density(1f, scale)) {
                MaterialTheme {
                    NoticeList(
                        uiState = state,
                        gridState = grid,
                        contentPadding = PaddingValues.Zero,
                        onRetryLoadMore = {},
                        onContinueSearch = {},
                        onOpenInBrowser = { links.add(it) },
                        onOpenNotice = { details.add(it) },
                    )
                }
            }.use { scene ->
                scene.render().close()
                val (short, long) = grid.layoutInfo.visibleItemsInfo.take(2)
                if (scale == 1f) assertTrue(short.size.height in 48..80)
                assertTrue(long.size.height > short.size.height)
                fun tap(x: Float) {
                    val point = Offset(x, long.offset.y + grid.layoutInfo.beforeContentPadding + long.size.height / 2f)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                    scene.render().close()
                }
                tap(long.offset.x + long.size.width - 32f)
                assertEquals(listOf(notices.last().urlString), links)
                assertTrue(details.isEmpty())
                tap(long.offset.x + long.size.width / 2f)
                assertEquals(listOf(notices.last()), details)
                assertEquals(1, links.size)
            }
        }
    }
}
