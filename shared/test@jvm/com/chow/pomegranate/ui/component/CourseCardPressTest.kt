package com.chow.pomegranate.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.use
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CourseCardPressTest {
    @Test
    fun offCenterPressStartsOnTheTouchedSideAndStaysInsideAllFourCorners() {
        verifyRipple(onLongClick = {})
        verifyRipple(onLongClick = null)
    }

    private fun verifyRipple(onLongClick: (() -> Unit)?) {
        val background = Color.Black
        ImageComposeScene(180, 100) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(background)) {
                    ExpressiveActionCard(onClick = {}, onLongClick = onLongClick, containerColor = Color.White) {
                        Spacer(Modifier.fillMaxSize())
                    }
                }
            }
        }.use { scene ->
            fun frame(ms: Long) = scene.render(ms * 1_000_000L).use { ImageIO.read(it.encodeToData()!!.bytes.inputStream()) }
            val before = frame(0)
            val touch = Offset(32f, 50f)
            scene.sendPointerEvent(PointerEventType.Press, touch, type = PointerType.Touch)
            frame(16)
            val early = frame(50)
            assertNotEquals(before.getRGB(32, 50), early.getRGB(32, 50))
            assertEquals(before.getRGB(148, 50), early.getRGB(148, 50))
            frame(120)
            val held = frame(400)
            scene.sendPointerEvent(PointerEventType.Release, touch, type = PointerType.Touch)
            assertNotEquals(before.getRGB(90, 50), held.getRGB(90, 50))
            for (x in listOf(3, 176)) for (y in listOf(2, 97)) {
                assertEquals(background.toArgb(), held.getRGB(x, y), "Ripple at ($x, $y)")
            }
        }
    }
}
