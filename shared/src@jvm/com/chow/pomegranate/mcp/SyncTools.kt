package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.screen.feature.exemptionKey
import org.koin.core.scope.Scope

internal fun McpTools.registerSync(scope: Scope, owner: LocalAccount) {
    val catalogs = mapOf(
        "academic_plan" to AcademicFeature.AcademicPlan,
        "academic_progress" to AcademicFeature.AcademicProgress,
        "extracurricular_transcript" to AcademicFeature.Extracurricular,
        "extracurricular_logs" to AcademicFeature.Extracurricular,
    )
    tool(ToolGroup.Sync, "refresh_academic_data", "Sync one data set into the local cache.",
        fieldsOf("data" to choices("timetable", "calendar", "exams", "grades", "level_grades",
            "academic_program", "academic_alerts", "graduation_primary", "graduation_minor",
            "exemptions", "school_timetable", "cet", *catalogs.keys.toTypedArray())),
        approval = Res.string.mcp_refresh, online = true, write = true,
    ) { args ->
        val key = args.text("data")
        val session = scope.get<SessionManager>()
        val term = Semester.now()
        val second = key.startsWith("extracurricular")
        if (key != "cet" && !session.canSync(owner, secondClassroom = second)) {
            throw QueryError("Sign in to the corresponding service in Pomegranate first.")
        }
        val cache = scope.get<AcademicSnapshotRepository>()
        fun verify(id: String) = check(owner.isDemo || id == owner.userId)
        when (key) {
            "cet" -> scope.get<CetExamRepository>().getCetExam()
            "timetable" -> scope.get<TimetableRepository>().getTimetable(term, refresh = true, account = owner)
            "calendar" -> scope.get<CampusCalendarRepository>().get(term, owner, refresh = true)
            "exams" -> scope.get<PersonalExamRepository>().refresh(owner, term, manual = true)
            "school_timetable" -> {
                val school = scope.get<SchoolTimetableRepository>()
                if (school.readSavedEntry(owner, term)?.imported == true) throw QueryError("Keep imported timetable.")
                school.getForAccount(term, true, owner, fallbackToSaved = false, protectImported = true)
            }
            "grades" -> cache.sync(session, owner, "course_transcript", CourseTranscript.serializer()) {
                scope.get<TranscriptRepository>().getCourseTranscript().also { verify(it.userId) }
            }
            "level_grades" -> cache.sync(session, owner, "level_transcript", LevelTranscript.serializer()) {
                scope.get<TranscriptRepository>().getLevelTranscript().also { verify(it.userId) }
            }
            "academic_program" -> cache.sync(session, owner, key, AcademicProgram.serializer()) {
                scope.get<AcademicProgramRepository>().getAcademicProgram().also { verify(it.userId) }
            }
            "graduation_primary", "graduation_minor" -> {
                val primary = key == "graduation_primary"
                cache.sync(session, owner, "graduation_audit:$primary", GraduationAudit.serializer()) {
                    scope.get<AcademicAffairs>().academic.getGraduationAudit(primary).also { verify(it.userId) }
                }
            }
            "academic_alerts" -> cache.sync(session, owner, "academic_alert", AcademicAlert.serializer()) {
                val academic = scope.get<AcademicAffairs>().academic
                val first = academic.getAcademicAlert(1)
                verify(first.userId)
                check(first.pageIndex == 1 && first.pageCount in 0..50)
                val remaining = (2..first.pageCount).flatMap { index ->
                    checkAccess()
                    val page = academic.getAcademicAlert(index)
                    verify(page.userId)
                    check(page.pageIndex == index && page.pageCount == first.pageCount)
                    page.items
                }
                first.copy(items = first.items + remaining)
            }
            "exemptions" -> cache.sync(session, owner, exemptionKey(term), Exemption.serializer()) {
                scope.get<AcademicAffairs>().enrollment.getExemption(term).also { verify(it.userId) }
            }
            in catalogs -> cache.sync(session, owner, key, StudyCatalog.serializer(), secondClassroom = second) {
                scope.get<StudyCatalogRepository>().load(catalogs.getValue(key), term, tab = if (key == "extracurricular_logs") 2 else 0)
            }
            else -> invalid()
        }
        saved
    }
}
