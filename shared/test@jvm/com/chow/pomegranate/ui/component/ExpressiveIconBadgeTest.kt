package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

class ExpressiveIconBadgeTest {
    @Test
    fun pressingEachShapeAndReleasingRestoresItsStaticOutline() {
        for (variant in 0..3) {
            var pressed by mutableStateOf(false)
            ImageComposeScene(80, 40) {
                MaterialTheme {
                    Row {
                        ExpressiveIconBadge(Icons.TwoTone.Schedule, variant, pressed)
                        ExpressiveIconBadge(Icons.TwoTone.Schedule, variant, false)
                    }
                }
            }.use { scene ->
                fun frame(ms: Long) = scene.render(ms * 1_000_000L).use { image ->
                    checkNotNull(image.encodeToData()).use { it.bytes }
                }
                val idle = frame(0)
                pressed = true
                frame(16)
                frame(32)
                assertFalse(idle.contentEquals(frame(1000)), "No press feedback for shape $variant")
                pressed = false
                frame(1016)
                frame(1032)
                assertContentEquals(idle, frame(2000), "Shape $variant did not return to rest")
            }
        }
    }
}
