package com.chow.pomegranate.ui.screen.feature

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.navigationDialog
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.exam.examTimeNow
import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

private const val RoomStoreKey = "empty-rooms"

@Serializable
data object EmptyRoomsRoute : NavKey

internal sealed interface RoomOverlay : NavKey

@Serializable
internal data object RoomImportRoute : RoomOverlay

@Serializable
internal data object RoomSourceRoute : RoomOverlay

@Serializable
internal data class RoomQuery(
    val campus: Campus,
    val week: Int,
    val day: DayOfWeek,
    val start: Int,
    val end: Int,
    val onlyFree: Boolean,
    val building: String? = null,
) {
    fun atCampus(value: Campus) = if (value == campus) this else copy(campus = value, building = null)
}

@Serializable
internal data class RoomFiltersRoute(val query: RoomQuery) : RoomOverlay

internal enum class RoomPicker { Campus, Date, Week }

@Serializable
internal data class RoomPickerRoute(val picker: RoomPicker, val query: RoomQuery) : RoomOverlay

@Serializable
internal data class RoomDateRoute(val query: RoomQuery) : RoomOverlay

private data class SelectedRoomWeek(val week: Int)

@Serializable
internal data class RoomWeekRoute(val label: String, val query: RoomQuery) : RoomOverlay

internal fun EntryProviderScope<NavKey>.emptyRoomsEntries(stores: ViewModelStoreProvider) {
    entry<EmptyRoomsRoute>(clazzContentKey = { RoomStoreKey }) { EmptyRoomsScreen() }
    entry<RoomFiltersRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { RoomOverlayContent(stores, it) }
    entry<RoomDateRoute>(metadata = navigationDialog()) { RoomOverlayContent(stores, it) }
    entry<RoomPickerRoute>(metadata = RoomMenuSceneStrategy::menu) { RoomOverlayContent(stores, it) }
    entry<RoomImportRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { RoomOverlayContent(stores, it) }
    entry<RoomSourceRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { RoomOverlayContent(stores, it) }
    entry<RoomWeekRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { RoomOverlayContent(stores, it) }
}

@Composable
private fun roomOverlayModel(stores: ViewModelStoreProvider): EmptyRoomsViewModel {
    val owner = rememberViewModelStoreOwner(RoomStoreKey, stores, savedStateRegistryOwner = null)
    return koinViewModel(viewModelStoreOwner = owner)
}

@Composable
private fun RoomOverlayContent(stores: ViewModelStoreProvider, route: RoomOverlay) {
    val stack = LocalBackStack.current
    val model = roomOverlayModel(stores)
    val state by model.state.collectAsState()
    fun close() {
        if (stack.lastOrNull() == route) stack.popDestination()
    }
    when (route) {
        RoomImportRoute -> {
            val timetable = model.preview
            if (timetable == null) LaunchedEffect(route) { close() }
            else SchoolImportConfirmation(timetable, ::close) {
                model.confirmImport()
                close()
            }
            DisposableEffect(model) {
                onDispose { if (route !in stack) model.cancelImport() }
            }
        }
        RoomSourceRoute -> RoomSource(::close)
        is RoomFiltersRoute -> {
            val results = LocalResultEventBus.current
            val now = examTimeNow()
            RoomFilters(route.query, state, now.date, now.time) { query ->
                if (stack.lastOrNull() == route) {
                    results.sendResult(query)
                    close()
                }
            }
        }
        is RoomDateRoute -> {
            val results = LocalResultEventBus.current
            val now = examTimeNow()
            if (state.week == 0) {
                if (!state.loading) LaunchedEffect(route) { close() }
            } else RoomDateDialog(route.query, now.date, state.week, ::close) { changed ->
                if (stack.lastOrNull() == route) {
                    if (changed != route.query) results.sendResult(state.suggestRoomQuery(changed, now))
                    close()
                }
            }
        }
        is RoomPickerRoute -> {
            val results = LocalResultEventBus.current
            val now = examTimeNow()
            var manualWeek by rememberSaveable { mutableIntStateOf(route.query.week) }
            if (route.picker == RoomPicker.Date) {
                ResultEffect<SelectedRoomWeek> { manualWeek = it.week }
            }
            RoomPickerMenu(route, now.date, state.week, manualWeek, customDate = {
                // 月历替换快捷菜单，确认或取消均直接回到教室列表。
                if (stack.lastOrNull() == route) stack[stack.lastIndex] = RoomDateRoute(route.query)
            }, chooseWeek = {
                if (stack.lastOrNull() == route) stack.add(RoomPickerRoute(RoomPicker.Week, route.query.copy(week = manualWeek)))
            }) { changed ->
                if (stack.lastOrNull() == route) {
                    when (route.picker) {
                        RoomPicker.Week -> results.sendResult(SelectedRoomWeek(changed.week))
                        RoomPicker.Campus -> results.sendResult(changed)
                        RoomPicker.Date -> if (changed != route.query) {
                            results.sendResult(state.suggestRoomQuery(changed, now))
                        }
                    }
                    close()
                }
            }
        }
        is RoomWeekRoute -> {
            val schedule = state.schedules.find { it.room.campus == route.query.campus && it.room.label == route.label }
            if (schedule != null) RoomWeekDialog(schedule, route.query, ::close)
            else if (!state.loading) LaunchedEffect(route) { close() }
        }
    }
}
