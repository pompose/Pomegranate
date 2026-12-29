package com.chow.pomegranate

import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.*

class TodayScheduleTest {
    private val course = TimetableCourse("高等数学", "不导出教师", "1-16周", "一教 101", DayOfWeek.MONDAY, setOf(1, 2))
    private fun lessons(
        vararg courses: TimetableCourse,
        week: Int = 2,
        changes: Map<String, TimetableCourseCustomization> = emptyMap(),
    ) = todayLessons(courses.toList(), DayOfWeek.MONDAY, week, Campus.Canton, changes,
        ClassroomReplacements(), ClassroomReplacements())

    @Test
    fun filtersWeekAndDayAndPreservesOverlaps() {
        val odd = course.copy(name = "单周", weeksString = "1-15周(单)")
        val overlap = course.copy(name = "另一门", sections = setOf(2, 3))
        val tuesday = course.copy(dayOfWeek = DayOfWeek.TUESDAY)
        assertEquals(listOf("高等数学", "另一门"), lessons(overlap, odd, tuesday, course).map { it.name })
        assertEquals("单周", lessons(odd, week = 3).single().name)
    }

    @Test
    fun mergesAdjacentButNeverInventsClassesDuringGaps() {
        val joined = lessons(course.copy(sections = setOf(1)), course.copy(sections = setOf(2)))
        assertEquals(listOf(TodayLesson("08:00", "09:40", "高等数学", "一教 101")), joined)
        val split = lessons(course.copy(sections = setOf(1, 3), isAudited = true, classroom = "佛山校区 302"))
        assertEquals(listOf("08:30", "10:20"), split.map { it.start })
        assertEquals("09:15", split.first().end)
    }

    @Test
    fun editsAndOnlyDisplayFieldsSurviveSerialization() {
        val edit = TimetableCourseCustomization("二教 305", "私人备注", "高数")
        val day = TodayDay("2026-10-19", "10月19日 周一", "第 8 周",
            lessons(course, changes = mapOf(course.lessonKey() to edit)))
        val schedule = TodaySchedule("今日课表", "上课中", "下一节", "已结束", "无课", "休息", "同步", listOf(day))
        val encoded = schedule.encode()
        assertFalse("私人备注" in encoded || "不导出教师" in encoded)
        assertEquals(TodayLesson("08:00", "09:40", "高数", "二教 305"),
            TodaySchedule.decode(encoded).day(day.date)?.lessons?.single())
        assertNull(schedule.day("2026-10-20"))
    }

    @Test
    fun focusAdvancesAtEndAndShortWidgetsKeepTheRelevantRows() {
        val list = lessons(course, course.copy(name = "英语", sections = setOf(3, 4)), course.copy(sections = setOf(5, 6)))
        val day = TodayDay("2026-10-19", "", "", list)
        assertEquals(0, day.focus("07:59"))
        assertEquals(0, day.focus("08:00"))
        assertEquals(1, day.focus("09:40"))
        assertEquals(list.lastIndex, day.visibleIndices("11:40", 1).single())
        assertEquals(-1, day.focus("15:50"))
        assertEquals(1..2, day.visibleIndices("18:00", 2))
    }

    @Test
    fun savedCalendarHonoursTermEndAndManualWeek() {
        val monday = LocalDate(2026, 10, 19)
        val after = LocalDate(2026, 10, 26)
        val anchor = AcademicWeekAnchor(8, monday)
        val weeks = AcademicWeekRepository.WidgetWeeks(anchor, CampusCalendarRepository.Dates(monday, LocalDate(2026, 10, 25)))
        assertEquals(8, weeks.week(monday))
        assertEquals(0, weeks.week(after))
        assertEquals(9, weeks.copy(dates = null).week(after))
        assertNull(AcademicWeekRepository.WidgetWeeks(AcademicWeekAnchor(20, monday), null).week(after))
        assertTrue(lessons(course, week = 0).isEmpty())
        assertTrue(lessons(course.copy(weeksString = "1-25周"), week = 21).isEmpty())
    }

    @Test
    fun lunchAndDinnerAreNotClassTime() {
        val list = lessons(course.copy(sections = setOf(4, 5, 8, 9)))
        assertEquals(listOf("10:55", "14:10", "17:05", "18:40"), list.map { it.start })
        assertEquals(listOf("11:40", "14:55", "17:50", "19:25"), list.map { it.end })
        val day = TodayDay("2026-10-19", "", "", list)
        assertEquals(1, day.focus("12:00"))
        assertEquals(3, day.focus("18:00"))
    }

    @Test
    fun conflictingRoomsNeverSingleOutOneMeeting() {
        val list = lessons(course, course.copy(classroom = "二教 205", sections = setOf(1)),
            course.copy(name = "英语", sections = setOf(3)))
        val day = TodayDay("2026-10-19", "", "", list)
        assertTrue(day.conflict("07:50"))
        assertTrue(day.conflict("08:00"))
        assertFalse(day.conflict("08:45"))
        assertFalse(day.conflict("09:40"))
        assertFalse(day.conflict("22:00"))
        val later = day.copy(lessons = lessons(course, course.copy(sections = setOf(2, 3))))
        assertFalse(later.conflict("08:54"))
        assertTrue(later.conflict("08:55"))
        assertFalse(later.conflict("09:40"))
        val spanning = day.copy(lessons = listOf(
            TodayLesson("08:00", "11:40", "连堂课", "101"),
            TodayLesson("08:55", "09:40", "已结束", "102"),
            TodayLesson("10:00", "10:45", "重叠课", "103"),
        ))
        assertEquals(0..2, spanning.conflictRange("10:00"))
        assertNull(spanning.conflictRange("10:45"))
    }

    @Test
    fun anOngoingExamTakesPriorityInSmallWidgetsAndKeepsTheConflictNotice() {
        val day = TodayDay("2026-10-19", "", "", listOf(
            TodayLesson("08:00", "11:40", "课程", "101"),
            TodayLesson("09:00", "11:00", "考试", "201", exam = true),
        ))
        assertEquals(0, day.focus("08:59"))
        assertEquals(1, day.visibleIndices("09:00", 1).single())
        assertTrue(day.conflict("10:00"))
        assertEquals(0, day.focus("11:00"))
        assertFalse(day.conflict("11:00"))
    }

    @Test
    fun incompleteRecordsCannotBeTreatedAsWeeklyClasses() {
        for (unknown in listOf(course.copy(weeksString = ""), course.copy(weeksString = "2周,待调整"),
            course.copy(sections = setOf(0, 1)), course.copy(sections = emptySet()), course.copy(name = ""))) {
            assertTrue(unknown.hasUncertainSchedule(2))
            assertTrue(lessons(unknown).isEmpty())
        }
        assertFalse(course.copy(weeksString = "1-16周(双)").hasUncertainSchedule(2))
        assertEquals("[蹭课] 高等数学", lessons(course.copy(isAudited = true)).single().name)
        assertEquals("[选课] 高等数学", lessons(course.copy(isFromSelection = true)).single().name)
    }
}
