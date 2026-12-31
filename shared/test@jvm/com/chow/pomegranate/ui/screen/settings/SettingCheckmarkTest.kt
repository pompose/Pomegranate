package com.chow.pomegranate.ui.screen.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingCheckmarkTest {
    @Test
    fun themeLabelMovesWithCheckmarkAndReturnsToCenter() {
        val checked = mutableStateOf(false)
        var labelX = 0f
        ImageComposeScene(100, 32) {
            MaterialTheme {
                Box(Modifier.size(100.dp, 32.dp), contentAlignment = Alignment.Center) {
                    Row {
                        ThemeCheckmark(checked.value)
                        Spacer(Modifier.size(20.dp).onGloballyPositioned { labelX = it.positionInRoot().x })
                    }
                }
            }
        }.use { scene ->
            fun position(frame: Int): Float {
                scene.render(frame * 16_000_000L).close()
                return labelX
            }
            assertEquals(40f, position(0))
            checked.value = true
            val entering = (1..40).map(::position)
            assertTrue(entering.any { it > 40f && it < 50f })
            assertEquals(50f, entering.last())
            checked.value = false
            val leaving = (41..80).map(::position)
            assertTrue(leaving.any { it > 40f && it < 50f })
            assertEquals(40f, leaving.last())
        }
    }

    @Test
    fun menuSelectionFadesInAndOutWithoutResizingTheIcon() {
        val checked = mutableStateOf(true)
        var shown = 0
        val sizes = mutableSetOf<IntSize>()
        ImageComposeScene(32, 32) {
            MaterialTheme {
                MenuCheckmark(checked.value, Modifier.onSizeChanged { sizes.add(it) }) { shown++ }
            }
        }.use { scene ->
            fun ink(ms: Long): Int = scene.render(ms * 1_000_000L).use { image ->
                Bitmap.makeFromImage(image).use { bitmap ->
                    (0 until 32 * 32).sumOf { bitmap.getColor(it % 32, it / 32) ushr 24 }
                }
            }
            assertEquals(0, ink(0))
            val entering = (1..40).map { ink(it * 16L) }
            assertTrue(entering.last() > 0)
            assertTrue(entering.any { it > 0 && it < entering.last() })
            assertEquals(1, shown)
            checked.value = false
            val leaving = (41..80).map { ink(it * 16L) }
            assertTrue(leaving.any { it > 0 && it < entering.last() })
            assertEquals(0, leaving.last())
            assertEquals(setOf(IntSize(20, 20)), sizes)
        }
    }
}
