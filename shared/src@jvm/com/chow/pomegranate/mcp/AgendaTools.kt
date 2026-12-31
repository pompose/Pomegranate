package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import kotlinx.coroutines.flow.first
import kotlinx.datetime.*
import kotlinx.serialization.json.*
import org.koin.core.scope.Scope
import kotlin.uuid.Uuid

private val name = "name" to textField("Course name")
private val room = "room" to textField("Classroom")
private val reference = "reference" to textField("Reference from the latest export", 36)
private fun JsonObject.optional(key: String) = this[key]?.jsonPrimitive?.content
private fun JsonObject.records() = getValue("items").jsonArray.map { it.jsonObject }
private fun JsonObject.editPreview(current: JsonObject) =
    listOf(current, JsonObject(this - "reference")).filter(JsonObject::isNotEmpty)
private fun stale(): Nothing = throw QueryError("Entry changed. Export again before editing.")

private fun JsonObject.course(): TimetableCourse {
    val weeks = parseCompleteWeekRanges(text("weeks")) ?: invalid()
    if (weeks.isEmpty() || weeks.any { it.range.first < 1 || it.range.last > MAX_ACADEMIC_WEEK }) invalid()
    val sections = getValue("sections").jsonArray.map { it.jsonPrimitive.int }
    if (sections.distinct().size != sections.size) invalid()
    return TimetableCourse(text("name"), optional("teacher"), text("weeks"), optional("room"),
        DayOfWeek.entries[number("weekday") - 1], sections.toSet(), optional("class"), isAudited = true)
}

private fun TimetableCourse.record() = buildJsonObject {
    put("name", name)
    teacher?.takeIf(String::isNotBlank)?.let { put("teacher", it) }
    classroom?.takeIf(String::isNotBlank)?.let { put("room", it) }
    clazz?.takeIf(String::isNotBlank)?.let { put("class", it) }
    put("weeks", weeksString)
    put("weekday", dayOfWeek.ordinal + 1)
    put("sections", Json.encodeToJsonElement(sections.sorted()))
}

private data class Meeting(val term: Semester, val course: TimetableCourse, val custom: TimetableCourseCustomization?)

internal fun McpTools.registerAgenda(scope: Scope, owner: LocalAccount) {
    val timetable = scope.get<TimetableRepository>()
    val edits = scope.get<TimetableCustomizationRepository>()
    val meetings = mutableMapOf<String, Meeting>()
    suspend fun courses(term: Semester) = timetable.observeEnrolledCourses(owner, term).first() +
        timetable.observeAuditedCourses(owner, term).first()
    suspend fun lookup(args: JsonObject): Meeting {
        val entry = meetings[args.text("reference")] ?: stale()
        if (entry.term != Semester.now() || entry.course !in courses(entry.term)) stale()
        if (edits.get(timetableOwnerKey(owner.userId, entry.term))[entry.course.lessonKey()] != entry.custom) stale()
        return entry
    }
    tool(ToolGroup.Timetable, "export_courses", "Return this semester's meetings as JSON. Import the data objects only.",
        approval = Res.string.timetable_export_short) {
        val term = Semester.now()
        val custom = edits.get(timetableOwnerKey(owner.userId, term))
        meetings.clear()
        courses(term).rows { course ->
            val ref = Uuid.random().toString()
            val change = custom[course.lessonKey()]
            meetings[ref] = Meeting(term, course, change)
            put("reference", ref)
            put("data", course.record())
            put("audited", course.isAudited)
            change?.let { put("custom", Json.encodeToJsonElement(it)) }
        }
    }
    val courseFields = recordField(fieldsOf(name, room, "teacher" to textField("Teacher"), "class" to textField("Class"),
        "weekday" to integer(1, 7), "weeks" to textField("e.g. 1-16周"), "sections" to arrayField(integer(1, 12), 12)),
        listOf("name", "weekday", "weeks", "sections"))
    tool(ToolGroup.Timetable, "import_courses", "Import local meetings only. Skip enrolled meetings. Monday is 1.",
        fieldsOf("items" to arrayField(courseFields, 30)), approval = Res.string.mcp_import_courses, write = true,
        detail = { it.records() }) {
        val entries = it.records().map { row -> row.course() }
        if (!timetable.setCoursesAudited(owner, Semester.now(), entries, added = true)) invalid()
        saved
    }
    for (remove in listOf(false, true)) {
        tool(ToolGroup.Timetable, if (remove) "remove_course" else "edit_course",
            if (remove) "Remove a local audited meeting only. Never drops enrollment."
            else "Change local display fields for a meeting from export_courses. Omitted fields are preserved.",
            if (remove) fieldsOf(reference) else fieldsOf(reference, name, room, "note" to textField("Note", 300)),
            listOf("reference"), approval = if (remove) Res.string.audit_course_remove else Res.string.edit_course_information,
            write = true, detail = {
                val meeting = lookup(it)
                if (remove && !meeting.course.isAudited || !remove && it.size == 1) invalid()
                val current = buildJsonObject {
                    meeting.course.record().forEach { (key, value) -> put(key, value) }
                    meeting.custom?.let { custom ->
                        put("name", custom.name ?: meeting.course.name)
                        custom.classroom?.let { room -> put("room", room) }
                        if (custom.note.isNotBlank()) put("note", custom.note)
                    }
                }
                it.editPreview(current)
            }) { args ->
            val (term, course, custom) = lookup(args)
            checkAccess()
            if (remove) {
                timetable.setCourseAudited(owner, term, course, added = false)
            } else {
                edits.save(course.lesson(timetableOwnerKey(owner.userId, term)),
                    args.optional("room") ?: custom?.classroom ?: course.classroom.orEmpty(),
                    args.optional("note") ?: custom?.note.orEmpty(), args.optional("name") ?: custom?.name ?: course.name)
            }
            meetings.remove(args.text("reference"))
            saved
        }
    }
    registerExamActions(scope, owner)
}

private fun JsonObject.exam(): CourseExam {
    val day = date()
    fun at(key: String) = LocalDateTime(day, runCatching { LocalTime.parse(text(key)) }.getOrElse { invalid() })
    val start = at("start")
    val end = at("end")
    if (end <= start) invalid()
    return CourseExam("", text("name"), start, end, if ("campus" in this) campus() else null, optional("room").orEmpty(),
        customCourse = true, manualId = Uuid.random().toString())
}

private fun CourseExam.record() = buildJsonObject {
    put("name", courseName)
    put("date", startTime.date.toString())
    put("start", startTime.time.toString().take(5))
    put("end", endTime.time.toString().take(5))
    if (classroom.isNotBlank()) put("room", classroom)
    if (campus != null) put("campus", if (campus == Campus.Canton) "guangzhou" else "foshan")
}

private fun McpTools.registerExamActions(scope: Scope, owner: LocalAccount) {
    val snapshots = scope.get<AcademicSnapshotRepository>()
    val exams = mutableMapOf<String, CourseExam>()
    val time = textField("HH:mm in Asia/Shanghai", 5)
    val fields = fieldsOf(name, room, "date" to dateField, "campus" to campusField, "start" to time, "end" to time)
    val required = listOf("name", "date", "start", "end")
    tool(ToolGroup.Exams, "export_exams", "Export current personal exams as JSON. Only manual entries have edit references.",
        approval = Res.string.mcp_export_exams) {
        val term = Semester.now()
        val manual = snapshots.read(owner, "exam_manual:$term", manualSerializer).orEmpty()
        val visible = scope.get<PersonalExamRepository>().observe(owner, term).first()
        exams.clear()
        (manual + visible).distinctBy { it.record() }.rows { exam ->
            put("data", exam.record())
            if (exam.manualId != null && exam in manual) {
                val ref = Uuid.random().toString()
                exams[ref] = exam
                put("reference", ref)
            }
        }
    }
    for (batch in listOf(false, true)) {
        tool(ToolGroup.Exams, if (batch) "import_exams" else "add_exam",
            "Add local manual exams. Reject duplicate name and start time in the manual list.",
            if (batch) fieldsOf("items" to arrayField(recordField(fields, required), 30)) else fields,
            if (batch) listOf("items") else required, approval = if (batch) Res.string.exam_import else Res.string.exam_add,
            write = true, detail = { if (batch) it.records() else listOf(it) }) { args ->
            val entries = (if (batch) args.records() else listOf(args)).map { it.exam() }
            snapshots.editManualExams(owner, Semester.now()) { current ->
                checkAccess()
                val keys = current.mapTo(mutableSetOf()) { it.courseName to it.startTime }
                if (!entries.all { keys.add(it.courseName to it.startTime) }) throw QueryError("Exam already saved.")
                current + entries
            }
            saved
        }
    }
    for (remove in listOf(false, true)) {
        tool(ToolGroup.Exams, if (remove) "delete_exam" else "edit_exam",
            if (remove) "Delete a manual exam only." else "Replace one manual exam using complete data from export_exams.",
            if (remove) fieldsOf(reference) else JsonObject(fields + reference),
            if (remove) listOf("reference") else required + "reference",
            approval = if (remove) Res.string.mcp_delete_exam else Res.string.exam_edit, write = true, detail = {
                val old = exams[it.text("reference")] ?: stale()
                it.editPreview(old.record())
            }) { args ->
            val old = exams[args.text("reference")] ?: stale()
            val replacement = if (remove) null else args.exam().copy(manualId = old.manualId)
            snapshots.editManualExams(owner, Semester.now()) { current ->
                checkAccess()
                if (current.count { it == old } != 1) stale()
                if (replacement != null && current.any { it != old && it.courseName == replacement.courseName &&
                        it.startTime == replacement.startTime }) invalid()
                current.mapNotNull { if (it == old) replacement else it }
            }
            exams.remove(args.text("reference"))
            saved
        }
    }
}
