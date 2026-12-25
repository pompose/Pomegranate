package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomScheduleTest {
    private val monday = DayOfWeek.MONDAY
    private val course = TimetableCourse("高数", null, "1-16周", "博学楼409", monday, setOf(3, 4))

    private fun rooms(vararg courses: TimetableCourse) =
        CourseTimetable(Semester.now(), courses.toList()).roomSchedules()

    @Test
    fun detailsMergeAdjacentPeriodsWithTheSameStatusForOneDay() {
        val schedule = rooms(
            course,
            course.copy(name = "英语", sections = setOf(5)),
            course.copy(name = "软件工程", sections = setOf(6)),
            course.copy(weeksString = "待定", sections = setOf(7)),
            course.copy(weeksString = "1-4周", sections = setOf(8)),
            course.copy(dayOfWeek = DayOfWeek.TUESDAY, sections = setOf(12)),
        ).single()
        assertEquals(listOf(1..2, 3..4, 5..6, 7..7, 8..12), schedule.day(10, monday).statusRanges())
        assertEquals(listOf(1..12), schedule.day(10, DayOfWeek.WEDNESDAY).statusRanges())
    }

    @Test
    fun defaultAllDayExcludesAnyClassOrUncertainPeriod() {
        val schedules = rooms(
            course.copy(classroom = "博学楼301", sections = setOf(1)),
            course.copy(classroom = "博学楼302", sections = setOf(12)),
            course.copy(classroom = "博学楼303", weeksString = "待定"),
            course.copy(classroom = "博学楼304", dayOfWeek = DayOfWeek.TUESDAY),
        )
        val query = initialRoomQuery(EmptyRoomsState(week = 12), LocalDate(2026, 11, 30))
        assertEquals(RoomQuery(Campus.Canton, 12, monday, 1, 12, true), query)
        assertEquals("304", matchingRoomDays(schedules, null, query).single().schedule.room.number)
        assertEquals(4, matchingRoomDays(schedules, null, query.copy(start = 5, end = 8)).size)
    }

    @Test
    fun datesRollOverOnMondayAndStayWithinTerm() {
        val sunday = LocalDate(2026, 12, 6)
        val dates = roomDateChoices(sunday, 12)
        assertEquals(7, dates.size)
        assertEquals(RoomDate(sunday, 12), dates.first())
        assertEquals(RoomDate(LocalDate(2026, 12, 7), 13), dates[1])
        assertEquals(listOf(RoomDate(sunday, 20)), roomDateChoices(sunday, 20))
        assertTrue(roomDateChoices(sunday, 0).isEmpty())
    }

    @Test
    fun aliasesUseCampusAndBuildingCodeWithoutGuessingAmbiguousNames() {
        val rooms = rooms(
            course,
            course.copy(classroom = "广州校区一教 409"),
            course.copy(classroom = "一教(SJ1)409"),
            course.copy(classroom = "励学楼（SJ1）409"),
            course.copy(classroom = "一教409", sections = setOf(6)),
            course.copy(classroom = "一教999"),
            course.copy(classroom = "实验楼135"),
            course.copy(classroom = "体育场"),
            course.copy(classroom = "博学楼409-计算机实验室"),
        )
        assertEquals(2, rooms.size)
        assertEquals(Campus.entries.toSet(), rooms.map { it.room.campus }.toSet())
        for (room in rooms) {
            assertEquals(2, room.meetings.count { !it.uncertain })
            assertEquals(RoomSlot.Unknown, room.day(1, monday).slots[5])
        }
    }

    @Test
    fun freeTimeStopsAtFirstOccupiedPeriodAndRespectsParity() {
        val schedule = rooms(course.copy(weeksString = "1-7周(单)，10-16周(双)")).single()
        assertEquals(2, schedule.day(3, monday).freeThrough(1))
        assertEquals(2, schedule.day(3, monday).freeThrough(3))
        assertEquals(12, schedule.day(3, monday).freeThrough(5))
        assertEquals(12, schedule.day(4, monday).freeThrough(1))
        assertEquals(2, schedule.day(10, monday).freeThrough(1))
        assertEquals(12, schedule.day(3, DayOfWeek.TUESDAY).freeThrough(1))
    }

    @Test
    fun uncertainTimesNeverCountAsFreeAndKnownClassesTakePrecedence() {
        val schedule = rooms(course, course.copy(weeksString = "1-2周,待定", sections = setOf(4, 5))).single()
        assertEquals(RoomSlot.Occupied, schedule.day(8, monday).slots[3])
        assertEquals(RoomSlot.Unknown, schedule.day(8, monday).slots[4])
        assertEquals(4, schedule.day(8, monday).freeThrough(5))
        val missing = rooms(course.copy(sections = emptySet())).single()
        assertTrue(missing.day(1, monday).slots.all { it == RoomSlot.Unknown })
        assertTrue(missing.day(19, monday).slots.all { it == RoomSlot.Free })
    }

    @Test
    fun multipleLocationsAndLastPeriodArePreserved() {
        val schedules = rooms(course.copy(classroom = "北三201、尚学楼201\n笃行楼217", sections = setOf(12)))
        assertEquals(2, schedules.size)
        for (room in schedules) {
            assertEquals(1, room.meetings.size)
            assertEquals(11, room.day(1, monday).freeThrough(1))
        }
    }
}
