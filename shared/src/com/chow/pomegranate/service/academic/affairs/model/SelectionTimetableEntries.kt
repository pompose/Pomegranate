package com.chow.pomegranate.service.academic.affairs.model

import kotlinx.datetime.DayOfWeek

internal data class SelectionMeeting(
    val day: DayOfWeek, val periods: Set<Int>, val weeks: String, val classroom: String?,
)

internal data class SelectionTimetableEntry(
    val text: String,
    val course: SelectedCourse?,
    val meetings: List<SelectionMeeting> = emptyList(),
) {
    val title: String get() = course?.name ?: text.lineSequence().first()
    val classroom: String?
        get() = meetings.mapNotNull { it.classroom }.distinct().joinToString("\n")
            .ifBlank { course?.classroomSummary }
    val supporting: String?
        get() = classroom ?: text.lines().drop(1).distinct().joinToString("\n").takeIf(String::isNotBlank)
}

private val roomSeparator = Regex("""[\n\r;；,，、]+""")
private val roomSpace = Regex("""[\s\u00a0\u3000]+""")

// 部分页面用空格分隔重复的门牌号，保留「教学楼 A105」这类地点内部的空格。
internal fun String?.selectionRooms(): List<String> =
    orEmpty().split(roomSeparator).map(String::trim).filter { it.isNotBlank() && it != "&nbsp;" }.flatMap { line ->
        val words = line.split(roomSpace)
        if (words.all { word -> word.any(Char::isDigit) }) words else listOf(line)
    }

internal val SelectedCourse.classroomSummary: String?
    get() = classroom.selectionRooms().distinct().joinToString("\n").takeIf(String::isNotBlank)

internal data class SelectionTimetableRow(
    val sections: String,
    val days: List<List<SelectionTimetableEntry>>,
)

/** 以已选明细中的星期、节次定位。网页只提供行标签，或在明细缺失时提供备用内容。 */
internal fun SelectedCourseTimetable?.resolvedRows(selected: List<SelectedCourse>?): List<SelectionTimetableRow> {
    val grid = this?.rows.orEmpty()
    val schedules = selected.orEmpty().distinct().associateWith { it.selectionMeetings() }
    val periods = schedules.values.flatten().flatMap { it.periods }.toSet()
    val labels = grid.map { it.sections }.takeIf { rows ->
        val covered = rows.flatMap { it.parseSections() }
        covered.containsAll(periods) && covered == covered.distinct().sorted()
    } ?: listOf("1-2", "3-4", "5-6", "7-8", "9-10", if (12 in periods) "11-12" else "11")
    val fallback = schedules.filter { (course, meetings) ->
        meetings.isEmpty() && !course.timeString.isNullOrBlank()
    }.keys
    return labels.map { label ->
        val sections = label.parseSections()
        val raw = grid.firstOrNull { it.sections == label }
        SelectionTimetableRow(label, DayOfWeek.entries.map { day ->
            val entries = schedules.mapNotNull { (course, meetings) ->
                val matches = meetings.filter { it.day == day && it.periods.any(sections::contains) }
                if (matches.isEmpty()) null else SelectionTimetableEntry(course.name, course, matches)
            }
            if (selected != null && fallback.isEmpty()) entries
            else {
                val text = raw?.days?.getOrNull(day.ordinal).orEmpty()
                entries + selectionTimetableEntries(text, selected.orEmpty()).distinct()
                    .filter { selected == null || it.course in fallback }
            }
        })
    }
}

/** 保留同一格的多门课；只在唯一匹配已选课程时提供该课程的操作。 */
internal fun selectionTimetableEntries(
    text: String,
    courses: List<SelectedCourse>
): List<SelectionTimetableEntry> {
    fun matches(line: String): List<SelectedCourse> {
        val candidates = courses.filter { course ->
            course.name.isNotBlank() && (line == course.name || line.startsWith(course.name) &&
                    line.getOrNull(course.name.length)?.let { it in " （([【\t" } == true)
        }
        val longest = candidates.maxOfOrNull { it.name.length }
        return candidates.filter { it.name.length == longest }
    }

    val result = mutableListOf<SelectionTimetableEntry>()
    val lines = mutableListOf<String>()
    fun flush() {
        if (lines.isEmpty()) return
        result += SelectionTimetableEntry(
            lines.joinToString("\n"),
            matches(lines.first()).singleOrNull()
        )
        lines.clear()
    }
    text.lines().forEach { raw ->
        val line = raw.trim()
        if (line.isBlank()) flush()
        else {
            if (matches(line).isNotEmpty()) flush()
            lines += line
        }
    }
    flush()
    return result
}

private val sectionPattern = Regex("""\d{1,2}(?:\s*[-－—–,，、]\s*\d{1,2})*""")
private val numberPattern = Regex("""\d+""")
internal val meetingPattern = Regex(
    """(?:星期|周)([一二三四五六日天])\s*第?\s*[\[【]?\s*(${sectionPattern.pattern})\s*[\]】]?\s*节?""",
)

internal fun String.parseSections(): Set<Int> {
    val label = trim().removeSuffix("节").trim()
    if (!sectionPattern.matches(label)) return emptySet()
    val numbers = numberPattern.findAll(label).map { it.value.toInt() }.toList()
    if (numbers.any { it !in 1..12 } || numbers.zipWithNext().any { (a, b) -> a >= b }) return emptySet()
    // 逗号分隔的是明确列出的节次，只有区间才补全中间节次。
    return label.split(',', '，', '、').flatMapTo(linkedSetOf()) { part ->
        val values = numberPattern.findAll(part).map { it.value.toInt() }.toList()
        if (values.size == 2) values.first()..values.last() else values
    }
}

/** 与选课页使用同一份课次，跨行连堂在个人课表只写一次。 */
internal fun SelectedCourseTimetable?.toTimetable(
    entrance: CourseSystemEntrance,
    selected: List<SelectedCourse>,
): Timetable {
    val courses = mutableSetOf<TimetableCourse>()
    for (row in resolvedRows(selected)) {
        val sections = row.sections.parseSections()
        if (sections.isEmpty()) continue
        for ((index, entries) in row.days.withIndex()) {
            for (entry in entries) {
                if (entry.meetings.isEmpty()) {
                    val weeks = entry.text.removePrefix(entry.title).lineSequence()
                        .map { it.trim().removeSurrounding("（", "）").removeSurrounding("(", ")") }
                        .firstOrNull { '周' in it && parseWeekRanges(it).isNotEmpty() }
                    courses += entry.lesson(DayOfWeek.entries[index], sections, weeks.orEmpty())
                }
                for (meeting in entry.meetings) {
                    courses += entry.lesson(meeting.day, meeting.periods, meeting.weeks, meeting.classroom ?: entry.classroom)
                }
            }
        }
    }
    return Timetable(entrance.userId, entrance.semester, courses.toList(), note = null)
}

internal fun String.isSingleMeetingLine(): Boolean = meetingPattern.findAll(this).singleOrNull() != null

private fun SelectedCourse.selectionMeetings(): List<SelectionMeeting> {
    val schedule = timeString.orEmpty()
    val matches = meetingPattern.findAll(schedule).toList()
    // 按全部课次的原始顺序配对。数量不一致时不能推断某次课的具体教室。
    val rooms = classroom.selectionRooms().takeIf { it.size == matches.size }
    var start = 0
    return matches.mapIndexedNotNull { index, match ->
        val weeks = schedule.substring(start, match.range.first).trim { it.isWhitespace() || it in ";；,，" }
        start = match.range.last + 1
        val (weekday, label) = match.destructured
        val periods = label.parseSections()
        if (periods.isEmpty()) return@mapIndexedNotNull null
        val day = DayOfWeek.entries["一二三四五六日".indexOf(weekday.replace('天', '日'))]
        SelectionMeeting(day, periods, weeks.takeIf { parseWeekRanges(it).isNotEmpty() }.orEmpty(), rooms?.get(index))
    }.distinct()
}

private fun SelectionTimetableEntry.lesson(
    day: DayOfWeek, sections: Set<Int>, weeks: String, room: String? = classroom,
) =
    TimetableCourse(
        name = title,
        teacher = course?.teacher?.takeIf(String::isNotBlank),
        weeksString = weeks,
        classroom = room,
        dayOfWeek = day,
        sections = sections,
        isFromSelection = true,
    )
