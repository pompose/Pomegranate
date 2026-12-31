package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.AppLanguageSettings
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.service.career.CareerTalkCampus
import com.chow.pomegranate.service.career.CareerTalkStatus
import com.chow.pomegranate.service.career.CareerTalks
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.service.library.LibraryCatalog
import com.chow.pomegranate.service.library.LibrarySearchField
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.ui.screen.campusmap.*
import com.chow.pomegranate.ui.screen.contact.campusDirectory
import com.chow.pomegranate.ui.screen.contact.searchContacts
import com.chow.pomegranate.ui.screen.feature.exemptionKey
import com.chow.pomegranate.ui.screen.transcript.courseGradeGroups
import com.chow.pomegranate.ui.screen.transcript.estimateGpa
import com.chow.pomegranate.ui.screen.websites.UsefulWebsite
import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.*
import org.koin.core.scope.Scope
import kotlin.time.Instant

internal fun fieldsOf(vararg entries: Pair<String, JsonObject>) = JsonObject(entries.toMap())

internal fun <T> Iterable<T>.rows(render: JsonObjectBuilder.(T) -> Unit) = buildJsonObject {
    putJsonArray("items") {
        for (element in this@rows) addJsonObject { render(element) }
    }
}

internal fun McpTools.registerStudyTools(scope: Scope, owner: LocalAccount) {
    val snapshots = scope.get<AcademicSnapshotRepository>()
    suspend fun <T> saved(key: String, serializer: KSerializer<T>, render: (T) -> JsonObject): JsonObject {
        val snapshot = snapshots.readSnapshot(owner, key, serializer) ?: missing()
        return JsonObject(render(snapshot.value) + ("savedAt" to JsonPrimitive(Instant.fromEpochMilliseconds(snapshot.syncedAtMillis).toString())))
    }
    fun verify(user: String) {
        if (!owner.isDemo && owner.userId != user) missing()
    }
    tool(ToolGroup.Study, "get_grades", "Saved course results and credits.", approval = Res.string.transcript) {
        saved("course_transcript", CourseTranscript.serializer()) { transcript ->
            verify(transcript.userId)
            transcript.items.rows {
                put("semester", it.semester.toString())
                put("course", it.name)
                put("score", it.score)
                put("credits", it.credits)
                put("exam", it.examCategory)
            }
        }
    }
    tool(ToolGroup.Study, "get_gpa", "Estimated cumulative GPA using the app's grading and retake rules.", approval = Res.string.grade_point) {
        saved("course_transcript", CourseTranscript.serializer()) { transcript ->
            verify(transcript.userId)
            Json.encodeToJsonElement(transcript.items.courseGradeGroups().estimateGpa()).jsonObject
        }
    }
    tool(ToolGroup.Study, "get_level_grades", "Saved level examination results.", approval = Res.string.level_transcript) {
        saved("level_transcript", LevelTranscript.serializer()) { transcript ->
            verify(transcript.userId)
            transcript.items.rows {
                put("name", it.name)
                put("score", it.score)
                put("date", it.date.toString())
            }
        }
    }
    for ((key, label) in mapOf(
        "academic_progress" to Res.string.academic_progress, "academic_plan" to Res.string.academic_plan,
        "extracurricular_transcript" to Res.string.extracurricular, "extracurricular_logs" to Res.string.mcp_logs,
    )) {
        tool(if (key.startsWith("extracurricular")) ToolGroup.Activities else ToolGroup.Study, "get_$key", "Saved ${key.replace('_', ' ')} records and progress.", approval = label) {
            saved(key, StudyCatalog.serializer()) { catalog ->
                catalog.groups.flatMap { group -> group.records.map { group.title to it } }.rows { (title, item) ->
                    put("group", title)
                    put("title", item.title)
                    put("subtitle", item.subtitle)
                    put("summary", item.supporting)
                    put("value", item.value)
                    item.achievement?.let { put("achievement", Json.encodeToJsonElement(it)) }
                }
            }
        }
    }
    tool(ToolGroup.Study, "get_graduation_audit", "Saved primary or minor graduation audit.", fieldsOf("primary" to booleanField),
        approval = Res.string.graduation_audit) { args ->
        saved("graduation_audit:${args.flag("primary")}", GraduationAudit.serializer()) { audit ->
            verify(audit.userId)
            audit.items.rows {
                put("year", it.year)
                put("category", it.category)
                put("degreeGpa", it.degreeGpa)
                put("completionRate", it.completionRate)
                put("enrollmentRate", it.enrollmentRate)
            }
        }
    }
    tool(ToolGroup.Study, "get_academic_alerts", "Saved academic warnings.", approval = Res.string.academic_alert) {
        saved("academic_alert", AcademicAlert.serializer()) { alerts ->
            verify(alerts.userId)
            alerts.items.rows {
                put("semester", it.semester.toString())
                put("level", it.level.name)
                put("description", it.description)
                put("value", it.actualValue)
            }
        }
    }
    tool(ToolGroup.Study, "get_exemptions", "Saved attendance exemption statuses this semester.", approval = Res.string.exemption) {
        saved(exemptionKey(Semester.now()), Exemption.serializer()) { data ->
            verify(data.userId)
            data.items.rows { put("course", it.courseName); put("status", it.status) }
        }
    }
    tool(ToolGroup.Study, "get_academic_program", "Search rows of the saved degree program.", fieldsOf("query" to textField("Course or module")),
        approval = Res.string.academic_program) { args ->
        saved("academic_program", AcademicProgram.serializer()) { data ->
            verify(data.userId)
            Ksoup.parse(data.html).select("tr").map { it.text() }
                .filter { owner.userId !in it && it.contains(args.text("query"), ignoreCase = true) }
                .take(50).rows { put("row", it.take(500)) }
        }
    }
}

internal fun McpTools.registerPublicCampusTools(scope: Scope) {
    val search = fieldsOf("query" to textField("Search keyword"))
    val page = fieldsOf("page" to integer(1, 100))
    val campusSearch = fieldsOf("campus" to campusField, "query" to textField("Search keyword"))
    tool(ToolGroup.Campus, "get_useful_websites", "University links in Pomegranate.", approval = Res.string.useful_websites) {
        val language = scope.get<AppLanguageSettings>().language.first()
        UsefulWebsite.entries.map { language.text(it.label) to it.urlString }.rows { (label, url) ->
            put("title", label)
            put("url", url)
        }
    }
    tool(ToolGroup.Campus, "search_campus_map", "Find campus buildings and facilities.", campusSearch, approval = Res.string.campus_map) { args ->
        prepareCampusMaps().searchPlaces(args.text("query"), args.campus()).take(20).rows {
            put("name", it.place.name)
            put("hint", it.place.hint)
            put("map", it.place.mapUrl)
            put("attribution", CAMPUS_MAP_ATTRIBUTION)
        }
    }
    tool(ToolGroup.Exams, "get_cet_schedule", "Saved public CET-4 and CET-6 examination dates.", approval = Res.string.cet_exam_time) {
        val exam = scope.get<CetExamRepository>().readSavedExam()?.exam ?: missing()
        buildJsonObject {
            put("name", exam.name)
            put("cet4Written", exam.cet4Written.date.toString())
            put("cet6Written", exam.cet6Written.date.toString())
            put("cet4Speaking", exam.cet4Speaking.date.toString())
            put("cet6Speaking", exam.cet6Speaking.date.toString())
        }
    }
    registerNotices(scope.get())
    tool(
        ToolGroup.Campus, "search_campus_contacts", "Search the app's public campus directory by department or service.",
        campusSearch, approval = Res.string.emergency_contact,
    ) { args ->
        val language = scope.get<AppLanguageSettings>().language.first()
        campusDirectory(args.campus()) { language.text(it) }.searchContacts(args.text("query"))
            .flatMap { it.contacts }.take(15).rows { contact ->
                put("name", contact.name)
                put("hours", contact.hours)
                putJsonArray("methods") {
                    for (method in contact.methods) addJsonObject {
                        put("type", method.type.name)
                        put("label", method.label)
                        put("office", method.office)
                        put("value", method.value)
                    }
                }
            }
    }
    tool(ToolGroup.Campus, "search_library_books", "Search the library catalogue online.", search, approval = Res.string.library, online = true) { args ->
        scope.get<LibraryCatalog>().search(args.text("query"), LibrarySearchField.Keyword, 1).books.rows {
            put("title", it.title)
            put("author", it.author)
            put("year", it.year)
            put("available", it.available)
        }
    }
    tool(ToolGroup.Campus, "get_career_talks", "Upcoming on-campus recruiting talks online.", page, approval = Res.string.career_talks, online = true) { args ->
        scope.get<CareerTalks>().getPage(CareerTalkCampus.OnCampus, CareerTalkStatus.Upcoming, "", args.number("page")).talks.rows {
            put("title", it.title)
            put("date", it.schedule.date?.toString())
            put("time", it.schedule.time)
            put("location", it.location)
            put("cancelled", it.cancelled)
        }
    }
}

internal fun McpTools.registerCampusTools(scope: Scope, owner: LocalAccount) {
    registerPublicCampusTools(scope)
    registerActivities(scope, owner)
    val search = fieldsOf("query" to textField("Search keyword"))
    tool(ToolGroup.Timetable, "search_school_timetable", "Find scheduled courses by course title in the saved school timetable.", search, approval = Res.string.course_timetable) { args ->
        val term = Semester.now()
        val table = scope.get<SchoolTimetableRepository>().readSaved(owner, term)?.takeIf { it.semester == term } ?: missing()
        table.courses.filter { it.name.contains(args.text("query"), true) }.take(50).rows {
            put("course", it.name)
            put("teacher", it.teacher)
            put("room", it.classroom)
            put("weeks", it.weeksString)
            put("weekday", it.dayOfWeek.name)
            put("sections", Json.encodeToJsonElement(it.sections.sorted()))
        }
    }
    tool(ToolGroup.Campus, "search_teachers", "Search the faculty directory online.", search, approval = Res.string.teachers, online = true) { args ->
        scope.get<StudyCatalogRepository>().load(AcademicFeature.Teachers, Semester.now(), args.text("query"))
            .groups.flatMap { it.records }.rows { put("name", it.title); put("department", it.subtitle.substringBefore("工号").trim()) }
    }
}
