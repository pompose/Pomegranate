package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.use
import com.chow.pomegranate.service.academic.affairs.model.ExemptionItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExemptionCardTest {
    @Test
    fun cardAnimatesBothWaysAndCanReopenDuringCollapse() {
        for (reason in listOf(null, "Line one\nLine two\nLine three\nLine four")) {
            val item = ExemptionItem(
                "101", "Calculus", "Mathematics", "Lee", 48.0, 3.0, "Exam", reason, null, null, null,
            )
            var height = 0
            ImageComposeScene(320, 600) {
                MaterialTheme(motionScheme = MotionScheme.expressive()) {
                    Box(Modifier.onSizeChanged { height = it.height }) {
                        ExemptionCard(item)
                    }
                }
            }.use { scene ->
                var time = 0L
                fun advance(frames: Int): Int {
                    repeat(frames) {
                        time += 16_000_000L
                        scene.render(time).close()
                    }
                    return height
                }

                fun tap() {
                    val point = Offset(40f, 24f)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                }

                val collapsed = advance(2)
                tap()
                val opening = advance(5)
                val expanded = advance(10)
                assertTrue(collapsed < opening && opening < expanded)
                assertEquals(expanded, advance(30))
                tap()
                val closing = advance(5)
                assertTrue(collapsed < closing && closing < expanded)
                tap()
                assertEquals(expanded, advance(60))
                tap()
                assertEquals(collapsed, advance(13))
                assertEquals(collapsed, advance(30))
            }
        }
    }
}
