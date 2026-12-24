package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.description
import com.chow.pomegranate.electricity_add_room
import com.chow.pomegranate.electricity_building
import com.chow.pomegranate.electricity_building_custom
import com.chow.pomegranate.electricity_building_example
import com.chow.pomegranate.electricity_building_label
import com.chow.pomegranate.electricity_building_number
import com.chow.pomegranate.electricity_building_placeholder
import com.chow.pomegranate.electricity_building_required
import com.chow.pomegranate.electricity_custom_end
import com.chow.pomegranate.electricity_custom_no_dates
import com.chow.pomegranate.electricity_custom_range
import com.chow.pomegranate.electricity_custom_title
import com.chow.pomegranate.electricity_data_hint
import com.chow.pomegranate.electricity_query_action
import com.chow.pomegranate.electricity_room
import com.chow.pomegranate.electricity_room_code
import com.chow.pomegranate.electricity_room_hint
import com.chow.pomegranate.electricity_room_invalid
import com.chow.pomegranate.electricity_room_placeholder
import com.chow.pomegranate.got_it
import com.chow.pomegranate.meter_schedule
import com.chow.pomegranate.save
import com.chow.pomegranate.service.electricity.ELECTRICITY_BUILDINGS
import com.chow.pomegranate.service.electricity.ELECTRICITY_MIN_DATE
import com.chow.pomegranate.service.electricity.ElectricityBuilding
import com.chow.pomegranate.service.electricity.ElectricityRoom
import com.chow.pomegranate.service.electricity.electricityBuildingFor
import com.chow.pomegranate.service.electricity.electricityRoomFor
import com.chow.pomegranate.ui.component.PomTextField
import com.chow.pomegranate.ui.component.sheetInset
import com.chow.pomegranate.ui.screen.main.timetable.CompactCalendarDialog
import com.chow.pomegranate.ui.screen.main.timetable.utcDate
import com.chow.pomegranate.ui.screen.main.timetable.utcMillis
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ElectricityEditor(title: String, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().imePadding()) {
        val inset = maxWidth.sheetInset()
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = inset).padding(bottom = inset),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun ElectricityInfoDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.description)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.electricity_data_hint))
                Text(stringResource(Res.string.meter_schedule))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.got_it)) } },
    )
}

@Composable
internal fun ElectricityAddRoomSheet(onConfirm: (ElectricityRoom) -> Unit) {
    val focus = LocalFocusManager.current
    var number by rememberSaveable { mutableStateOf("") }
    var custom by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    val building = electricityBuildingFor(number)
    val room = electricityRoomFor(building, input)
    val missingBuilding = input.length == 3 && building == null
    val invalid = room == null && input.length >= 3 && input.length != 4
    fun confirm() {
        if (room == null) return
        focus.clearFocus()
        onConfirm(room)
    }
    ElectricityEditor(stringResource(Res.string.electricity_add_room)) {
        BuildingSelector(building, custom) {
            custom = it == null
            number = it?.displayNumber.orEmpty()
            if (input.length == 5) input = input.takeLast(3)
        }
        if (custom) {
            PomTextField(
                number,
                {
                    number = it
                    if (input.length == 5) input = input.takeLast(3)
                },
                Modifier.fillMaxWidth(),
                inputTransformation = InputTransformation.byValue { _, text -> text.filter(Char::isDigit).take(2) },
                label = stringResource(Res.string.electricity_building_number),
                placeholder = stringResource(Res.string.electricity_building_example),
                isError = number.isNotEmpty() && building == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            )
        }
        PomTextField(
            value = input,
            onValueChange = {
                input = it
                if (input.length == 5) {
                    number = input.take(2)
                    custom = electricityBuildingFor(number)?.id.isNullOrBlank()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            inputTransformation = InputTransformation.byValue { _, text -> text.filter(Char::isDigit).take(5) },
            label = stringResource(Res.string.electricity_room),
            placeholder = stringResource(Res.string.electricity_room_placeholder),
            supportingText = when {
                missingBuilding -> stringResource(Res.string.electricity_building_required)
                invalid -> stringResource(Res.string.electricity_room_invalid)
                room != null -> stringResource(
                    Res.string.electricity_room_code, room.code, room.building.displayNumber, room.roomNumber,
                )
                else -> stringResource(Res.string.electricity_room_hint)
            },
            isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            onKeyboardAction = { confirm() },
        )
        Button(onClick = ::confirm, modifier = Modifier.fillMaxWidth(), enabled = room != null) {
            Text(stringResource(Res.string.save))
        }
    }
}

@Composable
private fun BuildingSelector(
    selected: ElectricityBuilding?,
    custom: Boolean,
    onSelect: (ElectricityBuilding?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(Res.string.electricity_building),
            modifier = Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Rounded.Apartment, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (custom) stringResource(Res.string.electricity_building_custom)
                    else selected?.let { stringResource(Res.string.electricity_building_label, it.displayNumber) }
                        ?: stringResource(Res.string.electricity_building_placeholder),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Start,
                )
                Icon(Icons.Rounded.ExpandMore, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 360.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.electricity_building_custom)) },
                    onClick = {
                        expanded = false
                        onSelect(null)
                     },
                    trailingIcon = if (custom) ({ Icon(Icons.Rounded.Check, null) }) else null,
                )
                ELECTRICITY_BUILDINGS.forEach { building ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    Res.string.electricity_building_label,
                                    building.displayNumber,
                                )
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(building)
                        },
                        trailingIcon = if (!custom && building.id == selected?.id) ({
                            Icon(Icons.Rounded.Check, contentDescription = null)
                        }) else null,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ElectricityRangeDialog(
    route: ElectricityRangeRoute,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, LocalDate) -> Unit,
) {
    var startMillis by rememberSaveable { mutableStateOf(route.start?.utcMillis()) }
    var endMillis by rememberSaveable { mutableStateOf(route.end?.utcMillis()) }
    val start = startMillis?.let(::utcDate)
    val end = endMillis?.let(::utcDate)
    val selection = when {
        start == null -> stringResource(Res.string.electricity_custom_no_dates)
        end == null -> stringResource(Res.string.electricity_custom_end, start.toString())
        else -> stringResource(Res.string.electricity_custom_title, start.toString(), end.toString())
    }
    CompactCalendarDialog(
        initial = route.initialDate,
        first = ELECTRICITY_MIN_DATE,
        last = route.today,
        start = start,
        end = end,
        title = stringResource(Res.string.electricity_custom_range),
        selection = selection,
        confirmLabel = stringResource(Res.string.electricity_query_action),
        onSelect = { date ->
            if (start == null || end != null || date < start) {
                startMillis = date.utcMillis()
                endMillis = null
            } else endMillis = date.utcMillis()
        },
        onCancel = onDismiss,
        onConfirm = { if (start != null) onConfirm(start, end ?: start) },
    )
}
