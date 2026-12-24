package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.ClassroomReplacementRule
import com.chow.pomegranate.repository.ClassroomReplacements
import com.chow.pomegranate.repository.NameReplacementTarget
import com.chow.pomegranate.service.academic.affairs.model.SelectedCourse
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import com.chow.pomegranate.ui.component.LocalClassroomReplacements
import com.chow.pomegranate.ui.component.LocalCourseNameReplacements
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.component.studyTitleText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectedCourseCardTest {
    private val course = SelectedCourse(
        "", "101", "金融计量学", 3.0, "选修", "张老师,杨老师",
        "1-16双周 星期三 7-8节\n1-10周 星期三 3-4节\n11-16周 星期三 3-4节",
        "二教(SJ2)418\n同心楼405-计算机专业实验室",
    )

    @Test
    fun selectionKeepsOriginalNamesWhenTimetableReplacementsAreEnabled() {
        val rules = listOf(
            ClassroomReplacementRule("1", "二教", "B"),
            ClassroomReplacementRule("2", course.name, "计量", target = NameReplacementTarget.Course),
        )
        var titles = emptyList<String>()
        var lines = emptyList<String>()
        ImageComposeScene(230, 500) {
            CompositionLocalProvider(
                LocalClassroomReplacements provides ClassroomReplacements(rules),
                LocalCourseNameReplacements provides ClassroomReplacements(rules, NameReplacementTarget.Course),
            ) {
                titles = listOf("select", "selected", "selected-table", "timetable").map {
                    studyTitleText(StudyDetailRoute("$it:1", course.name))
                }
                lines = courseCardLines("", "", "二教(SJ2)418")
            }
        }.use { it.render().close() }
        assertEquals(listOf(course.name, course.name, course.name, "计量"), titles)
        assertEquals(listOf("二教(SJ2)418"), lines)
    }

    private fun measure(
        item: SelectedCourse, width: Int = 230, schedules: List<SelectableCourse.ClassSchedule>? = null,
        language: AppLanguage = AppLanguage.SimplifiedChinese,
    ): Pair<List<String>, Int> {
        var height = 0
        var summary = emptyList<String>()
        ImageComposeScene(width, 500) {
            ProvideAppLanguage(language) {
                MaterialTheme {
                    Column(Modifier.fillMaxWidth().onSizeChanged { height = it.height }) {
                        summary = courseCardLines(item.teacher, item.timeString.orEmpty(), item.classroom, schedules)
                        CourseCardMetadata(item.teacher, item.timeString.orEmpty(), item.classroom, schedules)
                    }
                }
            }
        }.use { it.render().close() }
        assertTrue(height > 0)
        return summary to height
    }

    @Test
    fun financialEconometricsKeepsOriginalWeekSegmentsAndOrderWithoutGuessingRoomAssignments() {
        val (lines, height) = measure(course)
        assertEquals(listOf(
            "张老师,杨老师",
            "1-16双周 星期三 7-8节",
            "1-10周 星期三 3-4节",
            "11-16周 星期三 3-4节",
            "二教(SJ2)418、同心楼405-计算机专业实验室",
        ), lines)
        val single = course.copy(id = "班级", timeString = "1-16周 星期四 3-4节", classroom = "二教(SJ2)405")
        val (singleLines, singleHeight) = measure(single)
        assertEquals(listOf("张老师,杨老师", "1-16周 星期四 3-4节 · 二教(SJ2)405"), singleLines)
        assertTrue(height > singleHeight)
        assertEquals(course.timeString, lines.subList(1, 4).joinToString("\n"))
        assertEquals(lines, measure(course, 155).first)
        val detail = course.record().detail
        assertNull(detail.action)
        val fields = detail.sections.flatMap { it.fields }.map { it.value }
        assertTrue(course.timeString in fields)
        assertTrue(course.classroom in fields)
    }

    @Test
    fun translatedSchedulesPreserveWeekSegmentsAndNotes() {
        val withNote = course.copy(timeString = course.timeString + "\n实践课另行通知")
        val english = measure(withNote, language = AppLanguage.English).first
        assertEquals(listOf(
            "Wk 1-16 (even) · Wed P7-8",
            "Wk 1-10 · Wed P3-4",
            "Wk 11-16 · Wed P3-4",
            "实践课另行通知",
        ), english.subList(1, 5))
        val traditional = measure(course, language = AppLanguage.TraditionalChinese).first
        assertEquals("1-16雙週 星期三 7-8節", traditional[1])
    }

    @Test
    fun searchAndSelectedCardsPreserveRoomAssignmentsAndOddWeeks() {
        val rooms = "二教(SJ2)501<br/>二教(SJ2)503"
        val time = "1-16单周 星期二 3-4节<br>1-16周 星期一 5-6节"
        val item = course.copy(teacher = "李老师", timeString = time, classroom = rooms)
        val expected = listOf("李老师", "1-16单周 星期二 3-4节 · 二教(SJ2)501", "1-16周 星期一 5-6节 · 二教(SJ2)503")
        assertEquals(expected, measure(item).first)
        assertEquals(expected, measure(item.copy(timeString = null, classroom = null), schedules = listOf(
            SelectableCourse.ClassSchedule(emptyList(), "1-16单周", 2, "3-4", "二教(SJ2)501"),
            SelectableCourse.ClassSchedule(emptyList(), "1-16", 1, "5-6", "二教(SJ2)503"),
        )).first)
    }

    @Test
    fun weekGapsChangesOfRoomAndUnscheduledCoursesArePreserved() {
        val split = course.copy(
            teacher = "李老师", timeString = "1-4周 星期一 1-2节\n6-8周 星期一 1-2节",
            classroom = "一教101\n一教101",
        )
        assertEquals(listOf("李老师", "1-4周 星期一 1-2节", "6-8周 星期一 1-2节", "一教101"), measure(split).first)
        val sharedRoom = split.copy(timeString = "1-16周 星期二 1-2节\n1-16周 星期一 3-4节")
        assertEquals(listOf("李老师", "1-16周 星期二 1-2节", "1-16周 星期一 3-4节", "一教101"), measure(sharedRoom).first)
        val moved = split.copy(classroom = "一教101\n一教102")
        assertEquals(listOf("李老师", "1-4周 星期一 1-2节 · 一教101", "6-8周 星期一 1-2节 · 一教102"), measure(moved).first)
        assertEquals(listOf("李老师"), measure(split.copy(timeString = null, classroom = null)).first)
        val withNote = split.copy(timeString = "1-4周 星期一 1-2节\n实践课另行通知", classroom = null)
        assertEquals(listOf("李老师", "1-4周 星期一 1-2节", "实践课另行通知"), measure(withNote).first)
    }
}
