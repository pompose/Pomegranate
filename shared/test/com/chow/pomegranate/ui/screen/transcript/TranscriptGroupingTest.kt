package com.chow.pomegranate.ui.screen.transcript

import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseGrade
import com.chow.pomegranate.service.foundation.Semester
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TranscriptGroupingTest {
    private val current = Semester(2026, Semester.Term.First)
    private fun grade(
        id: String = "CS101",
        name: String = "程序设计",
        score: String = "54",
        term: Semester = current.previous(),
        category: String = "正常考试"
    ) =
        CourseGrade(
            term,
            id,
            name,
            null,
            null,
            score,
            score,
            3.0,
            48.0,
            "考试",
            "必修",
            "专业课",
            null,
            category,
            null,
            null
        )

    @Test
    fun groupsByCodeAndKeepsFailedAndSuccessfulAttemptsAcrossSemesters() {
        val fail = grade()
        val retake =
            grade(name = "程序设计（新名称）", score = "82", term = current, category = "重修")
        val sameNameDifferentCode = grade(id = "CS102", score = "96", term = current)
        val groups = listOf(fail, retake, sameNameDifferentCode).courseGradeGroups(
            "CS101",
            current.toString(),
        )
        assertEquals(1, groups.size)
        assertEquals(listOf(fail, retake), groups.single().attempts.map { it.grade })
        assertEquals(retake.name, groups.single().latest.name)
        val detail = groups.single().detailRoute()
        val history = detail.history.single()
        assertNotEquals(detail.detail.id, history.detail.id)
        assertEquals("82", detail.score)
        assertEquals("54", history.score)
        assertFalse(detail.failed)
        assertTrue(history.failed)
        assertEquals(listOf("成绩构成"), history.detail.sections.map { it.title })
        assertTrue(detail.detail.sections.any { it.title == "课程信息" })
        assertEquals(2, listOf(fail, retake, sameNameDifferentCode).courseGradeGroups().size)
    }

    @Test
    fun failedFilterMatchesNumericAndTextScoresWithoutTreatingPendingAsFailure() {
        listOf("0", "59.5", "59 分", "不合格", "未通过", "缺考").forEach {
            assertTrue(
                grade(
                    score = it
                ).isFailed, it
            )
        }
        listOf(
            "60",
            "60 分",
            "100",
            "及格",
            "合格",
            "通过",
            "待录入",
            "缓考",
            "-1",
            "",
            "优",
            "良",
            "中",
            "优秀"
        ).forEach { assertFalse(grade(score = it).isFailed, it) }
        assertEquals(emptyList(), listOf(grade(score = "90")).courseGradeGroups(failedOnly = true))
    }

    @Test
    fun blankGradeUsesExplicitExamMarksAndDeferredZeroStaysPending() {
        assertTrue(grade(score = "").copy(mark = "缺考").isFailed)
        assertTrue(grade(score = "").copy(note = "缺考").isFailed)
        assertFalse(grade(score = "0").copy(mark = "缓考").isFailed)
        assertFalse(grade(score = "").copy(note = "成绩待公布").isFailed)
    }

    @Test
    fun failedFilterUsesTheLatestAttemptEvenWhenViewingAnOlderSemester() {
        val grades = listOf(
            grade(id = "initial-fail"),
            grade(id = "retake-fail"),
            grade(id = "retake-fail", score = "57", term = current, category = "补考"),
            grade(id = "retake-pass"),
            grade(id = "retake-pass", score = "优", term = current, category = "补考"),
            grade(id = "retake-pending"),
            grade(id = "retake-pending", score = "待录入", term = current, category = "补考"),
        )
        val groups = grades.courseGradeGroups(semester = current.previous().toString(), failedOnly = true)
        assertEquals(mapOf("initial-fail" to "54", "retake-fail" to "57"), groups.associate { it.id to it.latest.score })
        assertEquals(listOf("54", "57"), groups.first { it.id == "retake-fail" }.attempts.map { it.grade.score })
    }

    @Test
    fun semesterDefaultsToCurrentOnlyWhenPresentAndUnknownCodesDoNotMergeUnrelatedCourses() {
        assertNull(listOf(grade()).defaultTranscriptSemester(current))
        assertNull(emptyList<CourseGrade>().defaultTranscriptSemester(current))
        assertEquals(
            current.toString(),
            listOf(grade(term = current)).defaultTranscriptSemester(current)
        )
        val unknown = listOf(grade(id = "", name = "数学"), grade(id = "", name = "英语"))
        assertEquals(2, unknown.courseGradeGroups().size)
        val duplicate = listOf(grade(), grade())
        assertEquals(
            2,
            duplicate.courseGradeGroups().single().attempts.map { it.id }.distinct().size
        )
    }

    @Test
    fun gradePointsUseOverallScoreAndFiveLevelGrades() {
        val scores = mapOf(
            "0" to 0.0, "59.9" to 0.0, "60 分" to 1.0, "71" to 2.1, "85.5" to 3.55,
            "90" to 4.0, "91" to 4.1, "100" to 5.0, "优" to 4.5, "优秀" to 4.5,
            "良" to 3.5, "良好" to 3.5, "中" to 2.5, "中等" to 2.5, "及格" to 1.5,
            "不及格" to 0.0, "旷考" to 0.0, "作弊" to 0.0,
        )
        for ((score, expected) in scores) {
            val item = grade(score = score).copy(finalScore = "99")
            assertEquals(expected, item.gradePoint, score)
            assertEquals(expected == 0.0, item.isFailed, score)
        }
        assertEquals(0.0, grade(score = "").copy(mark = "缺考").gradePoint)
        assertNull(grade(score = "0").copy(mark = "缓考").gradePoint)
        assertEquals("3.55", grade(score = "85.5").gradePoint?.formatGpa(singleCourse = true))
    }

    @Test
    fun trendPreservesSemesterPositionsAndSplitsLinesAtMissingGrades() {
        val model = semesterTrendModel(listOf(null, 3.2, 3.8, null, null, 0.0, null, 4.0, 5.0))
        assertEquals(
            listOf(listOf(1.0 to 3.2, 2.0 to 3.8), listOf(5.0 to 0.0), listOf(7.0 to 4.0, 8.0 to 5.0)),
            model.series.map { series -> series.map { it.x to it.y } },
        )
    }

    @Test
    fun trendKeepsSmallChangesInPerspectiveAndFitsTheFivePointScale() {
        assertEquals(listOf(4.0, 3.5, 3.0), trendScale(listOf(3.48, 3.51)))
        assertEquals(listOf(4.0, 3.5, 3.0, 2.5), trendScale(listOf(3.09, 3.22, 3.58)))
        assertEquals(listOf(1.0, 0.5, 0.0), trendScale(listOf(0.0, 0.0)))
        assertEquals(listOf(5.0, 4.5, 4.0), trendScale(listOf(5.0, 5.0)))
        assertEquals(listOf(5.0, 2.5, 0.0), trendScale(listOf(5.0, 3.2, 0.0)))
    }

    @Test
    fun weightsAllGradedCoursesIncludingFailuresAndRoundsOnlyForDisplay() {
        val grades = listOf(
            grade("a", score = "85").copy(credits = 4.0),
            grade("b", score = "90"),
            grade("c", score = "75").copy(credits = 2.0),
            grade("d", score = "优秀").copy(credits = 1.0),
        )
        val gpa = grades.courseGradeGroups().estimateGpa()
        assertEquals(TranscriptGpa(3.55, 10.0, 4, 0), gpa)
        val withFailure = (grades + grade("e", score = "不及格").copy(credits = 0.5))
            .courseGradeGroups().estimateGpa()
        assertEquals(35.5 / 10.5, withFailure.average)
        assertEquals("3.38", withFailure.average?.formatGpa())
        assertEquals("3.40", 3.395.formatGpa())
    }

    @Test
    fun makeupsAndRetakesCountOnceWithinTheRequestedScope() {
        val initial = grade()
        val makeup = grade(score = "74", category = "补考")
        val sameTermRetake = grade(score = "100", category = "重修")
        assertEquals(TranscriptGpa(2.4, 3.0, 1, 0), listOf(makeup, initial).courseGradeGroups().estimateGpa())
        assertEquals(
            TranscriptGpa(5.0, 3.0, 1, 0),
            listOf(sameTermRetake, initial, makeup.copy(score = "57")).courseGradeGroups().estimateGpa(),
        )
        val retake = grade(term = current, score = "77", category = "重修")
        val groups = listOf(retake, initial, makeup.copy(score = "57")).courseGradeGroups()
        assertEquals(TranscriptGpa(0.0, 3.0, 1, 0), groups.estimateGpa(current.previous().toString()))
        assertEquals("57", groups.single().gpaGrade(current.previous().toString())?.grade?.score)
        val cumulative = groups.estimateGpa()
        assertEquals(2.7, assertNotNull(cumulative.average), absoluteTolerance = 1e-12)
        assertEquals("2.70", cumulative.average.formatGpa())
        assertEquals(3.0, cumulative.credits)
        assertEquals(1, cumulative.courseCount)
        assertEquals(cumulative, groups.estimateGpa(current.toString()))
        assertEquals(3, groups.single().attempts.size)
    }

    @Test
    fun detailMarksOnlyTheHistoricalAttemptUsedForTheSelectedGpa() {
        val original = grade()
        val makeup = grade(score = "57", category = "补考")
        val retake = grade(term = current, score = "76", category = "重修")
        val group = listOf(retake, makeup, original).courseGradeGroups().single()
        val old = group.detailRoute(current.previous().toString())
        assertEquals("76", old.score)
        assertEquals(listOf("57", "54"), old.history.map { it.score })
        assertEquals(listOf(GpaScope.Semester, null), old.history.map { it.gpaScope })
        assertTrue(group.detailRoute(current.toString()).history.all { it.gpaScope == null })
        assertTrue(group.detailRoute().history.all { it.gpaScope == null })

        val pending = listOf(original, makeup, retake.copy(score = "待录入")).courseGradeGroups().single()
        assertEquals(listOf(GpaScope.Cumulative, null), pending.detailRoute().history.map { it.gpaScope })
        assertTrue(pending.detailRoute(current.toString()).history.all { it.gpaScope == null })
    }

    @Test
    fun skipsUnknownOrUnweightedGradesWithoutInventingAZeroAverage() {
        val unknown = listOf("", "待录入", "缓考", "合格", "不合格", "通过", "未通过", "-1", "101", "NaN")
        val grades = unknown.mapIndexed { index, score -> grade("u$index", score = score) } +
            listOf(0.0, -1.0, Double.NaN).mapIndexed { index, credits -> grade("c$index").copy(credits = credits) }
        assertEquals(TranscriptGpa(null, 0.0, 0, grades.size), grades.courseGradeGroups().estimateGpa())
        val pending = grade(term = current, score = "待录入", category = "重修")
        val groups = listOf(grade(), pending).courseGradeGroups()
        assertEquals(TranscriptGpa(0.0, 3.0, 1, 0), groups.estimateGpa())
        assertEquals(TranscriptGpa(null, 0.0, 0, 1), groups.estimateGpa(current.toString()))
    }

    @Test
    fun demoIncludesCurrentSemesterFailuresAndSeparateRetakeDetails() = runTest {
        val grades = MockAcademicAffairs(0, 0).enrollment.getCourseTranscript().items
        assertEquals(Semester.now().toString(), grades.defaultTranscriptSemester())
        assertEquals(
            setOf("优", "良", "中"),
            grades.map { it.score }.filter { it.toDoubleOrNull() == null }.toSet(),
        )
        val groups = grades.courseGradeGroups()
        val sample = groups.single { it.id == "DEMO1" }.detailRoute()
        assertEquals("76", sample.score)
        val breakdown = sample.detail.sections.single { it.title == "成绩构成" }
        assertEquals(listOf("绩点", "平时成绩", "实验成绩", "期末成绩"), breakdown.fields.map { it.label })
        assertEquals("2.6", breakdown.fields.first().value)
        assertTrue(sample.history.all { it.detail.sections.first().fields.first().value == "0.0" })
        assertEquals("88", breakdown.fields.single { it.label == "实验成绩" }.value)
        assertEquals(listOf("57", "54"), sample.history.map { it.score })
        assertTrue(groups.any { it.attempts.any { a -> a.grade.isFailed } && it.attempts.any { a -> !a.grade.isFailed } })
        assertTrue(groups.any { it.attempts.size == 2 && it.attempts.all { a -> a.grade.isFailed } })
    }
}
