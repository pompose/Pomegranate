package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.ui.component.ErrorContent
import kotlin.test.Test
import kotlin.test.assertTrue

class CourseRetryLayoutTest {
    @Test
    fun retryStaysWithTheMessageInTheCenterOfTheAvailableHeight() {
        for ((width, height) in listOf(360 to 800, 768 to 1024)) {
            var centerY = 0f
            ImageComposeScene(width, height) {
                MaterialTheme {
                    ErrorContent(IllegalStateException("选课数据加载失败。"), contentPadding = PaddingValues(top = 96.dp)) {
                        FilledTonalButton(
                            onClick = {},
                            modifier = Modifier.onGloballyPositioned { centerY = it.boundsInRoot().center.y },
                        ) { Text("重试") }
                    }
                }
            }.use { it.render().close() }
            val middle = (height + 96) / 2f
            assertTrue(centerY in middle..(middle + 100), "Retry at $centerY for height $height")
        }
    }
}
