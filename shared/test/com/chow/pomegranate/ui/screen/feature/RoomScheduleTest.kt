package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomScheduleTest {
    private val monday = DayOfWeek.MONDAY
    private val course = TimetableCourse("高数", null, "1-16周", "博学楼409", monday, setOf(3, 4))

    private fun rooms(vararg courses: TimetableCourse) =
        CourseTimetable(Semester.now(), courses.toList()).roomSchedules()

    private val date = LocalDate(2026, 11, 30)
    private val query = RoomQuery(Campus.Canton, 12, monday, 1, 1, true)
    private fun study(vararg courses: TimetableCourse, exams: List<CourseExam> = emptyList()) =
        EmptyRoomsState(week = 12, personal = RoomPersonalSchedule(courses.toList(), exams))

    @Test
    fun buildingFollowsDateChangesButNeverCrossesCampuses() {
        val selected = query.copy(building = "实验楼")
        val tomorrow = study(course).suggestRoomQuery(
            selected.copy(day = DayOfWeek.TUESDAY), LocalDateTime.parse("2026-11-30T14:00"),
        )
        assertEquals(selected.copy(day = DayOfWeek.TUESDAY), tomorrow)
        assertEquals(selected, selected.atCampus(Campus.Canton))
        assertEquals(query.copy(campus = Campus.Foshan), selected.atCampus(Campus.Foshan))
    }

    @Test
    fun currentOrUpcomingPeriodUsesCampusClockAndNextTeachingDay() {
        val state = study(course)
        fun at(time: String, campus: Campus = Campus.Canton) =
            initialRoomQuery(state.copy(campus = campus), LocalDateTime.parse("2026-11-30T$time"))
        assertEquals(query, at("08:44"))
        assertEquals(2, at("08:45").start)
        assertEquals(1, at("08:45", Campus.Foshan).start)
        assertEquals(query.copy(start = 5, end = 5), at("09:40"))
        assertEquals(12, at("22:09").start)
        assertEquals(query.copy(day = DayOfWeek.TUESDAY), at("22:10"))
        val sunday = LocalDateTime.parse("2026-12-06T23:00")
        assertEquals(query.copy(week = 13), initialRoomQuery(state, sunday))
        assertEquals(13, initialRoomQuery(EmptyRoomsState(week = 12), sunday).week)
    }

    @Test
    fun overlappingCoursesAndUnknownWeeksNeverCreatePersonalGaps() {
        val state = study(
            course,
            course.copy(sections = setOf(4, 5), weeksString = "1-16周(双)"),
            course.copy(sections = setOf(8, 10), weeksString = "1-3周,待定"),
        )
        assertEquals(listOf(1..2, 6..7, 9..9, 11..12), state.studyWindows(query, date))
        assertEquals(listOf(1..2, 5..7, 9..9, 11..12), state.studyWindows(query.copy(week = 13), date))
        assertEquals(listOf(1..12), state.studyWindows(query.copy(day = DayOfWeek.TUESDAY), date))
        assertNull(EmptyRoomsState().studyWindows(query, date))
        assertNull(study().studyWindows(query, date))
        assertNull(state.studyWindows(query.copy(week = 0), date))
        assertEquals(emptyList(), study(course.copy(sections = setOf(0, 5))).studyWindows(query, date))
    }

    @Test
    fun examsInBreaksInterruptContinuousStudyWithoutBlockingAdjacentPeriods() {
        val exam = CourseExam(
            "1", "English", LocalDateTime.parse("2026-11-30T11:40"), LocalDateTime.parse("2026-11-30T14:10"),
            Campus.Canton, "101",
        )
        val state = study(course.copy(dayOfWeek = DayOfWeek.SUNDAY), exams = listOf(exam))
        assertEquals(listOf(1..4, 5..12), state.studyWindows(query, date))
        assertEquals(listOf(1..3, 6..12), state.studyWindows(query.copy(campus = Campus.Foshan), date))
        assertEquals(listOf(1..12), state.studyWindows(query.copy(week = 13), date))
    }

    @Test
    fun continuousResultsStopAtUnknownOrBusyAndPreferLongerWindows() {
        val schedules = rooms(
            course.copy(classroom = "博学楼301", sections = setOf(6)),
            course.copy(classroom = "博学楼302", sections = setOf(5), weeksString = "待定"),
            course.copy(classroom = "博学楼303", sections = setOf(9)),
            course.copy(classroom = "博学楼304", sections = setOf(7)),
        )
        val range = query.copy(start = 5, end = 6)
        assertEquals(listOf("303", "304"), matchingRoomDays(schedules, range).map { it.schedule.room.number })
        assertEquals(4, matchingRoomDays(schedules, range.copy(onlyFree = false)).size)
        assertTrue(matchingRoomDays(schedules, range.copy(end = 4)).isEmpty())
        assertTrue(matchingRoomDays(schedules, range.copy(campus = Campus.Foshan)).isEmpty())
    }

    @Test
    fun fallbackKeepsOneRoomAndRespectsPersonalBreaksAndElapsedTime() {
        val schedules = rooms(
            course.copy(classroom = "博学楼301", sections = setOf(1, 4, 6)),
            course.copy(classroom = "博学楼302", sections = setOf(3, 7), weeksString = "待定"),
        )
        val range = query.copy(end = 7)
        val days = matchingRoomDays(schedules, range.copy(onlyFree = false))
        assertEquals(range.copy(start = 4, end = 6), shorterRoomQuery(days, range, null, 1))
        val windows = listOf(1..4, 5..7)
        assertEquals(range.copy(end = 2), shorterRoomQuery(days, range, windows, 1))
        assertEquals(range.copy(start = 5, end = 6), shorterRoomQuery(days, range, windows, 3))
        assertNull(shorterRoomQuery(days, range, emptyList(), 1))
    }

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
    fun allDayExcludesAnyClassOrUncertainPeriod() {
        val schedules = rooms(
            course.copy(classroom = "博学楼301", sections = setOf(1)),
            course.copy(classroom = "博学楼302", sections = setOf(12)),
            course.copy(classroom = "博学楼303", weeksString = "待定"),
            course.copy(classroom = "博学楼304", dayOfWeek = DayOfWeek.TUESDAY),
        )
        val query = RoomQuery(Campus.Canton, 12, monday, 1, 12, true)
        assertEquals("304", matchingRoomDays(schedules, query).single().schedule.room.number)
        assertEquals(4, matchingRoomDays(schedules, query.copy(start = 5, end = 8)).size)
    }

    @Test
    fun datesRollOverOnMondayAndStayWithinTerm() {
        val sunday = LocalDate(2026, 12, 6)
        val dates = roomDateChoices(sunday, 12)
        assertEquals(3, dates.size)
        assertEquals(RoomDate(sunday, 12), dates.first())
        assertEquals(RoomDate(LocalDate(2026, 12, 7), 13), dates[1])
        assertEquals(RoomDate(LocalDate(2026, 12, 8), 13), dates[2])
        assertEquals(2, roomDateChoices(LocalDate(2027, 1, 18), 19).size)
        assertEquals(listOf(RoomDate(sunday, 20)), roomDateChoices(sunday, 20))
        assertTrue(roomDateChoices(sunday, 0).isEmpty())
        assertTrue(roomCalendarDates(sunday, 0).isEmpty())
        val calendar = roomCalendarDates(sunday, 12)
        assertEquals(dates, calendar.dropWhile { it.date < sunday }.take(3))
        assertEquals(LocalDate(2027, 1, 19), calendar.last().date)
        val selected = query.copy(building = "实验楼", onlyFree = false)
        for (day in calendar) {
            assertEquals(day.date, selected.onDate(day).date(sunday, 12))
            assertEquals(selected.copy(week = day.week, day = day.date.dayOfWeek), selected.onDate(day))
        }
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
            course.copy(classroom = "体育场"),
            course.copy(classroom = "博学楼410-计算机实验室"),
        )
        assertEquals(2, rooms.size)
        assertEquals(Campus.entries.toSet(), rooms.map { it.room.campus }.toSet())
        for (room in rooms) {
            assertEquals(2, room.meetings.count { !it.uncertain })
            assertEquals(RoomSlot.Unknown, room.day(1, monday).slots[5])
        }
    }

    @Test
    fun foshanOnlyListsOrdinaryRoomsActuallyFoundInTheTimetable() {
        val schedules = rooms(
            course.copy(classroom = "厚德楼(SJ3)101、厚德楼（SJ3）104"),
            course.copy(classroom = "厚德楼101", sections = setOf(5)),
            course.copy(classroom = "拓新楼(SS1)135"),
            course.copy(classroom = "拓新楼405"),
            course.copy(classroom = "同心楼408"),
            course.copy(classroom = "厚德楼105（办公室）"),
            course.copy(classroom = "拓新楼109 (智能语言实验室一）"),
            course.copy(classroom = "拓新楼211（绘画基础实验室）"),
            course.copy(classroom = "同心楼106-录音室"),
        )
        assertEquals(
            setOf("厚德楼101", "厚德楼104", "拓新楼135", "拓新楼405", "同心楼408"),
            schedules.map { it.room.label }.toSet(),
        )
        assertTrue(schedules.all { it.room.campus == Campus.Foshan })
        assertEquals(
            setOf(RoomAccessNote.Events, RoomAccessNote.SpecializedRooms),
            schedules.map { it.accessNote }.toSet(),
        )
        val period = query.copy(campus = Campus.Foshan, start = 5, end = 5)
        assertEquals("104", matchingRoomDays(schedules, period.copy(building = "厚德楼")).single().schedule.room.number)
    }

    @Test
    fun lab315IsOccupiedInGuangzhouEvenWhenStudyAccessIsUnconfirmed() {
        val named = course.copy(classroom = "实验楼315（创新创业智慧型教室）")
        val schedules = rooms(
            named, course, course.copy(classroom = "实验楼315", sections = setOf(7)),
            course.copy(classroom = "拓新楼(SS1)315", sections = setOf(9)),
            course.copy(classroom = "实验楼316（计算机综合实验室8）"),
        )
        assertEquals(3, schedules.size)
        val lab = schedules.single { it.room.building == "实验楼" }
        assertEquals(TeachingRoom(Campus.Canton, "实验楼", "315"), lab.room)
        assertEquals(RoomAccessNote.SpecializedRooms, lab.accessNote)
        assertNull(schedules.single { it.room.building == "博学楼" }.accessNote)
        assertEquals(lab, matchingRoomDays(schedules, query.copy(building = "实验楼")).single().schedule)
        val foshan = schedules.single { it.room.campus == Campus.Foshan }.day(3, monday)
        for (section in listOf(3, 4, 7)) {
            assertEquals(RoomSlot.Occupied, lab.day(3, monday).slots[section - 1])
            assertEquals(RoomSlot.Free, foshan.slots[section - 1])
            assertTrue(matchingRoomDays(schedules, query.copy(building = "实验楼", start = section, end = section)).isEmpty())
        }
        assertEquals(RoomSlot.Free, lab.day(3, monday).slots[8])
        assertEquals(RoomSlot.Occupied, foshan.slots[8])
        assertTrue(rooms(named, course.copy(classroom = "实验楼315（办公室）")).isEmpty())
    }

    @Test
    fun dedicatedRoomStaysExcludedEvenWhenAnotherRowOmitsItsPurpose() {
        val courses = listOf(
            course, course.copy(classroom = "博学楼409-计算机实验室"),
            course.copy(classroom = "拓新楼(SS1)205"), course.copy(classroom = "佛山校区实验楼205（机房）"),
            course.copy(classroom = "厚德楼101（办公室）"), course.copy(classroom = "厚德楼(SJ3)101"),
            course.copy(classroom = "同心楼408（普通教室）"),
        )
        for (rows in listOf(courses, courses.reversed())) {
            assertEquals("同心楼408", rooms(*rows.toTypedArray()).single().room.label)
        }
    }

    @Test
    fun officialBuildingNamesResolveBeforeAliasesAndExplicitCampusWins() {
        val canton = TeachingRoom(Campus.Canton, "实验楼", "103")
        val foshan = TeachingRoom(Campus.Foshan, "拓新楼", "103")
        for (raw in listOf("实验楼103", "广州校区实验楼103", "广州校区实验楼(SS1)103")) {
            assertEquals(canton, rooms(course.copy(classroom = raw)).single().room, raw)
        }
        for (raw in listOf(
            "拓新楼103", "拓新楼(SS1)103", "实验楼（SS1）103", "佛山校区实验楼103",
            "三水实验楼103", "SS1-103", "SS1 103", "（SS1）103",
        )) {
            assertEquals(foshan, rooms(course.copy(classroom = raw)).single().room, raw)
        }
        val schedules = rooms(
            course.copy(classroom = "拓新楼103"),
            course.copy(classroom = "实验楼103"),
            course.copy(classroom = "实验楼103（法律事务实验室）"),
        )
        assertEquals(foshan, schedules.single().room)
    }

    @Test
    fun personalWindowsUseTheCampusClockOfTheActualBuilding() {
        val lesson = course.copy(classroom = "拓新楼103", sections = setOf(1))
        assertEquals(listOf(3..12), study(lesson).studyWindows(query, date))
        val guangzhou = study(lesson.copy(classroom = "实验楼103")).copy(campus = Campus.Foshan)
        assertEquals(listOf(2..12), guangzhou.studyWindows(query, date))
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
