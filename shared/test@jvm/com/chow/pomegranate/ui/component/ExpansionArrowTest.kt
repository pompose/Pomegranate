package com.chow.pomegranate.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

class ExpansionArrowTest {
    @Test
    fun arrowPassesThroughIntermediateFramesInBothDirections() {
        var expanded by mutableStateOf(false)
        ImageComposeScene(24, 24) {
            MaterialTheme(motionScheme = MotionScheme.expressive()) {
                ExpansionArrow(expanded)
            }
        }.use { scene ->
            fun frame(ms: Long) = scene.render(ms * 1_000_000L).use { image ->
                checkNotNull(image.encodeToData()).use { it.bytes }
            }

            val down = frame(0)
            expanded = true
            frame(16)
            frame(32)
            val opening = frame(80)
            val up = frame(1000)
            assertFalse(down.contentEquals(up))
            assertFalse(opening.contentEquals(down) || opening.contentEquals(up))
            expanded = false
            frame(1016)
            frame(1032)
            val closing = frame(1080)
            assertFalse(closing.contentEquals(up) || closing.contentEquals(down))
            assertContentEquals(down, frame(2000))
        }
    }
}
