package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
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
        val query = RoomQuery(Campus.Foshan, 12, DayOfWeek.WEDNESDAY, 5, 8, false)
        val stores = ViewModelStoreProvider(parentStore = null)
        val provider = entryProvider<NavKey> { emptyRoomsEntries(stores) }
        val scope = SceneStrategyScope<NavKey>()
        for (route in listOf(RoomSourceRoute, RoomImportRoute, RoomFiltersRoute(query), RoomWeekRoute("励学楼409", query))) {
            val stack = listOf(EmptyRoomsRoute, route).mapTo(mutableListOf()) {
                json.decodeFromString(serializer, json.encodeToString(serializer, it))
            }
            assertEquals(route, stack.last())
            val entries = stack.map(provider)
            val scene = if (route is RoomFiltersRoute) {
                with(BottomSheetSceneStrategy<NavKey>()) { scope.calculateScene(entries) }
            } else {
                with(AlertDialogSceneStrategy<NavKey>()) { scope.calculateScene(entries) }
            }
            assertIs<OverlayScene<NavKey>>(scene)
            assertEquals(listOf(entries.first()), scene.overlaidEntries)
            assertEquals(entries.last(), scene.entries.single())
            assertTrue(stack.popDestination())
            assertEquals(EmptyRoomsRoute, stack.single())
        }
    }
}
