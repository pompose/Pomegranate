package com.chow.pomegranate.ui.screen.feature

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

private const val RoomStoreKey = "empty-rooms"

@Serializable
data object EmptyRoomsRoute : NavKey

internal sealed interface RoomOverlay : NavKey
internal sealed interface RoomDialogRoute : RoomOverlay

@Serializable
internal data object RoomImportRoute : RoomDialogRoute

@Serializable
internal data object RoomSourceRoute : RoomDialogRoute

@Serializable
internal data class RoomQuery(
    val campus: Campus,
    val week: Int,
    val day: DayOfWeek,
    val start: Int,
    val end: Int,
    val onlyFree: Boolean,
)

@Serializable
internal data class RoomFiltersRoute(val query: RoomQuery) : RoomOverlay

@Serializable
internal data class RoomWeekRoute(val label: String, val query: RoomQuery) : RoomDialogRoute

internal fun EntryProviderScope<NavKey>.emptyRoomsEntries(stores: ViewModelStoreProvider) {
    entry<EmptyRoomsRoute>(clazzContentKey = { RoomStoreKey }) { EmptyRoomsScreen() }
    entry<RoomFiltersRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        RoomFilters(route.query) { query ->
            if (stack.lastOrNull() == route) {
                results.sendResult(query)
                stack.popDestination()
            }
        }
    }
    entry<RoomImportRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { RoomDialog(stores, it) }
    entry<RoomSourceRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { RoomDialog(stores, it) }
    entry<RoomWeekRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { RoomDialog(stores, it) }
}

@Composable
private fun RoomDialog(stores: ViewModelStoreProvider, route: RoomDialogRoute) {
    val stack = LocalBackStack.current
    val owner = rememberViewModelStoreOwner(RoomStoreKey, stores, savedStateRegistryOwner = null)
    val model = koinViewModel<EmptyRoomsViewModel>(viewModelStoreOwner = owner)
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
        RoomSourceRoute -> RoomSource(state, ::close)
        is RoomWeekRoute -> {
            val schedule = state.schedules.find { it.room.campus == route.query.campus && it.room.label == route.label }
            if (schedule != null) RoomWeekDialog(schedule, route.query, ::close)
            else if (!state.loading) LaunchedEffect(route) { close() }
        }
    }
}
