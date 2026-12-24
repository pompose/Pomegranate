package com.chow.pomegranate.ui.component

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextFieldBindingTest {
    @Test
    fun typingAndClearingBeforeRecompositionBothReachTheCaller() {
        val changes = mutableListOf<String>()
        val binding = TextFieldBinding()
        val state = TextFieldState { binding.changed(it) { value -> changes.add(value) } }
        state.setTextAndPlaceCursorAtEnd("课程")
        state.clearText()
        assertEquals(listOf("课程", ""), changes)
    }

    @Test
    fun externalChangesDoNotEchoOrResetAnUnchangedSelection() {
        val changes = mutableListOf<String>()
        val binding = TextFieldBinding()
        val state = TextFieldState("课程备注", TextRange(1, 3)) {
            binding.changed(it) { value -> changes.add(value) }
        }
        binding.sync(state, "课程备注")
        assertEquals(TextRange(1, 3), state.selection)
        binding.sync(state, "第一行\n第二行")
        assertEquals("第一行\n第二行", state.text.toString())
        assertEquals(TextRange(state.text.length), state.selection)
        binding.sync(state, "")
        assertTrue(changes.isEmpty())
        state.setTextAndPlaceCursorAtEnd("新")
        assertEquals(listOf("新"), changes)
    }
}
