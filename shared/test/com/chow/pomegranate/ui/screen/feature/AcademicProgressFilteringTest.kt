package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.DEFAULT_DEMO_ID
import com.chow.pomegranate.repository.StudyGroup
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.component.*
import kotlinx.serialization.json.Json
import kotlin.test.*

class AcademicProgressFilteringTest {
    private val courses = listOf(
        StudyProgressCourse("CS101", "程序设计", "必修", 3.0, 3.0, "1,2", "免修审核通过"),
        StudyProgressCourse("CS102", "数据结构", "必修", 4.0, 2.0, "3", null),
        StudyProgressCourse("CS103", "音乐鉴赏", "选修", 2.0, null, "4", null),
    )
    private val detail = StudyAcademicProgress(5.0, 9.0, courses)

    @Test
    fun semesterNumbersCountFromAdmissionAndKeepTheOriginalText() {
        val raw = listOf("1", "2", "3", "1, 2，3、4", "0", "1,未知", "", "2024-2025-1")
        val route = StudyDetailRoute("progress", "专业课", academicProgress = detail.copy(
            courses = raw.map { courses.first().copy(suggestedSemester = it) }
        ))
        val converted = route.withSuggestedSemesters(admissionYear("21000001"))
        val result = assertNotNull(converted.academicProgress).courses
        val semesters = listOf(
            Semester(2021, Semester.Term.First), Semester(2021, Semester.Term.Second),
            Semester(2022, Semester.Term.First), Semester(2022, Semester.Term.Second),
        )
        assertEquals(raw, result.map { it.suggestedSemester })
        assertEquals(semesters.take(3), result.take(3).map { it.suggestedSemesters.single() })
        assertEquals(semesters, result[3].suggestedSemesters)
        assertTrue(result.drop(4).all { it.suggestedSemesters.isEmpty() })
        for (id in listOf(null, "", "2", "2x100")) assertEquals(route, route.withSuggestedSemesters(admissionYear(id)))
        val saved = Json.encodeToString(converted)
        assertFalse(saved.contains("21000001"))
        assertEquals(converted, Json.decodeFromString<StudyDetailRoute>(saved))
    }

    @Test
    fun currentSemesterMatchesOnlyOfferedTermsFromAdmission() {
        val route = StudyDetailRoute("module", "专业课", academicProgress = detail)
        val groups = listOf(StudyGroup("模块总览", listOf(StudyRecord("module", "专业课", detail = route))))
        val catalog = SemesterCourses(groups, admissionYear("21000001"))
        val first = Semester(2021, Semester.Term.First)
        assertEquals(1, catalog.numberFor(first))
        assertEquals(2, catalog.numberFor(first.next()))
        assertEquals(3, catalog.numberFor(Semester(2022, Semester.Term.First)))
        assertNull(catalog.numberFor(first.previous()))
        assertNull(catalog.numberFor(Semester(2023, Semester.Term.First)))
        assertNull(SemesterCourses(groups, null).numberFor(first))
        assertEquals(2020, admissionYear(DEFAULT_DEMO_ID))
        assertEquals(2025, admissionYear(DEFAULT_DEMO_ID, isDemo = true))
        assertEquals(2021, admissionYear("21000001", isDemo = true))
    }

    @Test
    fun exemptionWithNoAwardedCreditsNeedsConfirmation() {
        val pending = courses[1].copy(earnedCredits = 0.0, exemption = "免修审核中")
        val progress = detail.copy(courses = listOf(pending))
        assertTrue(progress.filteredCourses("", ProgressCourseFilter.Incomplete).isEmpty())
        assertEquals(pending, progress.filteredCourses("", ProgressCourseFilter.Unknown).single().course)
    }

    @Test
    fun completionDistinguishesPartialAndUnknownCredits() {
        assertEquals(listOf(true, false, null), courses.map { it.completed })
        assertEquals(
            listOf(courses[0]),
            detail.filteredCourses("", ProgressCourseFilter.Complete).map { it.course })
        assertEquals(
            listOf(courses[1]),
            detail.filteredCourses("", ProgressCourseFilter.Incomplete).map { it.course })
        assertEquals(
            listOf(courses[2]),
            detail.filteredCourses("", ProgressCourseFilter.Unknown).map { it.course })
    }

    @Test
    fun searchUsesNameNumberAndAttributeTogetherWithCompletionFilter() {
        assertEquals(
            listOf(courses[1]),
            detail.filteredCourses(" cs102 ", ProgressCourseFilter.All).map { it.course })
        assertEquals(2, detail.filteredCourses("必修", ProgressCourseFilter.All).size)
        assertEquals(
            listOf(courses[1]),
            detail.filteredCourses("数据", ProgressCourseFilter.Incomplete).map { it.course })
        assertTrue(detail.filteredCourses("CS101", ProgressCourseFilter.Incomplete).isEmpty())
    }

    @Test
    fun expandedRowsKeepIdentityWhenFilteredEvenWithMissingOrDuplicateCodes() {
        val duplicate = detail.copy(courses = courses.map { it.copy(id = "") })
        val all = duplicate.filteredCourses("", ProgressCourseFilter.All)
        val subset = duplicate.filteredCourses("数据", ProgressCourseFilter.All)
        assertEquals(all[1].key, subset.single().key)
        assertEquals(3, all.map { it.key }.distinct().size)
    }

    @Test
    fun overviewDoesNotInventMissingRequirementsAndRemainingCreditsNeverGoNegative() {
        assertNull(StudyAchievement(null, 9.0, "学分").completed)
        assertNull(StudyAchievement(5.0, null, "学分").remaining)
        assertEquals(4.0, StudyAchievement(5.0, 9.0, "学分").remaining)
        assertEquals(0.0, StudyAchievement(12.0, 9.0).remaining)
    }
}
