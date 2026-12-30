package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EmptyRoomsNavigationTest {
    @Test
    fun restoredOverlaysKeepTheRoomListUnderneath() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val query = RoomQuery(Campus.Foshan, 12, DayOfWeek.WEDNESDAY, 5, 8, false, building = "厚德楼")
        val stores = ViewModelStoreProvider(parentStore = null)
        val provider = entryProvider<NavKey> { emptyRoomsEntries(stores) }
        val scope = SceneStrategyScope<NavKey>()
        val filters = RoomFiltersRoute(query)
        val date = RoomPickerRoute(RoomPicker.Date, query)
        val routes = listOf(RoomSourceRoute, RoomImportRoute, filters, RoomDateRoute(query), RoomWeekRoute("励学楼409", query)) +
            RoomPicker.entries.map { RoomPickerRoute(it, query) }
        for (route in routes) {
            val nested = route is RoomPickerRoute && route.picker == RoomPicker.Week
            val original = if (nested) listOf(EmptyRoomsRoute, date, route) else listOf(EmptyRoomsRoute, route)
            val stack = original.mapTo(mutableListOf()) {
                json.decodeFromString(serializer, json.encodeToString(serializer, it))
            }
            assertEquals(route, stack.last())
            val entries = stack.map(provider)
            val scene = when (route) {
                is RoomFiltersRoute -> with(BottomSheetSceneStrategy<NavKey>()) { scope.calculateScene(entries) }
                is RoomDateRoute -> with(DialogSceneStrategy<NavKey>()) { scope.calculateScene(entries) }
                is RoomPickerRoute -> with(RoomMenuSceneStrategy) { scope.calculateScene(entries) }
                else -> with(AlertDialogSceneStrategy<NavKey>()) { scope.calculateScene(entries) }
            }
            assertIs<OverlayScene<NavKey>>(scene)
            assertEquals(entries.dropLast(1), scene.overlaidEntries)
            assertEquals(entries.last(), scene.entries.single())
            assertTrue(stack.popDestination())
            if (nested) {
                assertEquals(date, stack.last())
                assertTrue(stack.popDestination())
            }
            assertEquals(EmptyRoomsRoute, stack.single())
        }
    }
}
