package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.choose_saved_account
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountSuggestions(
    input: String,
    ids: List<String>,
    enabled: Boolean,
    onChoose: (String) -> Unit,
    nickname: (String) -> String? = { null },
    useDefaultMenuShape: Boolean = false,
    field: @Composable (Modifier, @Composable () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var previous by remember { mutableStateOf(input) }
    var waitForKeyboard by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime.getBottom(density)
    val room = with(density) { (LocalWindowInfo.current.containerSize.height - ime).coerceAtLeast(0).toDp() }
    val cramped = ime > 0 && room < 216.dp
    val expanded = enabled && open && ids.isNotEmpty() && !cramped && (!waitForKeyboard || ime == 0)

    // 箭头打开菜单后输入框才可能获得焦点，不能把等待焦点当成失焦。
    LaunchedEffect(focused, enabled) {
        if (!enabled || !focused) open = false
    }
    // 手动开合会取消仍在等待的输入提示，避免延迟任务重新打开菜单。
    LaunchedEffect(input, focused, enabled, open) {
        val changed = input != previous
        previous = input
        if (!enabled || !focused || !changed) return@LaunchedEffect
        if (input.isBlank()) {
            open = false
        } else if (!open) {
            delay(180)
            waitForKeyboard = false
            open = true
        }
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { show ->
        waitForKeyboard = show && cramped
        open = show
        if (waitForKeyboard) keyboard?.hide()
    }) {
        // Let typing and the arrow control expansion so tapping the field still moves the cursor.
        val anchor = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled = false)
            .onFocusChanged { focused = it.hasFocus }
        field(anchor) {
            if (ids.isNotEmpty()) {
                SuggestionArrow(expanded, enabled, stringResource(Res.string.choose_saved_account))
            }
        }
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = room * .4f),
            shape = if (useDefaultMenuShape) MenuDefaults.shape else MaterialTheme.shapes.large,
        ) {
            ids.forEach { id ->
                val name = nickname(id)
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            if (!name.isNullOrBlank()) Text(name)
                            Text(id, style = if (name.isNullOrBlank()) MaterialTheme.typography.bodyLarge
                                else MaterialTheme.typography.bodySmall)
                        }
                    },
                    trailingIcon = { if (id == input.trim()) Icon(Icons.Rounded.Check, null) },
                    onClick = {
                        open = false
                        previous = id
                        onChoose(id)
                    },
                )
            }
        }
    }
}
