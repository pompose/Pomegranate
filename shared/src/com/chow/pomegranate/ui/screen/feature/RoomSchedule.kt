package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.gdufeClassroomAliases
import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.academic.affairs.model.WeeksRange
import com.chow.pomegranate.service.academic.affairs.model.parseCompleteWeekRanges
import com.chow.pomegranate.service.foundation.Campus
import kotlinx.datetime.DayOfWeek

internal data class TeachingRoom(val campus: Campus, val building: String, val number: String) {
    val label get() = building + number
}

private val roomPattern = Regex("""^(广州|佛山)?(?:校区)?(.+?)[-－]?([A-Za-z]?\d{3,4}[A-Za-z]?)(?:室|教室)?$""")
private val buildingCode = Regex("""（([A-Z]{2,4}\d{0,2})）$""")
private val spaces = Regex("""[\s　]+""")
private val teachingBuildings = gdufeClassroomAliases.filterNot { it.source == "拓新楼" }

private fun roomCandidates(raw: String): List<TeachingRoom> {
    val text = raw.replace(spaces, "").replace('(', '（').replace(')', '）')
    val (prefix, rawName, number) = roomPattern.matchEntire(text)?.destructured ?: return emptyList()
    val code = buildingCode.find(rawName)?.groupValues?.get(1)
    val name = rawName.replace(buildingCode, "")
    val campusName = when {
        prefix.isNotEmpty() -> prefix + "校区"
        code == "SJ1" || code == "SJ2" -> "佛山校区"
        else -> null
    }
    return teachingBuildings.filter {
        (campusName == null || it.campus == campusName) &&
            (name == it.source || name == it.source.substringBefore('（') || name == it.replacement)
    }.map { rule ->
        val campus = if (rule.campus == "佛山校区") Campus.Foshan else Campus.Canton
        TeachingRoom(campus, rule.source.substringBefore('（'), number.uppercase())
    }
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

internal data class RoomSchedule(val room: TeachingRoom, val meetings: List<RoomMeeting>) {
    fun on(week: Int, day: DayOfWeek) = meetings.filter { it.course.dayOfWeek == day && it.applies(week) }
}

internal fun CourseTimetable.roomSchedules(): List<RoomSchedule> {
    val rooms = mutableMapOf<TeachingRoom, MutableList<RoomMeeting>>()
    val ambiguous = mutableMapOf<TeachingRoom, MutableList<RoomMeeting>>()
    for (course in courses) {
        val location = course.classroom ?: continue
        val meeting = RoomMeeting(course, parseCompleteWeekRanges(course.weeksString))
        val known = mutableSetOf<TeachingRoom>()
        location.split('\n', ',', '，', '、', '/', ';', '；').forEach { raw ->
            val candidates = roomCandidates(raw)
            // 两校区都有“一教”。缺少校区的简称不能新增教室，也不能让已有教室误报无课。
            if (candidates.size == 1) {
                known.add(candidates.single())
            } else {
                candidates.forEach { room ->
                    ambiguous.getOrPut(room) { mutableListOf() }.add(meeting.copy(ambiguousRoom = true))
                }
            }
        }
        known.forEach { rooms.getOrPut(it) { mutableListOf() }.add(meeting) }
    }
    return rooms.map { (room, meetings) ->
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
    building: String?,
    query: RoomQuery,
): List<RoomDay> {
    if (query.week == 0) return emptyList()
    return campusRooms.asSequence()
        .filter { building == null || it.room.building == building }
        .map { it.day(query.week, query.day) }
        .filter { !query.onlyFree || it.freeThrough(query.start) >= query.end }
        .sortedByDescending { it.freeThrough(query.start) }
        .toList()
}
