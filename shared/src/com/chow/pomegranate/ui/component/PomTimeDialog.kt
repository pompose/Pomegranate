package com.chow.pomegranate.ui.component

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.chow.pomegranate.Res
import com.chow.pomegranate.cancel
import com.chow.pomegranate.confirm
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PomTimeDialog(
    title: String,
    value: LocalTime,
    close: () -> Unit,
    confirm: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(value.hour, value.minute, is24Hour = true)
    var dial by rememberSaveable { mutableStateOf(false) }
    TimePickerDialog(
        onDismissRequest = close,
        title = {
            Text(title, style = MaterialTheme.typography.labelLarge)
        },
        modeToggleButton = {
            TimePickerDialogDefaults.DisplayModeToggle(
                onDisplayModeChange = { dial = !dial },
                displayMode = if (dial) TimePickerDisplayMode.Picker else TimePickerDisplayMode.Input,
            )
        },
        confirmButton = {
            TextButton(onClick = { confirm(LocalTime(state.hour, state.minute)) }) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.cancel)) } },
    ) {
        if (dial) TimePicker(state) else TimeInput(state)
    }
}
