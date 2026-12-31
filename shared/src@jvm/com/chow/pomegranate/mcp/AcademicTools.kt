package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.repository.MAX_ACADEMIC_WEEK
import com.chow.pomegranate.repository.SavedSchoolTimetable
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.ui.screen.feature.*
import com.chow.pomegranate.ui.screen.main.timetable.sectionTimeRanges
import com.chow.pomegranate.utils.campusZone
import kotlinx.datetime.*
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant

// All reads are bound to the account that enabled the server.
internal class AcademicQueries(
    val week: suspend (LocalDate) -> Int?,
    val schedule: suspend (LocalDate, Int) -> TodaySchedule,
    val school: suspend (Semester) -> SavedSchoolTimetable?,
    val calendar: suspend (Semester) -> ClosedRange<LocalDate>?,
    val exams: suspend (Semester) -> List<CourseExam>,
    val plan: suspend (Semester) -> Pair<Campus, RoomPersonalSchedule?>,
)

internal val campusField = choices("guangzhou", "foshan")
internal fun JsonObject.campus() = when (text("campus")) {
    "guangzhou" -> Campus.Canton
    "foshan" -> Campus.Foshan
    else -> invalid()
}

internal val dateField = textField("YYYY-MM-DD, current semester. Defaults to today in Asia/Shanghai.", 10)

internal fun JsonObject.date(): LocalDate {
    val today = currentLocalDate()
    if ("date" !in this) return today
    val date = runCatching { LocalDate.parse(text("date")) }.getOrElse { invalid() }
    if (Semester.at(date) != Semester.at(today)) throw QueryError("Only the current semester is available.")
    return date
}

internal fun McpTools.registerAcademicTools(queries: AcademicQueries) {
    val dateOnly = buildJsonObject { put("date", dateField) }
    tool(
        ToolGroup.Timetable,
        "get_academic_week", "Read the saved teaching week. Week 0 is outside teaching weeks.",
        dateOnly, required = emptyList(), approval = Res.string.week,
    ) { args ->
        val date = args.date()
        val week = queries.week(date) ?: throw QueryError("Sync the calendar or set the teaching week in Pomegranate.")
        buildJsonObject {
            put("date", date.toString())
            put("semester", Semester.at(date).toString())
            put("week", week)
        }
    }
    tool(ToolGroup.Timetable, "get_campus_calendar", "Read the saved start and end dates of the current semester.", approval = Res.string.campus_calendar) {
        val term = Semester.now()
        val range = queries.calendar(term) ?: missing()
        buildJsonObject {
            put("semester", term.toString())
            put("start", range.start.toString())
            put("end", range.endInclusive.toString())
        }
    }
    tool(
        ToolGroup.Timetable,
        "get_schedule",
        "Read cached classes and visible exams from date for 1–7 days (default 1). Unknown dates are not free.",
        buildJsonObject { put("date", dateField); put("days", integer(1, 7)) }, required = emptyList(),
        approval = Res.string.timetable,
    ) { args ->
        val date = args.date()
        val days = args["days"]?.jsonPrimitive?.int ?: 1
        val dates = List(days) { date.plus(it, DateTimeUnit.DAY) }
        if (Semester.at(dates.last()) != Semester.at(date)) throw QueryError("Stay within the current semester.")
        val saved = queries.schedule(date, days)
        val available = dates.mapNotNull { saved.day(it.toString()) }
        if (available.isEmpty()) throw QueryError(saved.unavailable)
        buildJsonObject {
            put("timeZone", "Asia/Shanghai")
            put("days", Json.encodeToJsonElement(available))
            put("unknownDates", Json.encodeToJsonElement(dates.filter { saved.day(it.toString()) == null }))
        }
    }
    tool(ToolGroup.Timetable, "get_next_class", "Next known class start in the next 7 days, excluding exams. Times in Asia/Shanghai.",
        approval = Res.string.today_next) {
        val now = Clock.System.now().toLocalDateTime(campusZone)
        val saved = queries.schedule(now.date, 7)
        val next = saved.days.asSequence().flatMap { day ->
            day.lessons.filter { !it.exam }.map { day to it }
        }.firstOrNull { (day, lesson) ->
            day.date > now.date.toString() || LocalTime.parse(lesson.start) >= now.time
        } ?: throw QueryError("No upcoming class confirmed in the saved 7-day window.")
        val (day, lesson) = next
        buildJsonObject {
            put("date", day.date)
            put("classes", Json.encodeToJsonElement(day.lessons.filter { !it.exam && it.start == lesson.start }))
            day.notice?.let { put("notice", it) }
        }
    }
    tool(ToolGroup.Exams, "get_exams", "List personal exams visible on the saved timetable this semester, including manual entries.",
        approval = Res.string.exam_schedule) {
        val exams = queries.exams(Semester.now())
        if (exams.isEmpty()) throw QueryError("No saved visible exams. Check exam sync and display settings.")
        buildJsonObject {
            put("timeZone", "Asia/Shanghai")
            putJsonArray("exams") {
                for (exam in exams) addJsonObject {
                    put("name", exam.courseName)
                    put("start", exam.startTime.toString())
                    put("end", exam.endTime.toString())
                    put("room", if (exam.imported) exam.importedCampuses.joinToString() else exam.classroom)
                    put("imported", exam.imported)
                }
            }
        }
    }
    val fields = buildJsonObject {
        put("campus", campusField)
        put("date", dateField)
        put("startSection", integer(1, 12))
        put("endSection", integer(1, 12))
    }
    tool(
        ToolGroup.Timetable,
        "find_empty_rooms", "Rooms free throughout the requested sections. Physical access is not guaranteed.",
        fields, required = fields.keys.minus("date").toList(), approval = Res.string.empty_rooms,
    ) { queries.rooms(it, study = false) }
    tool(
        ToolGroup.Timetable,
        "find_study_slots",
        "Find continuous slots in a single room avoiding personal classes and visible exams. Default range 1–12, minSections 1.",
        buildJsonObject {
            fields.forEach { (key, value) -> put(key, value) }
            put("minSections", integer(1, 12))
        }, required = listOf("campus"), approval = Res.string.rooms_study_windows,
    ) { queries.rooms(it, study = true) }
}

private suspend fun AcademicQueries.rooms(args: JsonObject, study: Boolean): JsonObject {
    val date = args.date()
    val campus = args.campus()
    val start = args["startSection"]?.jsonPrimitive?.int ?: 1
    val end = args["endSection"]?.jsonPrimitive?.int ?: 12
    val minimum = args["minSections"]?.jsonPrimitive?.int ?: 1
    if (end - start + 1 < minimum) invalid()
    val week = week(date)?.takeIf { it in 1..MAX_ACADEMIC_WEEK }
        ?: throw QueryError("No confirmed teaching week for this date.")
    val term = Semester.at(date)
    val query = RoomQuery(campus, week, date.dayOfWeek, start, end, onlyFree = true)
    val saved = school(term)?.takeIf { it.timetable.semester == term } ?: missing()
    val rooms = saved.timetable.roomSchedules()
    if (rooms.none { it.room.campus == campus }) throw QueryError("No room data for this campus.")
    val times = sectionTimeRanges(campus)
    val windows = if (study) {
        val (site, personal) = plan(term)
        val state = EmptyRoomsState(week = week, campus = site, personal = personal)
        state.studyWindows(query, date) ?: throw QueryError("Sync your personal timetable first.")
    } else listOf(start..end)
    val now = Clock.System.now().toLocalDateTime(campusZone)
    val first = if (study && date == now.date) query.firstRemaining(date, week, now.time) else 1
    val matches = buildList {
        for (window in windows) {
            val from = maxOf(start, first, window.first)
            val to = minOf(end, window.last)
            if (to - from + 1 < minimum) continue
            // A room may become available partway through a personal break.
            val range = if (study) from..to else from..from
            for (section in range) {
                val last = if (study) section + minimum - 1 else to
                if (last > to) break
                val free = matchingRoomDays(rooms, query.copy(start = section, end = last))
                for (room in free) {
                    if (section > from && room.slots[section - 2] == RoomSlot.Free) continue
                    add(room to (section..minOf(to, room.freeThrough(section))))
                }
            }
        }
    }.sortedByDescending { (_, slot) -> slot.last - slot.first }
    return buildJsonObject {
        put("date", date.toString())
        put("savedAt", Instant.fromEpochMilliseconds(saved.savedAt).toString())
        put("imported", saved.imported)
        put("total", matches.size)
        putJsonArray("rooms") {
            for ((room, slot) in matches.take(20)) addJsonObject {
                put("name", room.schedule.room.label)
                put("startSection", slot.first)
                put("endSection", slot.last)
                put("start", times[slot.first - 1].first)
                put("end", times[slot.last - 1].second)
                room.schedule.accessNote?.let { put("accessNote", it.name) }
            }
        }
    }
}
