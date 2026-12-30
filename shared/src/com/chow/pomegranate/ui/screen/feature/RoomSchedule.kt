package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.MAX_ACADEMIC_WEEK
import com.chow.pomegranate.repository.gdufeClassroomAliases
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.academic.affairs.model.WeeksRange
import com.chow.pomegranate.service.academic.affairs.model.parseCompleteWeekRanges
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.screen.campusmap.campusInLocation
import com.chow.pomegranate.ui.screen.main.timetable.sectionTimeRanges
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

internal data class TeachingRoom(val campus: Campus, val building: String, val number: String) {
    val label get() = building + number
}

private val roomPattern = Regex(
    """^(广州|佛山|三水)?(?:校区)?(SS1|.+?)[-－]?([A-Za-z]?\d{3,4}[A-Za-z]?)(?:室|教室)?(?:[（－-](.+))?$""",
)
private val buildingCode = Regex("""（([A-Z]{2,4}\d{0,2})）$""")
private val spaces = Regex("""[\s　]+""")
private val foshanBuildingCodes = mapOf(
    "SJ1" to "励学楼", "SJ2" to "笃行楼", "SJ3" to "厚德楼", "SS1" to "拓新楼", "SS" to "拓新楼",
)

private data class RoomBuilding(val campus: Campus, val name: String, val aliases: Set<String> = emptySet())

// 校园地图中有些楼没有简称。广州的实验楼与佛山拓新楼的别名重名。
private val teachingBuildings = gdufeClassroomAliases.map { rule ->
    val campus = if (rule.campus == "佛山校区") Campus.Foshan else Campus.Canton
    RoomBuilding(campus, rule.source.substringBefore('（'), setOf(rule.source, rule.replacement))
} + listOf(
    RoomBuilding(Campus.Canton, "实验楼"),
    RoomBuilding(Campus.Foshan, "厚德楼"),
    RoomBuilding(Campus.Foshan, "同心楼"),
)

private data class RoomLocation(val candidates: List<TeachingRoom>, val dedicated: Boolean)

private fun roomLocation(raw: String): RoomLocation? {
    val text = raw.replace(spaces, "").replace('(', '（').replace(')', '）')
    val (prefix, rawName, number, detail) = roomPattern.matchEntire(text)?.destructured ?: return null
    val codedBuilding = buildingCode.find(rawName)?.let { foshanBuildingCodes[it.groupValues[1]] }
    val name = when (rawName) {
        "SS1", "（SS1）" -> "拓新楼"
        else -> rawName.replace(buildingCode, "")
    }
    val campus = when (prefix) {
        "广州" -> Campus.Canton
        "佛山", "三水" -> Campus.Foshan
        else -> null
    }
    // 原始课表先按明确校区、楼号限定范围，再优先匹配正式楼名。佛山的显示简称“实验楼”不能覆盖广州的正式楼名。
    val buildings = teachingBuildings.filter {
        when {
            campus != null -> it.campus == campus
            codedBuilding != null -> it.name == codedBuilding
            else -> true
        }
    }
    val candidates = buildings.filter { it.name == name }.ifEmpty {
        buildings.filter { name in it.aliases }
    }.map { TeachingRoom(it.campus, it.name, number.uppercase()) }
    val dedicated = when (detail.removeSuffix("）")) {
        "", "教室", "普通教室", "多媒体教室" -> false
        "创新创业智慧型教室" -> name != "实验楼" || number != "315"
        else -> true
    }
    return RoomLocation(candidates, dedicated)
}

internal data class RoomMeeting(
    val course: TimetableCourse,
    val weeks: List<WeeksRange>?,
    val ambiguousRoom: Boolean = false,
) {
    val validSections = course.sections.isNotEmpty() && course.sections.all { it in 1..12 }
    val uncertain get() = ambiguousRoom || weeks == null || !validSections

    fun applies(week: Int) = weeks?.any { week in it } ?: true
}

internal enum class RoomAccessNote { Events, SpecializedRooms }

internal data class RoomSchedule(
    val room: TeachingRoom,
    val meetings: List<RoomMeeting>,
) {
    val accessNote = when {
        room.campus == Campus.Foshan -> when (room.building) {
            "厚德楼", "同心楼" -> RoomAccessNote.Events
            "拓新楼" -> RoomAccessNote.SpecializedRooms
            else -> null
        }
        room.building == "实验楼" -> RoomAccessNote.SpecializedRooms
        else -> null
    }

    fun on(week: Int, day: DayOfWeek) = meetings.filter { it.course.dayOfWeek == day && it.applies(week) }
}

internal fun CourseTimetable.roomSchedules(): List<RoomSchedule> {
    val rooms = mutableMapOf<TeachingRoom, MutableList<RoomMeeting>>()
    val ambiguous = mutableMapOf<TeachingRoom, MutableList<RoomMeeting>>()
    val dedicated = mutableSetOf<TeachingRoom>()
    for (course in courses) {
        val location = course.classroom ?: continue
        val meeting = RoomMeeting(course, parseCompleteWeekRanges(course.weeksString))
        val known = mutableSetOf<TeachingRoom>()
        location.split('\n', ',', '，', '、', '/', ';', '；').forEach { raw ->
            val (candidates, special) = roomLocation(raw) ?: return@forEach
            // 同一房间有时只写门牌。明确标注用途的房间整学期排除，不跨校区排除同号房。
            if (special) {
                candidates.singleOrNull()?.let { dedicated.add(it) }
            } else if (candidates.size == 1) {
                known.add(candidates.single())
            } else {
                // 仅有楼名简称和房号时不能新增教室。校区有歧义的排课在两边都不能报无课。
                candidates.forEach { room ->
                    ambiguous.getOrPut(room) { mutableListOf() }.add(meeting.copy(ambiguousRoom = true))
                }
            }
        }
        known.forEach { rooms.getOrPut(it) { mutableListOf() }.add(meeting) }
    }
    return rooms.filterKeys { it !in dedicated }.map { (room, meetings) ->
        RoomSchedule(room, (meetings + ambiguous[room].orEmpty()).sortedBy { it.course.sections.minOrNull() })
    }.sortedBy { it.room.label }
}

internal enum class RoomSlot { Free, Occupied, Unknown }

internal data class RoomDay(val schedule: RoomSchedule, val slots: List<RoomSlot>) {
    fun statusRanges(): List<IntRange> = buildList {
        var start = 1
        for (end in 1..slots.size) {
            val beforeBreak = (end == 4 || end == 8) && slots[end - 1] != RoomSlot.Free
            if (end == slots.size || beforeBreak || slots[end - 1] != slots[end]) {
                add(start..end)
                start = end + 1
            }
        }
    }

    fun freeThrough(start: Int): Int {
        val next = (start..slots.size).firstOrNull { slots[it - 1] != RoomSlot.Free }
        return next?.minus(1) ?: slots.size
    }
}

internal fun RoomSchedule.day(week: Int, day: DayOfWeek): RoomDay {
    val slots = MutableList(12) { RoomSlot.Free }
    for (meeting in on(week, day)) {
        val status = if (meeting.uncertain) RoomSlot.Unknown else RoomSlot.Occupied
        for (section in if (meeting.validSections) meeting.course.sections else 1..12) {
            if (slots[section - 1] != RoomSlot.Occupied) slots[section - 1] = status
        }
    }
    return RoomDay(this, slots)
}

internal fun matchingRoomDays(
    campusRooms: List<RoomSchedule>,
    query: RoomQuery,
): List<RoomDay> {
    if (query.week !in 1..MAX_ACADEMIC_WEEK || query.start !in 1..12 || query.end !in query.start..12) {
        return emptyList()
    }
    return campusRooms.asSequence()
        .filter { it.room.campus == query.campus }
        .filter { query.building == null || it.room.building == query.building }
        .map { it.day(query.week, query.day) }
        .filter { !query.onlyFree || it.freeThrough(query.start) >= query.end }
        .sortedByDescending { it.freeThrough(query.start) }
        .toList()
}

// 只在整段无结果时使用。不可把不同教室的空档拼成一个连续时段。
internal fun shorterRoomQuery(
    days: List<RoomDay>,
    query: RoomQuery,
    windows: List<IntRange>?,
    firstRemaining: Int,
): RoomQuery? {
    val candidates = windows ?: listOf(query.start..query.end)
    var best: RoomQuery? = null
    for (start in maxOf(query.start, firstRemaining)..query.end) {
        val window = candidates.firstOrNull { start in it } ?: continue
        val through = days.maxOfOrNull { it.freeThrough(start) } ?: return null
        val end = minOf(through, window.last, query.end)
        if (end < start) continue
        if (best == null || end - start > best.end - best.start) best = query.copy(start = start, end = end)
    }
    return best?.takeUnless { it == query }
}

internal data class RoomPersonalSchedule(
    val courses: List<TimetableCourse>,
    val exams: List<CourseExam>,
)

internal data class RoomDate(val date: LocalDate, val week: Int)

// 月历和快捷日期共用同一份学期、教学周边界。
internal fun roomCalendarDates(today: LocalDate, week: Int): List<RoomDate> {
    if (week !in 1..MAX_ACADEMIC_WEEK) return emptyList()
    val todayIndex = (week - 1) * 7 + today.dayOfWeek.ordinal
    val term = Semester.at(today)
    return (0 until MAX_ACADEMIC_WEEK * 7).mapNotNull { index ->
        val date = today.plus(index - todayIndex, DateTimeUnit.DAY)
        if (Semester.at(date) == term) RoomDate(date, index / 7 + 1) else null
    }
}

internal fun RoomQuery.onDate(value: RoomDate) = copy(week = value.week, day = value.date.dayOfWeek)

internal fun roomDateChoices(today: LocalDate, week: Int): List<RoomDate> {
    if (week !in 1..MAX_ACADEMIC_WEEK) return emptyList()
    val remaining = (MAX_ACADEMIC_WEEK - week + 1) * 7 - today.dayOfWeek.ordinal
    return List(minOf(3, remaining)) { offset ->
        RoomDate(today.plus(offset, DateTimeUnit.DAY), week + (today.dayOfWeek.ordinal + offset) / 7)
    }.takeWhile { Semester.at(it.date) == Semester.at(today) }
}

internal fun RoomQuery.date(today: LocalDate, currentWeek: Int): LocalDate? {
    if (week !in 1..MAX_ACADEMIC_WEEK || currentWeek !in 1..MAX_ACADEMIC_WEEK) return null
    val offset = (week - currentWeek) * 7 + day.ordinal - today.dayOfWeek.ordinal
    return today.plus(offset, DateTimeUnit.DAY).takeIf { Semester.at(it) == Semester.at(today) }
}

// null 表示没有可信课表，空列表表示当天没有可确认的空档。课间考试也会打断连续自习。
internal fun EmptyRoomsState.studyWindows(query: RoomQuery, today: LocalDate): List<IntRange>? {
    val plan = personal ?: return null
    if (query.week !in 1..MAX_ACADEMIC_WEEK || plan.courses.isEmpty()) return null
    val date = query.date(today, week)
    if (date == null && (week != 0 || plan.exams.isNotEmpty())) return null

    val times = sectionTimeRanges(query.campus).map { (start, end) -> LocalTime.parse(start) to LocalTime.parse(end) }
    val blocked = mutableSetOf<Int>()
    val breaks = mutableSetOf<Int>()
    fun block(from: LocalTime, until: LocalTime) {
        times.forEachIndexed { index, (start, end) ->
            if (from < end && start < until) blocked += index + 1
            if (index > 0 && from < start && times[index - 1].second < until) breaks += index
        }
    }

    for (course in plan.courses) {
        if (course.dayOfWeek != query.day) continue
        val meeting = RoomMeeting(course, parseCompleteWeekRanges(course.weeksString))
        if (!meeting.applies(query.week)) continue
        if (!meeting.validSections) return emptyList()
        // 未知周次按可能有课处理。跨校区时还需避开不同作息造成的实际时间重叠。
        blocked += course.sections
        val site = course.classroom?.let { location ->
            campusInLocation(location) ?: roomLocation(location)?.candidates?.singleOrNull()?.campus
        } ?: campus
        if (site != query.campus) {
            val schedule = sectionTimeRanges(site)
            for (section in course.sections) {
                val (start, end) = schedule[section - 1]
                block(LocalTime.parse(start), LocalTime.parse(end))
            }
        }
    }
    for (exam in plan.exams) {
        if (date == null || date !in exam.startTime.date..exam.endTime.date) continue
        val from = if (date == exam.startTime.date) exam.startTime.time else LocalTime(0, 0)
        val until = if (date == exam.endTime.date) exam.endTime.time else LocalTime(23, 59)
        block(from, until)
    }
    return buildList {
        var start = 1
        for (section in 1..12) {
            if (section in blocked) start = section + 1
            else if (section == 12 || section in breaks || section + 1 in blocked) {
                add(start..section)
                start = section + 1
            }
        }
    }
}

internal fun RoomQuery.firstRemaining(today: LocalDate, currentWeek: Int, time: LocalTime): Int {
    if (date(today, currentWeek) != today) return 1
    return sectionTimeRanges(campus).takeWhile { time >= LocalTime.parse(it.second) }.size + 1
}

internal fun EmptyRoomsState.suggestRoomQuery(query: RoomQuery, now: LocalDateTime): RoomQuery {
    val first = query.firstRemaining(now.date, week, now.time)
    val window = studyWindows(query, now.date)?.firstOrNull { it.last >= first }
    val start = maxOf(first, window?.first ?: 1).coerceAtMost(12)
    return query.copy(start = start, end = start)
}

internal fun initialRoomQuery(state: EmptyRoomsState, now: LocalDateTime): RoomQuery {
    val today = RoomQuery(state.campus, state.week, now.dayOfWeek, 1, 1, true)
    if (today.firstRemaining(now.date, state.week, now.time) > 12) {
        roomDateChoices(now.date, state.week).getOrNull(1)?.let { tomorrow ->
            return state.suggestRoomQuery(today.copy(week = tomorrow.week, day = tomorrow.date.dayOfWeek), now)
        }
    }
    return state.suggestRoomQuery(today, now)
}
