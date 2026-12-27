package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertEquals

class PomSearchTopBarTest {
    @Test
    fun searchAndFiltersShareMarginsWithoutExtraVerticalPadding() {
        for (withFilters in listOf(true, false)) {
            var toolbar = Rect.Zero
            var search = Rect.Zero
            var filter = Rect.Zero
            ImageComposeScene(390, 400) {
                MaterialTheme {
                    val filters: @Composable () -> Unit = {
                        ToolbarFilterRow {
                            item {
                                Box(Modifier.onGloballyPositioned { filter = it.boundsInRoot() }) {
                                    FilterChip(true, {}, { Text("全部") })
                                }
                            }
                        }
                    }
                    Column {
                        PomSearchTopBar(
                            title = { Text("教学通知") },
                            modifier = Modifier.onGloballyPositioned { toolbar = it.boundsInRoot() },
                            searchBar = {
                                PomSearchBar("", {}, Modifier.onGloballyPositioned { search = it.boundsInRoot() })
                            },
                            footer = filters.takeIf { withFilters },
                        )
                    }
                }
            }.use { it.render().close() }
            assertEquals(16f, search.left)
            assertEquals(16f, toolbar.right - search.right)
            if (withFilters) {
                assertEquals(search.left, filter.left)
                assertEquals(search.bottom, filter.top)
                assertEquals(filter.bottom, toolbar.bottom)
            } else {
                assertEquals(8f, toolbar.bottom - search.bottom)
            }
        }
    }
}
