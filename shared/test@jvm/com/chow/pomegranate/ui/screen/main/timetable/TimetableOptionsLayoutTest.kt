package com.chow.pomegranate.ui.screen.main.timetable

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.timetable_reminder_minutes
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.main.MainRoute
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test
import kotlin.test.assertEquals

class TimetableOptionsLayoutTest {
    @Test
    fun sheetRestoresItsDisplayContext() {
        val route = TimetableOptionsRoute(true, true, 3, 42, 24)
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        assertEquals(route, json.decodeFromString(serializer, json.encodeToString(serializer, route)))
    }

    @Test
    fun cancelReturnsToOptionsAndSelectionReturnsToTimetable() {
        val options = TimetableOptionsRoute(false, true, 12, 42, 24)
        val terms = PersonalTimetableSemestersRoute(Semester.now())
        val stack = mutableListOf<NavKey>(MainRoute, options)
        repeat(10) {
            stack.openTimetableOption(options, terms)
            stack.openTimetableOption(options, terms)
            stack.popDestination()
            assertEquals(listOf<NavKey>(MainRoute, options), stack)
        }
        stack.openTimetableOption(options, terms)
        stack.finishTimetableOption(terms)
        stack.finishTimetableOption(terms)
        assertEquals(listOf<NavKey>(MainRoute), stack)
    }

    @Test
    fun shortcutsAndInlineSettings() {
        for ((width, lang) in listOf(
            390 to AppLanguage.SimplifiedChinese,
            320 to AppLanguage.English,
            640 to AppLanguage.TraditionalChinese,
        )) {
            val wide = width == 640
            val narrow = width == 320
            val actions = mutableListOf<String>()
            ImageComposeScene(width, 760, density = Density(1f, if (narrow) 1.4f else 1f)) {
                ProvideAppLanguage(lang) {
                    MaterialTheme(colorScheme = if (wide) darkColorScheme() else lightColorScheme()) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            TimetableOptionsContent(
                                dayView = narrow, canExport = !narrow,
                                reminderLabel = stringResource(Res.string.timetable_reminder_minutes, 15),
                                style = TimetableCardStyle.Classic, otherWeeks = true, exams = false,
                                badges = emptySet(), autoGenerate = narrow,
                                onRefresh = { actions.add("refresh") },
                                onSemester = { actions.add("semester") }, onExport = { actions.add("export") },
                                onReturn = if (wide) ({ actions.add("return") }) else null,
                                onTodayWindow = if (wide) ({ actions.add("today") }) else null,
                                onReminders = { actions.add("reminders") },
                                onStyle = { actions.add(it.name) },
                                onOtherWeeks = { actions.add("weeks=$it") }, onExams = {},
                                onBadge = { _, _ -> }, onAutoGenerate = { actions.add("auto=$it") },
                            )
                        }
                    }
                }
            }.use { scene ->
                scene.render(0).close()
                scene.render(500_000_000L).use { image ->
                    System.getenv("POM_OPTIONS_SCREENSHOTS")?.let { directory ->
                        java.io.File(directory, "pom-options-$width.png")
                            .writeBytes(checkNotNull(image.encodeToData()).use { it.bytes })
                    }
                }
                fun tap(x: Int, y: Int) {
                    val point = Offset(x.toFloat(), y.toFloat())
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                }
                val count = if (wide) 4 else 3
                for (i in 0 until count) tap(20 + (width - 40) * (2 * i + 1) / (2 * count), 92)
                val expected = mutableListOf("refresh", "semester")
                if (!narrow) expected.add("export")
                if (wide) expected.add("today")
                assertEquals(expected, actions, "width=$width")
                if (width == 390) {
                    actions.clear()
                    tap(90, 178)
                    tap(90, 236)
                    tap(320, 332)
                    tap(90, 395)
                    assertEquals(listOf("reminders", "auto=true", "Colorful", "weeks=false"), actions)
                }
            }
        }
    }
}
