package com.chow.pomegranate.ui.screen.feature

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CourseGroupNavigationTest {
    private val json = Json { serializersModule = savedStateConfiguration.serializersModule }
    private val serializer = PolymorphicSerializer(NavKey::class)
    private val provider = entryProvider<NavKey> { academicFeatureEntries() }
    private val scope = SceneStrategyScope<NavKey>()

    private fun restore(vararg routes: NavKey) = routes.mapTo(mutableListOf()) {
        json.decodeFromString(serializer, json.encodeToString(serializer, it))
    }

    @Test
    fun directPickerReturnsToFavoritesWithoutOpeningTheEditor() {
        val picker = CourseGroupPickerRoute("term", "sports")
        val stack = restore(CourseSelectionRoute, picker)
        val entries = stack.map(provider)
        val sheet = with(BottomSheetSceneStrategy<NavKey>()) {
            assertIs<OverlayScene<NavKey>>(scope.calculateScene(entries))
        }
        assertEquals(listOf(entries.first()), sheet.previousEntries)
        assertTrue(stack.popDestination())
        assertEquals(listOf<NavKey>(CourseSelectionRoute), stack)
    }

    @Test
    fun pickerReplacesOnlyTheVisibleSheetAndBackReturnsToTheSameEditor() {
        val editor = CourseRequestOrderRoute("term", "sports")
        val picker = CourseGroupPickerRoute("term", "sports")
        val stack = restore(CourseSelectionRoute, editor, picker)
        assertEquals(picker, stack.last())
        val entries = stack.map(provider)
        with(BottomSheetSceneStrategy<NavKey>()) {
            val page = assertIs<OverlayScene<NavKey>>(scope.calculateScene(entries))
            assertEquals(listOf(entries.first()), page.overlaidEntries)
            assertEquals(entries.dropLast(1), page.previousEntries)
            assertEquals(entries.last(), page.entries.single())
            assertTrue(stack.popDestination())
            assertEquals(editor, stack.last())
            val sheet = assertIs<OverlayScene<NavKey>>(scope.calculateScene(page.previousEntries))
            assertEquals(listOf(entries.first()), sheet.overlaidEntries)
            assertEquals(entries[1], sheet.entries.single())
            assertEquals(true, entries[1].metadata[BottomSheetSceneStrategy.ScrollBottomInset])
        }
    }

    @Test
    fun removingSectionsReturnsToTheSavedGroup() {
        val editor = CourseRequestOrderRoute("term", "sports")
        val dialog = CourseGroupExcludeRoute(editor, listOf("c", "a"))
        val stack = restore(CourseSelectionRoute, editor, dialog)
        assertEquals(dialog, stack.last())
        val entries = stack.map(provider)
        val overlay = with(AlertDialogSceneStrategy<NavKey>()) {
            assertIs<OverlayScene<NavKey>>(scope.calculateScene(entries))
        }
        assertEquals(entries.dropLast(1), overlay.overlaidEntries)
        assertTrue(stack.popDestination())
        assertEquals(editor, stack.last())
    }

    @Test
    fun cancellingRemovalKeepsTheEditorOpen() {
        val editor = CourseRequestOrderRoute("term", "sports")
        val confirmation = CourseGroupRemoveRoute("term", "sports")
        val stack = restore(CourseSelectionRoute, editor, confirmation)
        assertEquals(confirmation, stack.last())
        val entries = stack.map(provider)
        val dialog = with(AlertDialogSceneStrategy<NavKey>()) {
            assertIs<OverlayScene<NavKey>>(scope.calculateScene(entries))
        }
        assertEquals(entries.dropLast(1), dialog.overlaidEntries)
        assertEquals(entries.last(), dialog.entries.single())
        assertTrue(stack.popDestination())
        assertEquals(editor, stack.last())
    }
}
