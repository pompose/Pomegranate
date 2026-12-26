package com.chow.pomegranate.ui.screen.transcript

import com.chow.pomegranate.service.academic.affairs.model.CourseGrade
import com.chow.pomegranate.service.foundation.Semester

internal data class GradeAttempt(val id: String, val grade: CourseGrade)

internal data class CourseGradeGroup(
    val id: String,
    val attempts: List<GradeAttempt>,
    val selectedSemester: String? = null,
) {
    // 保留所有考试用于详情和绩点，列表、未通过筛选和详情主记录共用同一次考试。
    val displayed: GradeAttempt = if (selectedSemester == null) attempts.last()
    else attempts.last { it.grade.semester.toString() == selectedSemester }

    val latest: CourseGrade get() = attempts.last().grade
}

private val failingGradeLabels = setOf(
    "不及格", "不合格", "未通过", "不通过", "缺考", "旷考", "取消考试资格", "违纪", "作弊", "违纪作弊",
)

/** 优先使用总评。缺考可能只出现在成绩标识或备注中，缓考标识表示尚未参加该次考核。 */
internal val CourseGrade.isFailed: Boolean
    get() {
        val value = score.trim()
        val gradeMark = mark.orEmpty().trim()
        if (value == "缓考" || gradeMark == "缓考") return false
        val numericScore = value.removeSuffix("分").trimEnd().toDoubleOrNull()
        return when {
            numericScore != null -> numericScore in 0.0..<60.0
            value.isBlank() -> gradeMark in failingGradeLabels || note.orEmpty().trim() in failingGradeLabels
            else -> value in failingGradeLabels
        }
    }

internal fun List<CourseGrade>.defaultTranscriptSemester(current: Semester = Semester.now()): String? =
    current.toString().takeIf { term -> any { it.semester.toString() == term } }

/** 先按课程编号整合，再筛选课程，始终保留该课程的完整考试历史。 */
internal fun List<CourseGrade>.courseGradeGroups(
    keyword: String = "",
    semester: String? = null,
    failedOnly: Boolean = false
): List<CourseGradeGroup> {
    val occurrences = mutableMapOf<String, Int>()
    val attempts = map { grade ->
        val base =
            "${grade.courseId.ifBlank { "name:${grade.name}" }}:${grade.semester}:${grade.examCategory}"
        val occurrence = occurrences.getOrElse(base) { 0 }
        occurrences[base] = occurrence + 1
        GradeAttempt("$base:$occurrence", grade)
    }
    val groups = attempts.groupBy { it.grade.courseId.trim().ifBlank { "name:${it.grade.name}" } }
        .map { (id, records) ->
            CourseGradeGroup(id, records.sortedWith(compareBy<GradeAttempt> { it.grade.semester }
                .thenBy {
                    when {
                        "重" in it.grade.examCategory -> 2
                        "补" in it.grade.examCategory -> 1
                        else -> 0
                    }
                }))
        }
        .sortedByDescending { it.latest.semester }
    if (keyword.isBlank() && semester == null && !failedOnly) return groups
    return groups.filterCourses(keyword, semester, failedOnly)
}

internal fun List<CourseGradeGroup>.filterCourses(
    keyword: String,
    semester: String?,
    failedOnly: Boolean,
): List<CourseGradeGroup> = mapNotNull { group ->
    val scoped = if (semester == null) group.attempts else group.attempts.filter {
        it.grade.semester.toString() == semester
    }
    if (scoped.isEmpty() || failedOnly && !scoped.last().grade.isFailed) return@mapNotNull null
    if (keyword.isNotBlank() && scoped.map { it.grade }.filterCourseGradesByKeyword(keyword).isEmpty()) {
        return@mapNotNull null
    }
    if (group.selectedSemester == semester) group else group.copy(selectedSemester = semester)
}
