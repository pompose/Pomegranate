package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.StudyGroup
import com.chow.pomegranate.repository.presetDemoIds
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.component.StudyAcademicProgress
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.component.StudyProgressCourse

internal fun admissionYear(studentId: String?, isDemo: Boolean = false): Int? {
    // 仅内置演示账号使用四位入学年份，普通学号和手动输入的演示学号仍取前两位。
    if (isDemo && studentId != null && studentId in presetDemoIds) return studentId.take(4).toInt()
    val prefix = studentId?.trim()?.take(2) ?: return null
    if (prefix.length != 2 || prefix.any { it !in '0'..'9' }) return null
    return 2000 + prefix.toInt()
}

/** 教务以入学学期为 1。有无法识别的部分时保留完整原文，不猜测范围或学期。 */
internal fun StudyProgressCourse.semesterNumbers(): List<Int> =
    suggestedSemester.split(',', '，', '、').map { part ->
        part.trim().toIntOrNull()?.takeIf { it in 1..99 } ?: return emptyList()
    }.distinct()

internal fun suggestedSemester(year: Int, number: Int): Semester {
    val offset = number - 1
    return Semester(year + offset / 2, Semester.Term.entries[offset % 2])
}

private fun StudyAcademicProgress.withAdmissionYear(year: Int) = copy(courses = courses.map { course ->
    course.copy(suggestedSemesters = course.semesterNumbers().map { suggestedSemester(year, it) })
})

/** 打开详情时再换算，旧的离线快照也可使用，导航状态中不保存学号。 */
internal fun StudyDetailRoute.withSuggestedSemesters(year: Int?): StudyDetailRoute {
    if (year == null) return this
    return copy(academicProgress = academicProgress?.withAdmissionYear(year))
}

/** 只取原始模块，类别是同一批课程的另一种分组。先分配行键，再筛学期。 */
internal class SemesterCourses(groups: List<StudyGroup>, private val year: Int?) {
    private val modules = groups.firstOrNull()?.records.orEmpty()
    // 旧快照可能有编号缺失或重复的课程。无法唯一对应时不标注类别达标。
    private val metCategories = buildMap<StudyProgressCourse, String?> {
        for (category in groups.getOrNull(1)?.records.orEmpty()) {
            for (course in category.detail.academicProgress?.courses.orEmpty()) {
                if (course.completed != false) continue
                val met = category.achievement?.completed == true && !containsKey(course)
                put(course, category.title.takeIf { met })
            }
        }
    }
    private val rawCourses = modules.flatMap { it.detail.academicProgress?.courses.orEmpty() }
    private val numbers = rawCourses.map { it.semesterNumbers() }
    private val rows = rawCourses.mapIndexed { index, course ->
        val converted = if (year == null) course else course.copy(
            suggestedSemesters = numbers[index].map { suggestedSemester(year, it) }
        )
        ProgressCourseRow(index, converted, metCategories[course], numbers[index].minOrNull())
    }
    val semesters = numbers.flatten().distinct().sorted()
    val hasUnspecified = numbers.any { it.isEmpty() }
    val hasUnconfirmed = rawCourses.any { it.needsConfirmation }

    fun numberFor(semester: Semester): Int? =
        if (year == null) null else semesters.firstOrNull { suggestedSemester(year, it) == semester }

    /** null 为全部，0 为未指定学期。即使缺少学号，也可以按教务的学期序号筛选。 */
    fun rows(number: Int?, query: String): List<ProgressCourseRow> {
        val keyword = query.trim()
        return rows.filter { row ->
            row.course.matchesKeyword(keyword) && when (number) {
                null -> true
                0 -> numbers[row.index].isEmpty()
                else -> number in numbers[row.index]
            }
        }
    }
}
