package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.campus_card_select_room
import com.chow.pomegranate.cancel
import com.chow.pomegranate.delete
import com.chow.pomegranate.electricity_add_room
import com.chow.pomegranate.electricity_remove_named_room
import com.chow.pomegranate.electricity_remove_room
import com.chow.pomegranate.electricity_remove_room_message
import com.chow.pomegranate.electricity_room_label
import com.chow.pomegranate.electricity_rooms_empty
import com.chow.pomegranate.save_failed
import com.chow.pomegranate.service.electricity.ElectricityRoom
import com.chow.pomegranate.service.electricity.electricityRoomFor
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun ElectricityRoomsSheet(
    model: ElectricityRoomsViewModel = koinViewModel(),
) {
    val stack = LocalBackStack.current
    val busy = model.busy
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val failed = stringResource(Res.string.save_failed)

    fun showError() {
        scope.launch { snackbar.showSnackbar(failed) }
    }

    fun select(room: ElectricityRoom) {
        model.select(room) { saved ->
            if (!saved) showError()
            else if (stack.lastOrNull() == ElectricityRoomsRoute) stack.popDestination()
        }
    }

    ResultEffect<RoomAdded> { added ->
        model.add(added.room) { if (!it) showError() }
    }
    ResultEffect<RoomRemoved> { removed ->
        model.remove(removed.code) { if (!it) showError() }
    }

    Box(Modifier.fillMaxWidth()) {
        RoomPicker(
            rooms = model.rooms,
            selectedRoom = model.rooms?.firstOrNull()?.code,
            busy = busy,
            onSelect = ::select,
            onRemove = { stack.add(ElectricityRemoveRoomRoute(it.code)) },
            onAdd = { stack.add(ElectricityAddRoomRoute) },
        )
        AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
internal fun RoomPicker(
    rooms: List<ElectricityRoom>?,
    selectedRoom: String?,
    busy: Boolean,
    onSelect: (ElectricityRoom) -> Unit,
    onRemove: (ElectricityRoom) -> Unit,
    onAdd: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 640.dp)) {
        val inset = maxWidth.sheetInset()
        AnimatedLazyColumn(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            contentPadding = PaddingValues(start = inset, end = inset, bottom = inset),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("title") {
                Text(
                    stringResource(Res.string.campus_card_select_room),
                    modifier = Modifier.padding(bottom = 8.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (rooms == null) {
                item("loading") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        PomLoadingIndicator(size = 24.dp)
                    }
                }
                return@AnimatedLazyColumn
            }
            items(rooms, key = { it.code }) { room ->
                val active = room.code == selectedRoom
                val colors = MaterialTheme.colorScheme
                val label = room.label()
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (active) colors.secondaryContainer else colors.surface,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f)
                                .selectable(active, enabled = !busy, role = Role.RadioButton) { onSelect(room) }
                                .heightIn(min = 56.dp).padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (active) Icons.Rounded.Check else Icons.Rounded.Apartment, null)
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                        IconButton(onClick = { onRemove(room) }, enabled = !busy) {
                            Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.electricity_remove_named_room, label))
                        }
                    }
                }
            }
            if (rooms.isEmpty()) item("empty") {
                Text(
                    stringResource(Res.string.electricity_rooms_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item("add") {
                FilledTonalButton(
                    onClick = onAdd, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.electricity_add_room))
                }
            }
        }
    }
}

@Composable
internal fun ElectricityRoom.label(): String =
    stringResource(Res.string.electricity_room_label, building.displayNumber, roomNumber)

@Composable
internal fun RemoveRoomDialog(code: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val label = electricityRoomFor(null, code)?.label() ?: code
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.electricity_remove_room)) },
        text = { Text(stringResource(Res.string.electricity_remove_room_message, label)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
