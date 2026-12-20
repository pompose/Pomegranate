package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.scene.DialogSceneStrategy
import com.chow.pomegranate.Res
import com.chow.pomegranate.meter_refresh_time
import com.chow.pomegranate.meter_report_time
import com.chow.pomegranate.service.electricity.ElectricityRoom
import com.chow.pomegranate.service.electricity.MeterOptions
import com.chow.pomegranate.ui.component.PomTimeDialog
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.stringResource
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

@Serializable
internal data object ElectricityRoute : NavKey

@Serializable
internal data class MeterSettingsRoute(val room: String) : NavKey

internal sealed interface ElectricityOverlay : NavKey

@Serializable
internal data object ElectricityRoomsRoute : ElectricityOverlay

@Serializable
internal data object ElectricityInfoRoute : ElectricityOverlay

@Serializable
internal data object ElectricityAddRoomRoute : ElectricityOverlay

@Serializable
internal data class ElectricityRemoveRoomRoute(val code: String) : ElectricityOverlay

@Serializable
internal data class ElectricityRangeRoute(
    val today: LocalDate,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
) : ElectricityOverlay {
    val initialDate get() = start ?: today
}

internal fun ElectricityUiState.rangePickerRoute(): ElectricityRangeRoute =
    if (tab == ElectricityTab.Custom) ElectricityRangeRoute(today, customRange?.first, customRange?.second)
    else ElectricityRangeRoute(today)

@Serializable
internal data class MeterNotificationRoute(val settings: Boolean, val channel: Boolean = false) : ElectricityOverlay

internal data class MeterNotificationConfirmed(val settings: Boolean)

@Serializable
internal data object MeterSubscriptionsRoute : NavKey

@Serializable
internal data class MeterAccountsRoute(val room: String? = null) : ElectricityOverlay

@Serializable
internal data class MeterAccountRoute(val id: String? = null) : ElectricityOverlay

@Serializable
internal data class MeterRemoveAccountRoute(val id: String) : ElectricityOverlay

@Serializable
internal data class MeterMailRoute(val room: String) : ElectricityOverlay

@Serializable
internal data class MeterConfirmMailRoute(val room: String) : ElectricityOverlay

internal data class MeterMailChange(val options: MeterOptions, val confirmed: Boolean = false)

@Serializable
internal data class MeterLimitRoute(val threshold: String) : ElectricityOverlay

@Serializable
internal data class MeterTimeRoute(
    val time: LocalTime,
    val recipientId: String? = null,
    val refresh: Boolean = false,
) : ElectricityOverlay

internal data class RecipientTimeSelection(val id: String, val time: LocalTime)
internal data class MeterTimeSelection(val time: LocalTime, val refresh: Boolean)
internal data class RoomAdded(val room: ElectricityRoom)
internal data class RoomRemoved(val code: String)
internal data class MeterLimitSelection(val threshold: String)
internal data class ElectricityRangeSelection(val start: LocalDate, val end: LocalDate)

private fun meterSettingsKey(room: String) = "electricity-settings:$room"

// 账号选择和收件人设置共享当前宿舍的草稿。路由里只传房号。
@Composable
private fun meterSettingsModel(room: String, stores: ViewModelStoreProvider): MeterSettingsViewModel {
    val owner = rememberViewModelStoreOwner(meterSettingsKey(room), stores, savedStateRegistryOwner = null)
    return koinViewModel(viewModelStoreOwner = owner)
}

internal fun EntryProviderScope<NavKey>.electricityEntry(stores: ViewModelStoreProvider) {
    val sheet = BottomSheetSceneStrategy.bottomSheet(maxWidth = 560.dp)
    entry<ElectricityRoute> { ElectricityAccess { ElectricityScreen() } }
    entry<MeterSubscriptionsRoute> { MeterSubscriptionsScreen() }
    entry<MeterAccountsRoute>(metadata = sheet) { route ->
        if (route.room == null) MeterAccountsSheet(route)
        else MeterAccountsSheet(route, meterSettingsModel(route.room, stores))
    }
    entry<MeterAccountRoute>(metadata = sheet) { MeterAccountEditor(it) }
    entry<MeterRemoveAccountRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { MeterRemoveAccountDialog(it) }
    entry<MeterSettingsRoute>(clazzContentKey = { meterSettingsKey(it.room) }) { MeterSettingsScreen(it.room) }
    entry<ElectricityRoomsRoute>(metadata = sheet) { ElectricityRoomsSheet() }
    entry<ElectricityInfoRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        val stack = LocalBackStack.current
        ElectricityInfoDialog { if (stack.lastOrNull() == ElectricityInfoRoute) stack.popDestination() }
    }
    entry<ElectricityAddRoomRoute>(metadata = sheet) {
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        ElectricityAddRoomSheet { room ->
            if (stack.lastOrNull() == ElectricityAddRoomRoute) {
                results.sendResult(RoomAdded(room))
                stack.popDestination()
            }
        }
    }
    entry<ElectricityRemoveRoomRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        RemoveRoomDialog(route.code, onDismiss = {
            if (stack.lastOrNull() == route) stack.popDestination()
        }) {
            if (stack.lastOrNull() == route) {
                results.sendResult(RoomRemoved(route.code))
                stack.popDestination()
            }
        }
    }
    entry<ElectricityRangeRoute>(
        metadata = DialogSceneStrategy.dialog(DialogProperties(usePlatformDefaultWidth = false))
    ) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        ElectricityRangeDialog(route, onDismiss = {
            if (stack.lastOrNull() == route) stack.popDestination()
        }) { start, end ->
            if (stack.lastOrNull() == route) {
                results.sendResult(ElectricityRangeSelection(start, end))
                stack.popDestination()
            }
        }
    }
    entry<MeterTimeRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        PomTimeDialog(
            title = stringResource(if (route.refresh) Res.string.meter_refresh_time else Res.string.meter_report_time),
            value = route.time,
            close = { if (stack.lastOrNull() == route) stack.popDestination() },
        ) { value ->
            if (stack.lastOrNull() == route) {
                if (route.recipientId == null) results.sendResult(MeterTimeSelection(value, route.refresh))
                else results.sendResult(RecipientTimeSelection(route.recipientId, value))
                stack.popDestination()
            }
        }
    }
    entry<MeterLimitRoute>(metadata = sheet) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        MeterLimitSheet(route.threshold) { threshold ->
            if (stack.lastOrNull() == route) {
                results.sendResult(MeterLimitSelection(threshold))
                stack.popDestination()
            }
        }
    }
    entry<MeterNotificationRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        MeterNotificationDialog(route, onDismiss = {
            if (stack.lastOrNull() == route) stack.popDestination()
        }) {
            if (stack.lastOrNull() == route) {
                results.sendResult(MeterNotificationConfirmed(route.settings))
                stack.popDestination()
            }
        }
    }
    entry<MeterConfirmMailRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        val model = meterSettingsModel(route.room, stores)
        val options = model.confirmation
        fun close() {
            if (stack.lastOrNull() == route) stack.popDestination()
            model.confirmation = null
        }
        if (options == null) {
            LaunchedEffect(route) { close() }
        } else MeterConfirmMailDialog(options, ::close) {
            if (stack.lastOrNull() == route) {
                close()
                results.sendResult(MeterMailChange(options, confirmed = true))
            }
        }
    }
    entry<MeterMailRoute>(metadata = sheet) { route ->
        val results = LocalResultEventBus.current
        val stack = LocalBackStack.current
        val model = meterSettingsModel(route.room, stores)
        val settings = model.settings
        val account = model.config?.account(settings?.accountId)
        if (settings != null && account != null) MeterMailSheet(settings, account.sender) { updated ->
            if (stack.lastOrNull() == route) {
                stack.popDestination()
                results.sendResult(MeterMailChange(updated))
            }
        }
    }
}
