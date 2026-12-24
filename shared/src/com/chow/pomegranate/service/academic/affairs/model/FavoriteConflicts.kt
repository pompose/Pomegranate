package com.chow.pomegranate.service.academic.affairs.model

internal const val COURSE_TIME_CONFLICT = "与已选课程的上课时间冲突"

private data class Meeting(
    val day: Int,
    val periods: Set<Int>,
    val weeks: List<WeeksRange>,
) {
    fun overlaps(other: Meeting): Boolean =
        day == other.day && periods.any(other.periods::contains) && weeks.any { left ->
            other.weeks.any { right ->
                val first = maxOf(left.range.first, right.range.first)
                // 单双周以两周为周期，只需检查交集起点及下一周。
                first in left && first in right ||
                    first < Int.MAX_VALUE && first + 1 in left && first + 1 in right
            }
        }
}

private val lineBreak = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

private fun String.meetings(): List<Meeting>? {
    val text = replace(lineBreak, "\n").replace("&nbsp;", " ").trim()
    var start = 0
    val result = mutableListOf<Meeting>()
    for (match in meetingPattern.findAll(text)) {
        val prefix = text.substring(start, match.range.first).trim { it.isWhitespace() || it in ";；,，" }
        val weeks = parseCompleteWeekRanges(prefix) ?: return null
        val (weekday, label) = match.destructured
        val periods = label.parseSections().ifEmpty { return null }
        result += Meeting("一二三四五六日".indexOf(weekday.replace('天', '日')) + 1, periods, weeks)
        start = match.range.last + 1
    }
    return result.takeIf { it.isNotEmpty() && text.substring(start).trim(' ', ';', '；').isEmpty() }
}

private fun SelectableCourse.meetings(): List<Meeting>? {
    if (schedules.isNullOrEmpty()) return schedule.meetings()
    return schedules.map { slot ->
        val weeks = slot.weeks.takeIf { it.isNotEmpty() }?.joinToString(",") ?: slot.weekRange
        val ranges = parseCompleteWeekRanges(weeks) ?: return schedule.meetings()
        val periods = slot.sections.parseSections()
        if (slot.dayOfWeek !in 1..7 || periods.isEmpty()) return schedule.meetings()
        Meeting(slot.dayOfWeek, periods, ranges)
    }
}

/** 只推断时间冲突。无法排除冲突时保留教务提示，其他类型的提示始终原样显示。 */
internal class FavoriteConflicts(selected: List<SelectedCourse>) {
    private val occupied = selected.map { it to it.timeString?.meetings() }

    fun resolve(course: SelectableCourse): SelectableCourse {
        val server = course.conflictDescription
        if (!server.isNullOrBlank() && server != COURSE_TIME_CONFLICT) return course
        val meetings = course.meetings() ?: return course
        var complete = true
        for ((other, slots) in occupied) {
            if (other.id.isNotBlank() && other.id == course.id) continue
            if (slots == null || other.id.isBlank() && other.courseId == course.courseId) {
                complete = false
                continue
            }
            if (meetings.any { slots.any(it::overlaps) }) return course.copy(conflictDescription = COURSE_TIME_CONFLICT)
        }
        return if (complete && server == COURSE_TIME_CONFLICT) course.copy(conflictDescription = null) else course
    }
}
