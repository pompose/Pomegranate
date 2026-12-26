package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.electricity_add_room
import com.chow.pomegranate.electricity_rooms_empty
import com.chow.pomegranate.meter_accounts
import com.chow.pomegranate.meter_alerts
import com.chow.pomegranate.meter_both
import com.chow.pomegranate.meter_mail
import com.chow.pomegranate.meter_subscriptions
import com.chow.pomegranate.meter_system
import com.chow.pomegranate.meter_unsubscribed
import com.chow.pomegranate.save_failed
import com.chow.pomegranate.service.electricity.electricityRoomFor
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun MeterSubscriptionsScreen(
    model: MeterSettingsViewModel = koinViewModel(),
    rooms: ElectricityRoomsViewModel = koinViewModel(),
) {
    val stack = LocalBackStack.current
    val config = model.config ?: return LoadingContent()
    val saved = rooms.rooms ?: return LoadingContent()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val failed = stringResource(Res.string.save_failed)
    // 从查询列表移除宿舍后，仍然可以在这里修改或关闭订阅。
    val subscriptions = config.subscriptions
    val allRooms = remember(saved, subscriptions) {
        (saved + subscriptions.keys.mapNotNull { electricityRoomFor(null, it) }).distinctBy { it.code }
    }

    ResultEffect<RoomAdded> { added ->
        rooms.add(added.room) { success ->
            if (!success) scope.launch { snackbar.showSnackbar(failed) }
        }
    }
    Scaffold(
        topBar = {
            PomTopAppBar(
                title = { Text(stringResource(Res.string.meter_alerts)) },
                navigationIcon = { BackIconButton(onClick = { stack.popDestination() }) },
                actions = {
                    ElectricityInfoButton()
                    ElectricityMoreButton(model.demo)
                },
            )
        },
        floatingActionButton = { BackToTopButton(listState) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding.withoutBottom()), contentAlignment = Alignment.TopCenter) {
            AnimatedLazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 16.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                model.feedback?.let { item("error") { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
                item("accounts") {
                    PomSettingRow(stringResource(Res.string.meter_accounts), Icons.Rounded.AccountCircle, 0) {
                        stack.add(MeterAccountsRoute())
                    }
                }
                item("rooms") { SettingsHeading(Res.string.meter_subscriptions) }
                if (allRooms.isEmpty()) item("empty") {
                    EmptyMessage(stringResource(Res.string.electricity_rooms_empty), icon = null)
                }
                itemsIndexed(allRooms, key = { _, room -> room.code }) { index, room ->
                    val options = subscriptions[room.code]
                    val status = when {
                        options == null -> Res.string.meter_unsubscribed
                        options.email && options.system -> Res.string.meter_both
                        options.email -> Res.string.meter_mail
                        else -> Res.string.meter_system
                    }
                    PomSettingValueRow(room.label(), Icons.Rounded.Apartment, (index + 1) % 4, stringResource(status)) {
                        if (!rooms.busy) stack.add(MeterSettingsRoute(room.code))
                    }
                }
                item("add") {
                    FilledTonalButton(
                        onClick = { stack.add(ElectricityAddRoomRoute) }, enabled = !rooms.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.electricity_add_room))
                    }
                }
            }
        }
    }
}
