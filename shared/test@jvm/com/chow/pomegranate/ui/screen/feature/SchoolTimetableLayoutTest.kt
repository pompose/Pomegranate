package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.component.StudyRecord
import kotlinx.datetime.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SchoolTimetableLayoutTest {
    @Test
    fun compactCardsStackDetailsAndRemainClickable() {
        val course = TimetableCourse("数据结构", "林老师", "1-16周", "北五503", DayOfWeek.MONDAY, setOf(1, 2))
        val table = CourseTimetable(Semester(2026, Semester.Term.First), listOf(course))
        val record = StudyRecord(
            "course", course.name, subtitle = "林老师",
            detail = StudyDetailRoute("course", course.name, schoolTimetable = table),
        )
        for (language in AppLanguage.entries) {
            fun height(width: Int): Int {
                var height = 0
                var clicks = 0
                ImageComposeScene(width, 480, density = Density(1f, 1.4f)) {
                    ProvideAppLanguage(language) {
                        MaterialTheme {
                            Column(Modifier.onSizeChanged { height = it.height }) {
                                SchoolTimetableRow(record, ", ", null, { null }) { clicks++ }
                            }
                        }
                    }
                }.use { scene ->
                    scene.render().close()
                    assertTrue(height in 1..479)
                    val point = Offset(width / 2f, height - 6f)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                    assertEquals(1, clicks)
                }
                return height
            }
            assertTrue(height(220) > height(560), language.tag)
        }
    }
}
