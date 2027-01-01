package com.chow.pomegranate.ui.screen.exam

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.Res
import com.chow.pomegranate.exam_list_search
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.component.AnimatedStudySearch
import com.chow.pomegranate.ui.screen.campusmap.loadCampusMaps
import kotlinx.coroutines.runBlocking
import java.awt.event.KeyEvent as AwtKeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExamSuggestionsLayoutTest {
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test
    fun examSearchAcceptsTypingAfterOpeningAndReversingTheExit() {
        val visible = mutableStateOf(false)
        val query = mutableStateOf("")
        ImageComposeScene(390, 240) {
            MaterialTheme {
                Column {
                    AnimatedStudySearch(visible.value, query.value, { query.value = it }, true, Res.string.exam_list_search)
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = repeat(count) {
                time += 16_000_000L
                scene.render(time).close()
            }
            fun type(c: Char) {
                val event = AwtKeyEvent(java.awt.Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, c)
                scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, c.code, nativeEvent = event))
                frames(3)
            }
            frames(2)
            visible.value = true
            frames(30)
            type('7')
            assertEquals("7", query.value)
            visible.value = false
            frames(4)
            visible.value = true
            frames(30)
            type('8')
            assertEquals("78", query.value)
        }
    }

    @Test
    fun coursePickerOpensBelowTheFieldWithoutInterceptingCursorTaps() {
        val choices = (1..9).map { ExamCourseChoice("Course $it", "Course $it", null) }
        checkSuggestions(top = 110, openX = 366f, firstY = 224f, hasArrow = true, expected = choices.first().original) { choose ->
            ExamCourseInput(choices, true, "Course", true, {}, choose)
        }
    }

    @Test
    fun roomSuggestionsOpenAboveTheFieldWithoutInterceptingCursorTaps() {
        val rooms = runBlocking { loadCampusMaps() }.examRooms("楼", Campus.Foshan)
        checkSuggestions(top = 180, openX = 48f, firstY = 80f, expected = rooms.first().examRoom) { choose ->
            ExamRoomInput(rememberTextFieldState("楼"), Campus.Foshan, rooms, true) { choose(it.examRoom) }
        }
    }

    private fun checkSuggestions(
        top: Int,
        openX: Float,
        firstY: Float,
        expected: String,
        hasArrow: Boolean = false,
        field: @Composable ((String) -> Unit) -> Unit,
    ) {
        val fieldY = top + 52f
        val targets = if (hasArrow) listOf(fieldY, firstY, null) else listOf(fieldY, firstY)
        for (targetY in targets) {
            var chosen: String? = null
            ImageComposeScene(390, 360) {
                MaterialTheme {
                    Column {
                        Spacer(Modifier.height(top.dp))
                        field { chosen = it }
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
                tap(openX, fieldY)
                if (targetY == null) tap(openX, fieldY)
                tap(48f, targetY ?: firstY)
                if (targetY == firstY) assertEquals(expected, chosen) else assertNull(chosen)
            }
        }
    }
}
