package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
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
    field: @Composable (Modifier, @Composable () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var previous by remember { mutableStateOf(input) }
    var waitForKeyboard by remember { mutableStateOf(false) }
    var fieldWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime.getBottom(density)
    val room = with(density) { (LocalWindowInfo.current.containerSize.height - ime).coerceAtLeast(0).toDp() }
    val cramped = ime > 0 && room < 216.dp
    val expanded = enabled && open && ids.isNotEmpty() && !cramped && (!waitForKeyboard || ime == 0)

    // Focus and programmatic selection never open the list. Filter an open popup in place.
    LaunchedEffect(input, focused, enabled) {
        val changed = input != previous
        previous = input
        if (!enabled || !focused || input.isBlank()) {
            open = false
        } else if (changed && !open) {
            delay(180)
            waitForKeyboard = false
            open = true
        }
    }
    Box {
        field(Modifier.onSizeChanged { fieldWidth = it.width }.onFocusChanged { focused = it.hasFocus }) {
            if (ids.isNotEmpty()) {
                IconButton(onClick = {
                    waitForKeyboard = cramped
                    open = !expanded
                    if (cramped) keyboard?.hide()
                }, enabled = enabled) {
                    DropdownArrow(expanded, stringResource(Res.string.choose_saved_account))
                }
            }
        }
        val position = if (ime > 0) MenuAnchorPosition.Above else MenuAnchorPosition.Below
        DropdownMenuPopup(
            expanded = expanded,
            onDismissRequest = { open = false },
            popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(position),
            properties = PopupProperties(focusable = false),
        ) {
            Surface(
                Modifier.width(with(density) { fieldWidth.toDp() }).heightIn(max = minOf(204.dp, room * .4f)),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 4.dp,
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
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
    }
}
