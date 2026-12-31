package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountSuggestionsLayoutTest {
    @Test
    fun longMenuLeavesTheFieldEditableInAShortWindow() {
        checkMenu(useDefaultShape = true)
        checkMenu(useDefaultShape = false)
    }

    private fun checkMenu(useDefaultShape: Boolean) {
        val ids = (1..9).map { "202600$it" }
        var chosen: String? = null
        var focused = false
        ImageComposeScene(390, 360) {
            MaterialTheme {
                Column {
                    Spacer(Modifier.height(148.dp))
                    AccountSuggestions(
                        "", ids, true, { chosen = it }, nickname = { "Student" }, useDefaultMenuShape = useDefaultShape,
                    ) { anchor, arrow ->
                        PomTextField("", {}, anchor.onFocusChanged { focused = it.hasFocus }, trailingIcon = arrow)
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun render() {
                repeat(6) {
                    scene.render(time).close()
                    time += 100_000_000L
                }
            }
            fun tap(x: Float, y: Float, hold: Boolean = false) {
                val point = Offset(x, y)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                if (hold) render()
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                render()
            }
            render()
            tap(366f, 176f) // Open from the arrow.
            tap(366f, 176f, hold = true) // Dismissal can recompose the field before release.
            tap(48f, 236f)
            assertNull(chosen)
            tap(366f, 176f)
            tap(48f, 236f) // First suggestion just below the field.
            assertEquals(ids.first(), chosen)
            chosen = null
            tap(366f, 176f)
            tap(48f, 176f) // Move the cursor without selecting a suggestion.
            assertNull(chosen)
            assertTrue(focused)
        }
    }
}
