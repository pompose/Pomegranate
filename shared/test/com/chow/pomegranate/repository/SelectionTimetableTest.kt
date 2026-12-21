package com.chow.pomegranate.repository

import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.internal.parser.SelectedCourseTimetableParser
import com.chow.pomegranate.service.academic.affairs.internal.parser.SelectedCoursesParser
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.*

class SelectionTimetableTest {
    private val owner = LocalAccount("demo")
    private val first = Semester(2026, Semester.Term.First)
    private val math = SelectedCourse("a", "1", "高数", 2.0, "选修", "李老师", "1-15周(单) 星期一 1-4节", "A101")
    private val physics = math.copy(id = "b", name = "物理", timeString = "2-16周(双) 星期一 2节")
    private val overview = CourseSelectionOverview(
        CourseSystemEntrance(
            "round", owner.userId, first, "预选",
            LocalDateTime(2026, 6, 10, 9, 0), LocalDateTime(2026, 6, 20, 19, 0),
        ),
        CreditSummary("", emptyList()),
        listOf(math, physics),
    )

    private fun row(periods: String, monday: String = "", sunday: String = "") =
        SelectedCourseTimetable.Row(periods, listOf(monday, "", "", "", "", "", sunday))

    private val grid = SelectedCourseTimetable(listOf(row("01-02", "高数\n物理"), row("3—4", "高数")))

    @Test
    fun selectedDetailsCorrectMisplacedDaysAndMissingCoursesEvenWithoutTheWebGrid() {
        val courses = listOf(
            math.copy(name = "概统", timeString = "1-16周 星期二 1-2节\n1-16周 星期一 3-4节"),
            math.copy(id = "b", name = "国际金融", timeString = "1-16单周 星期二 3-4节\n1-16周 星期一 5-6节",
                classroom = "二教(SJ2)501\n二教(SJ2)503"),
            math.copy(id = "c", name = "金融计量学",
                timeString = "1-16双周 星期三 7-8节\n1-10周 星期三 3-4节\n11-16周 星期三 3-4节"),
            math.copy(id = "d", name = "金融科技导论", timeString = "1-16周 星期四 3-4节"),
            math.copy(id = "e", name = "职场英语", timeString = "1-8周 星期四 1-2节"),
            math.copy(id = "f", name = "实践调查", timeString = null),
        )
        fun badRow(label: String, mon: String, tue: String, wed: String) =
            SelectedCourseTimetable.Row(label, List(3) { mon } + List(3) { tue } + wed)
        val wrong = SelectedCourseTimetable(listOf(
            badRow("1-2", "", "概统", ""),
            badRow("3-4", "概统", "国际金融", "金融计量学"),
            badRow("5-6", "国际金融", "", ""),
            badRow("7-8", "", "", "金融计量学"),
        ))
        for (table in listOf(wrong, null, SelectedCourseTimetable(emptyList()))) {
            val rows = table.resolvedRows(courses)
            assertEquals(listOf(
                "1-2:2:概统", "1-2:4:职场英语", "3-4:1:概统", "3-4:2:国际金融", "3-4:3:金融计量学",
                "3-4:4:金融科技导论", "5-6:1:国际金融", "7-8:3:金融计量学",
            ), rows.flatMap { row -> row.days.flatMapIndexed { day, cell ->
                cell.map { "${row.sections}:${day + 1}:${it.title}" }
            } })
            assertEquals(2, rows[1].days[2].single().meetings.size)
            val lessons = table.toTimetable(overview.entrance, courses).courses
            assertEquals(9, lessons.size)
            val odd = lessons.single { it.classroom == "二教(SJ2)501" }
            assertEquals(DayOfWeek.TUESDAY, odd.dayOfWeek)
            assertTrue(1 in parseWeekRanges(odd.weeksString).single())
            assertFalse(2 in parseWeekRanges(odd.weeksString).single())
            val even = lessons.single { 7 in it.sections }
            assertEquals(DayOfWeek.WEDNESDAY, even.dayOfWeek)
            assertFalse(1 in parseWeekRanges(even.weeksString).single())
            assertTrue(2 in parseWeekRanges(even.weeksString).single())
        }
    }

    @Test
    fun separateTeachingClassesAndWebFallbackStayDistinct() {
        val table = SelectedCourseTimetable(listOf(row("1-2", "高数"), row("3-4", "物理")))
        val other = math.copy(id = "second", teacher = "另一位教师", timeString = "1-16周 星期二 1-2节")
        val rows = table.resolvedRows(listOf(math, other, physics.copy(timeString = "待定")))
        assertEquals(math, rows[0].days[0].single().course)
        assertEquals(other, rows[0].days[1].single().course)
        assertEquals("物理", rows[1].days[0].last().title)
        assertEquals("高数", table.resolvedRows(null)[0].days[0].single().title)
        assertTrue(table.resolvedRows(emptyList()).all { row -> row.days.all { it.isEmpty() } })
    }

    @Test
    fun keepRealMeetingsAcrossWeeksAndPeriodsButRemoveIdenticalDuplicatesInOneCell() {
        val course = math.copy(timeString = "1-8周 星期一 1-2节；9-16周 星期日 1-2节")
        val table = SelectedCourseTimetable(listOf(
            row("1-2", "高数\n高数", "高数"),
            row("3-4", "高数\n临时调课"),
        ))
        val cells = table.resolvedRows(listOf(course)).map { it.days }
        assertEquals(1, cells[0][0].size)
        assertEquals("1-8周", cells[0][0].single().meetings.single().weeks)
        assertEquals("9-16周", cells[0][6].single().meetings.single().weeks)
        assertTrue(cells[1][0].isEmpty())
    }

    @Test
    fun repeatedRoomsAreShownOnceWithoutRemovingCoursesFromOtherDays() = runTest {
        val room = "实验楼(SS)236"
        val days = "一二三四五六".toList()
        val time = days.joinToString("<br>") { "1-2周 星期$it 1-2节" }
        val rooms = days.joinToString("<br/>") { room }
        val course = SelectedCoursesParser.parse("""
            <table><tr><td>101</td><td>概统</td><td>3</td><td>必修</td><td>教师</td>
            <td>$time</td><td>$rooms</td></tr></table>
        """).single()
        assertEquals(6, course.classroom?.lines()?.size)
        val row = SelectedCourseTimetable.Row("1-2", List(6) { "概统" } + "")
        val table = SelectedCourseTimetable(listOf(row))
        val cells = table.resolvedRows(listOf(course)).map { it.days }.single()
        for (index in days.indices) {
            assertEquals(room, cells[index].single().supporting)
        }
        val generated = table.toTimetable(overview.entrance, listOf(course))
        assertEquals(6, generated.courses.size)
        assertTrue(generated.courses.all { it.classroom == room })
        assertEquals(room, course.copy(classroom = "$room $room $room").classroomSummary)
        assertEquals("教学楼 A105", course.copy(classroom = "教学楼 A105").classroomSummary)
    }

    @Test
    fun differentRoomsFollowTheirOwnWeekdayAndSectionEvenWhenListedOutOfOrder() {
        val course = math.copy(
            timeString = "1-16周 星期日 3-4节\n1-16周 星期一 3-4节\n1-16周 星期日 7-8节",
            classroom = "二教(SJ)418\n二教(SJ)501\n二教(SJ)418",
        )
        val early = row("3-4", "高数", "高数")
        val late = row("7-8", sunday = "高数")
        val table = SelectedCourseTimetable(listOf(early, late))
        val cells = table.resolvedRows(listOf(course)).map { it.days }
        assertEquals("二教(SJ)501", cells[0][0].single().supporting)
        assertEquals("二教(SJ)418", cells[0][6].single().supporting)
        assertEquals("二教(SJ)418", cells[1][6].single().supporting)
        val generated = table.toTimetable(overview.entrance, listOf(course))
        assertEquals(listOf("二教(SJ)501", "二教(SJ)418", "二教(SJ)418"), generated.courses.map { it.classroom })
        val uncertain = course.copy(classroom = "A301\nB201")
        assertEquals("A301\nB201", table.resolvedRows(listOf(uncertain))[0].days[0].single().supporting)
    }

    @Test
    fun trailingSeparatorOnSinglePeriodDoesNotHideLastClass() {
        for (label in listOf("11,节", "11-", "11，", "11节")) {
            val table = SelectedCourseTimetableParser.parse(
                "<table><tr><td>$label</td>${"<td></td>".repeat(6)}<td>晚课</td></tr></table>"
            )
            assertEquals("11", table.rows.single().sections)
            val lesson = table.toTimetable(overview.entrance, listOf(math.copy(name = "晚课", timeString = "待定"))).courses.single()
            assertEquals(setOf(11), lesson.sections)
            assertEquals(DayOfWeek.SUNDAY, lesson.dayOfWeek)
        }
    }

    @Test
    fun meetingsPreserveSinglePeriodsParityAndMultipleTimesWithoutDuplicatingSpans() {
        val course = math.copy(timeString = math.timeString + "；9-12周 星期日 [11-12]节")
        val table = SelectedCourseTimetable(grid.rows + row("11-12", sunday = "高数") + row("13-14", "高数"))
        val generated = table.toTimetable(overview.entrance, listOf(course, physics))
        assertEquals(3, generated.courses.size)
        val (long, single, evening) = generated.courses
        assertEquals(setOf(1, 2, 3, 4), long.sections)
        assertEquals("1-15周(单)", long.weeksString)
        assertEquals(setOf(2), single.sections)
        assertEquals("2-16周(双)", single.weeksString)
        assertEquals("9-12周", evening.weeksString)
        assertEquals(DayOfWeek.SUNDAY, evening.dayOfWeek)
        assertEquals(setOf(11, 12), evening.sections)
        assertTrue(generated.courses.all { it.isFromSelection && !it.isAudited })
        assertTrue(long.lesson(generated.ownerKey()).isFromSelection)
    }

    @Test
    fun legacyDemoCoursesStayHiddenUntilGenerationIsEnabled() = runTest {
        val snapshots = memoryAcademicSnapshots()
        val demo = owner.copy(isDemo = true)
        val saved = grid.toTimetable(overview.entrance, requireNotNull(overview.selectedCourses)).courses
        snapshots.save(demo, "selection_courses:$first", ListSerializer(TimetableCourse.serializer()), saved)
        val session = object : SessionManager by TimetableTestSession() {
            override val localAccount = flowOf(demo)
        }
        val repository = TimetableRepository(MockAcademicAffairs(0, 0), session, snapshots)
        assertTrue(repository.observeSelectionSemesters(demo).first().isEmpty())
        assertTrue(repository.observeSelectionCourses(demo, first).first().isEmpty())
        repository.setAutoGeneration(demo, true)
        assertEquals(saved, repository.observeSelectionCourses(demo, first).first())
    }

    @Test
    fun generationRequiresOptInForEachAccountAndHidesCachedCoursesWhenDisabled() = runTest {
        val snapshots = memoryAcademicSnapshots()
        val session = TimetableTestSession()
        val service = MockAcademicAffairs(0, 0)
        val repository = TimetableRepository(service, session, snapshots)
        assertFalse(repository.isAutoGenerationEnabled(owner))
        repository.saveSelection(owner, overview, grid)
        assertTrue(repository.observeSelectionSemesters(owner).first().isEmpty())

        repository.setAutoGeneration(owner, true)
        assertTrue(repository.observeSelectionSemesters(owner).first().isEmpty())
        val restarted = TimetableRepository(service, session, snapshots)
        assertTrue(restarted.isAutoGenerationEnabled(owner))
        assertFalse(restarted.isAutoGenerationEnabled(owner.copy(isDemo = true)))
        assertFalse(restarted.isAutoGenerationEnabled(LocalAccount("other")))
        restarted.saveSelection(owner, overview, grid)
        val saved = restarted.observeSelectionCourses(owner, first).first()
        assertEquals(2, saved.size)
        restarted.saveSelection(
            owner, overview.copy(selectedCourses = null), SelectedCourseTimetable(listOf(row("1-2"))),
        )
        assertEquals(saved, restarted.observeSelectionCourses(owner, first).first())
        restarted.setAutoGeneration(owner, false)
        restarted.saveSelection(
            owner, overview.copy(selectedCourses = emptyList()), SelectedCourseTimetable(listOf(row("1-2"))),
        )
        assertTrue(restarted.observeSelectionSemesters(owner).first().isEmpty())
        assertTrue(restarted.observeSelectionCourses(owner, first).first().isEmpty())
        assertTrue(restarted.observeEnrolledCourses(owner, first).first().isEmpty())
        assertTrue(restarted.setCourseAudited(owner, first, saved.first().copy(isFromSelection = false), added = true))
        restarted.setAutoGeneration(owner, true)
        assertEquals(listOf(first), restarted.observeSelectionSemesters(owner).first())
        assertEquals(saved, restarted.observeSelectionCourses(owner, first).first())
    }

    @Test
    fun earlyAndOpeningRoundsShareTheDeclaredSemesterAcrossSchoolYears() = runTest {
        val service = MockAcademicAffairs(0, 0)
        val snapshots = memoryAcademicSnapshots()
        val session = TimetableTestSession()
        val repository = TimetableRepository(service, session, snapshots)
        val current = first.previous()
        val official = service.enrollment.getTimetable(current).copy(userId = owner.userId)
        snapshots.save(owner, "personal_timetable:$current", Timetable.serializer(), official)
        repository.setAutoGeneration(owner, true)
        repository.saveSelection(owner, overview, grid)
        assertEquals(official, repository.readSaved(owner, current))
        assertNull(repository.readSaved(owner, first))
        val restarted = TimetableRepository(service, session, snapshots)
        assertEquals(listOf(first), restarted.observeSelectionSemesters(owner).first())
        assertTrue(restarted.observeSelectionCourses(owner.copy(isDemo = true), first).first().isEmpty())
        assertTrue(restarted.observeSelectionCourses(LocalAccount("other"), first).first().isEmpty())
        assertEquals(2, restarted.observeSelectionCourses(owner, first).first().size)
        val opening = overview.copy(
            entrance = overview.entrance.copy(
                id = "new", startTime = LocalDateTime(2026, 9, 1, 9, 0), endTime = LocalDateTime(2026, 9, 8, 19, 0),
            ),
            selectedCourses = listOf(physics),
        )
        restarted.saveSelection(owner, opening, SelectedCourseTimetable(listOf(row("1-2", "物理"))))
        assertEquals("物理", restarted.observeSelectionCourses(owner, first).first().single().name)
        assertTrue(restarted.observeSelectionCourses(owner, first.next()).first().isEmpty())
        restarted.saveSelection(owner, opening, SelectedCourseTimetable(emptyList()))
        assertEquals(1, restarted.observeSelectionCourses(owner, first).first().size)
        restarted.saveSelection(owner, opening.copy(selectedCourses = emptyList()), SelectedCourseTimetable(listOf(row("1-2"))))
        assertTrue(restarted.observeSelectionSemesters(owner).first().isEmpty())
        session.userId.value = "other"
        assertFailsWith<IllegalStateException> { restarted.saveSelection(owner, overview, grid) }
    }

    @Test
    fun selectionHidesTheSameAuditButKeepsOtherCoursesInTheSlot() = runTest {
        val repository = TimetableRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val selected = grid.toTimetable(overview.entrance, requireNotNull(overview.selectedCourses)).courses.first()
        val schoolCourse = selected.copy(isFromSelection = false)
        val other = schoolCourse.copy(name = "英语")
        assertTrue(repository.setCourseAudited(owner, first, schoolCourse, added = true))
        repository.setAutoGeneration(owner, true)
        repository.saveSelection(owner, overview, grid)
        assertFalse(repository.setCourseAudited(owner, first, schoolCourse, added = true))
        assertTrue(repository.setCourseAudited(owner, first, other, added = true))
        val courses = repository.observeEnrolledCourses(owner, first).first()
        val audits = repository.observeAuditedCourses(owner, first).first()
        val merged = null.withSelectionCourses(owner, first, courses).withAuditedCourses(owner, first, audits)
        assertEquals(courses + other.copy(isAudited = true), assertNotNull(merged).courses)
        assertEquals(selected, merged.courses.single { it.name == selected.name })
    }

    @Test
    fun refreshRetainsMissingClassesAndPermanentlyRetiresPublishedMeetings() = runTest {
        val demo = MockAcademicAffairs(0, 0)
        var published: List<TimetableCourse>? = null
        val service = object : AcademicAffairs by demo {
            override val enrollment = object : AcademicAffairs.Enrollment by demo.enrollment {
                override suspend fun getTimetable(semester: Semester) =
                    Timetable(owner.userId, semester, checkNotNull(published), "教务备注")
            }
        }
        val snapshots = memoryAcademicSnapshots()
        val session = TimetableTestSession()
        val repository = TimetableRepository(service, session, snapshots)
        repository.setAutoGeneration(owner, true)
        repository.saveSelection(owner, overview, grid)
        suspend fun pending() = repository.observeSelectionCourses(owner, first).first()
        val (a, b) = pending()
        assertFailsWith<IllegalStateException> { repository.getTimetable(first, refresh = true) }
        published = emptyList()
        repository.getTimetable(first, refresh = true)
        assertEquals(listOf(a, b), pending())
        val enrolled = a.copy(isFromSelection = false, classroom = "B203")
        published = listOf(enrolled)
        val partial = repository.getTimetable(first, refresh = true)
        assertEquals(listOf(b), pending())
        val visible = assertNotNull(partial.withSelectionCourses(owner, first, listOf(a, b)))
        assertEquals(listOf(enrolled, b), visible.courses)
        assertEquals("教务备注", visible.note)
        assertEquals(partial, repository.readSaved(owner, first))
        repository.saveSelection(owner, overview, grid)
        assertEquals(listOf(b), pending())
        assertEquals(partial, repository.readSaved(owner, first))
        published = listOf(enrolled, b.copy(isFromSelection = false))
        repository.getTimetable(first, refresh = true)
        assertTrue(repository.observeSelectionSemesters(owner).first().isEmpty())
        published = emptyList()
        val restarted = TimetableRepository(service, session, snapshots)
        restarted.getTimetable(first, refresh = true)
        assertTrue(restarted.observeSelectionCourses(owner, first).first().isEmpty())
    }
}
