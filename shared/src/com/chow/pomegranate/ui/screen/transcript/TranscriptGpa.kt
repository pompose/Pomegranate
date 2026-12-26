package com.chow.pomegranate.ui.screen.transcript

import com.chow.pomegranate.service.academic.affairs.model.CourseGrade
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** 《广东财经大学普教本科生成绩管理办法》第七至九条。正考、补考和重修均用实际总评。 */
internal val CourseGrade.gradePoint: Double?
    get() {
        val value = score.trim()
        if (value == "缓考" || mark?.trim() == "缓考") return null
        return when (value) {
            "优", "优秀" -> 4.5
            "良", "良好" -> 3.5
            "中", "中等" -> 2.5
            "及格" -> 1.5
            "合格", "通过", "不合格", "未通过", "不通过" -> null
            else -> {
                if (isFailed) return 0.0
                val total = value.removeSuffix("分").trimEnd().toDoubleOrNull() ?: return null
                if (total in 60.0..100.0) (total - 50) / 10 else null
            }
        }
    }

@Serializable
internal data class TranscriptGpa(
    val average: Double?,
    val credits: Double,
    val courseCount: Int,
    val excludedCount: Int,
)

internal data class GpaGrade(val grade: CourseGrade, val points: Double, val attemptId: String)

/**
 * 校方未明确多次考试的去重方式。估算时在指定范围内每门课只取最近一次可折算的总评，
 * 以免跨学期重修改变原学期的估算值，或待录入记录抹掉已有成绩。
 */
internal fun CourseGradeGroup.gpaGrade(semester: String?): GpaGrade? {
    for (attempt in attempts.asReversed()) {
        val grade = attempt.grade
        if (semester != null && grade.semester.toString() != semester) continue
        if (!grade.credits.isFinite() || grade.credits <= 0) continue
        val points = grade.gradePoint ?: continue
        return GpaGrade(grade, points, attempt.id)
    }
    return null
}

internal fun List<CourseGradeGroup>.estimateGpa(semester: String? = null): TranscriptGpa {
    var total = 0.0
    var credits = 0.0
    var included = 0
    var excluded = 0
    for (group in this) {
        val counted = group.gpaGrade(semester)
        if (counted == null) {
            if (semester == null || group.attempts.any { it.grade.semester.toString() == semester }) {
                excluded++
            }
            continue
        }
        val (grade, points) = counted
        total += points * grade.credits
        credits += grade.credits
        included++
    }
    return TranscriptGpa(if (credits > 0) total / credits else null, credits, included, excluded)
}

/** 只在展示时舍入。单科保留至少一位小数，平均绩点固定两位。 */
internal fun Double.formatGpa(singleCourse: Boolean = false): String {
    val hundredths = (this * 100 + 1e-9).roundToInt()
    val fraction = (hundredths % 100).toString().padStart(2, '0')
    return "${hundredths / 100}.${if (singleCourse) fraction.removeSuffix("0") else fraction}"
}
