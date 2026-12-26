package com.chow.pomegranate.ui.screen.transcript

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.DialogListDetailSceneStrategy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TranscriptDetailNavigationTest {
    @Test
    fun gpaPageRestoresAllSemestersAndTheSelectedTerm() = runTest {
        val grades = MockAcademicAffairs(0, 0).enrollment.getCourseTranscript().items
        val groups = grades.courseGradeGroups()
        val terms = grades.map { it.semester }.distinct().sortedDescending().map { it.toString() }
        val route = groups.gpaRoute(groups.estimateGpa(), terms.last())
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val restored = json.decodeFromString(serializer, json.encodeToString(serializer, route)) as TranscriptGpaRoute

        assertEquals(route, restored)
        assertEquals(terms, restored.semesters.keys.toList())
        assertEquals(terms.last(), restored.selectedSemester)
        assertEquals(groups.estimateGpa(), restored.cumulative)
        terms.forEach { assertEquals(groups.estimateGpa(it), restored.semesters[it]) }
        val provider = entryProvider<NavKey> { transcriptEntry() }
        assertTrue(provider(restored).metadata.isEmpty())
    }

    @Test
    fun restoredGpaRulesDialogKeepsTheGpaPageUnderneath() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val encoded = json.encodeToString(serializer, TranscriptGpaRulesRoute)
        val restored = json.decodeFromString(serializer, encoded)
        assertEquals(TranscriptGpaRulesRoute, restored)

        val provider = entryProvider<NavKey> { transcriptEntry() }
        val gpa = TranscriptGpa(3.5, 3.0, 1, 0)
        val page = provider(TranscriptGpaRoute(gpa, mapOf("2026-2027-1" to gpa), "2026-2027-1"))
        val dialog = provider(restored)
        val scope = SceneStrategyScope<NavKey>()
        val scene = with(AlertDialogSceneStrategy<NavKey>()) { scope.calculateScene(listOf(page, dialog)) }
        assertTrue(scene is OverlayScene<*>)
        assertEquals(listOf(dialog), scene.entries)
        assertEquals(listOf(page), scene.previousEntries)
    }

    @Test
    fun onlyCourseGradeDetailsUseTheAdaptiveBottomSheet() {
        val provider = entryProvider<NavKey> { transcriptDetailEntries() }
        val course = TranscriptDetailRoute(StudyDetailRoute("grade:1", "数据结构"), "93")
        val level = TranscriptDetailRoute(StudyDetailRoute("level:1", "大学英语四级"), "568")

        val courseMetadata = provider(course).metadata
        val levelMetadata = provider(level).metadata
        assertTrue(
            BottomSheetSceneStrategy.adaptiveDetail(scrollBottomInset = true)
                .all { (key, value) -> courseMetadata[key] == value })
        assertTrue(
            DialogListDetailSceneStrategy.metadata()
                .all { (key, value) -> levelMetadata[key] == value })
        assertTrue(BottomSheetSceneStrategy.adaptiveDetail(scrollBottomInset = true).keys.none(levelMetadata::containsKey))
    }

    @Test
    fun selectingAnotherGradeReplacesTheSavedDetailDestination() {
        val backStack = mutableListOf<NavKey>(TranscriptRoute)
        val first = TranscriptDetailRoute(StudyDetailRoute("grade:1", "数据结构"), "93")
        val second =
            TranscriptDetailRoute(StudyDetailRoute("grade:2", "离散数学"), "59", failed = true)

        backStack.openTranscriptDetail(first)
        backStack.openTranscriptDetail(second)
        assertEquals(listOf<NavKey>(TranscriptRoute, second), backStack)

        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        assertEquals(
            second,
            json.decodeFromString(serializer, json.encodeToString(serializer, second))
        )
    }
}
