package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.reminder.ClassReminders
import com.chow.pomegranate.reminder.reminderMinuteRange
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import kotlinx.coroutines.flow.first
import kotlinx.datetime.*
import kotlinx.serialization.json.*
import org.koin.core.scope.Scope

internal val saved = buildJsonObject { put("saved", true) }

internal fun McpTools.registerLocalActions(scope: Scope, owner: LocalAccount) {
    val name = "name" to textField("Course name")
    val room = "room" to textField("Classroom")
    val date = "date" to dateField
    tool(
        ToolGroup.Timetable,
        "add_course", "Add one local timetable meeting only. Does not enroll at school.",
        fieldsOf(name, room, date, "startSection" to integer(1, 12), "endSection" to integer(1, 12)),
        approval = Res.string.audit_course_add, write = true,
    ) { args ->
        val day = args.date()
        val sections = args.number("startSection")..args.number("endSection")
        if (sections.isEmpty()) invalid()
        val week = scope.get<AcademicWeekRepository>().savedWeeks(owner, currentLocalDate()).first()
            .week(day)?.takeIf { it in 1..MAX_ACADEMIC_WEEK } ?: missing()
        val course = TimetableCourse(
            args.text("name"), null, "${week}周", args.text("room"), day.dayOfWeek, sections.toSet(), isAudited = true,
        )
        checkAccess()
        if (!scope.get<TimetableRepository>().setCourseAudited(owner, Semester.at(day), course, added = true)) {
            throw QueryError("Meeting already enrolled.")
        }
        saved
    }
    registerAgenda(scope, owner)
    val reminder = fieldsOf("enabled" to booleanField, "minutes" to integer(reminderMinuteRange.first, reminderMinuteRange.last))
    for (exam in listOf(false, true)) {
        tool(
            if (exam) ToolGroup.Exams else ToolGroup.Timetable,
            if (exam) "set_exam_reminder" else "set_class_reminder",
            "Set local notification and its lead time in minutes. Enables notifications without sound alarms.",
            reminder, approval = if (exam) Res.string.class_reminder_exam_switch else Res.string.class_reminder_switch,
            write = true,
        ) { args ->
            val enabled = args.flag("enabled")
            val minutes = args.number("minutes")
            val reminders = scope.get<ClassReminders>()
            val demo = scope.get<DemoModeRepository>()
            if (exam) reminders.save(owner, exams = enabled, examMinutes = minutes, demo = demo, examAlarm = false)
            else reminders.save(owner, enabled = enabled, minutes = minutes, demo = demo, alarm = false)
            saved
        }
    }
    registerSync(scope, owner)
    suspend fun currentRoom() = scope.get<ElectricityRoomRepository>().observe(owner.isDemo).first().firstOrNull() ?: missing()
    for (balance in listOf(true, false)) {
        var approvedCode: String? = null
        tool(
            ToolGroup.Electricity,
            if (balance) "get_electricity_balance" else "get_electricity_usage",
            if (balance) "Latest remaining electricity for the currently saved room."
            else "Recent daily electricity usage for the currently saved room.",
            if (balance) fieldsOf() else fieldsOf("days" to integer(1, 31)),
            approval = if (balance) Res.string.electricity_remaining else Res.string.electricity_daily_list,
            online = true, detail = { args ->
                val code = currentRoom().code
                approvedCode = code
                listOf(JsonObject(args + ("room" to JsonPrimitive(code))))
            },
        ) { args ->
            val current = currentRoom().takeIf { it.code == approvedCode } ?: missing()
            val repository = scope.get<ElectricityRepository>()
            val today = currentLocalDate()
            try {
                if (balance) {
                    val reading = repository.check(current, today).latest ?: missing()
                    buildJsonObject {
                        put("remaining", reading.remaining)
                        put("at", reading.readingAt)
                    }
                } else {
                    val from = today.minus(args.number("days") - 1, DateTimeUnit.DAY)
                    repository.usage(current, from, today).days.rows {
                        put("date", it.date.toString())
                        put("usage", it.usage)
                    }
                }
            } finally {
                repository.close()
            }
        }
    }
}
