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
        val ids = (1..9).map { "202600$it" }
        var chosen: String? = null
        var focused = false
        ImageComposeScene(390, 360) {
            MaterialTheme {
                Column {
                    Spacer(Modifier.height(148.dp))
                    AccountSuggestions("", ids, true, { chosen = it }, nickname = { "Student" }) { anchor, arrow ->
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
            fun tap(x: Float, y: Float) {
                val point = Offset(x, y)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                render()
            }
            render()
            tap(366f, 176f) // Open from the arrow.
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
