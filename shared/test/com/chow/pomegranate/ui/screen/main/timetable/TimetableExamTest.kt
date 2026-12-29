package com.chow.pomegranate.ui.screen.main.timetable

import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimetableExamTest {
    private fun exam(start: String, end: String) = CourseExam(
        "A", "数学", LocalDateTime.parse("2026-10-19T$start"), LocalDateTime.parse("2026-10-19T$end"),
        Campus.Canton, "101",
    )

    @Test
    fun eachCampusUsesItsOwnSlotsAndBreaksRemainSeparate() {
        assertEquals(1..3, exam("08:30", "10:30").gridSections(Campus.Canton))
        assertEquals(2..2, exam("09:15", "10:00").gridSections(Campus.Foshan))
        assertEquals(2..3, exam("09:15", "10:10").gridSections(Campus.Canton))
        assertNull(exam("11:40", "14:10").gridSections(Campus.Canton))
        assertNull(exam("22:15", "23:30").gridSections(Campus.Canton))
    }

    @Test
    fun sharingACellDoesNotMeanTheTimesOverlap() {
        val first = exam("08:00", "08:30")
        val second = exam("08:30", "09:40")
        val both = listOf(second, first)
        val block = examBlocks(both, Campus.Canton).single()
        assertEquals(1..2, block.sections)
        assertEquals(listOf(first, second), block.exams)
        assertFalse(first.conflictsWith(both, emptyList(), 1, Campus.Canton))
        assertTrue(first.conflictsWith(listOf(exam("08:29", "08:45")), emptyList(), 1, Campus.Canton))
        val course = TimetableCourse("英语", null, "2周", "101", DayOfWeek.MONDAY, setOf(1))
        assertFalse(first.conflictsWith(both, listOf(course), 1, Campus.Canton))
        assertTrue(first.conflictsWith(both, listOf(course), 2, Campus.Canton))
    }
}
