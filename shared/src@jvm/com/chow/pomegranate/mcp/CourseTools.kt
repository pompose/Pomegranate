package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import com.chow.pomegranate.service.academic.affairs.model.CourseSystemEntrance
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import kotlinx.serialization.json.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

// Only a result returned by this server can be submitted. The model supplies neither the
// university's class ID nor any of the text presented in the confirmation dialog.
private class CourseTarget(
    val round: CourseSystemEntrance,
    val revision: Long,
    val item: CourseCartItem,
    val course: SelectableCourse?,
    val display: JsonObject,
) {
    val created = TimeSource.Monotonic.markNow()
}

// Keep school values separate from labels and preserve the exact approved target for revalidation.
private fun CourseSystemEntrance.coursePreview(
    name: String, teacher: String, code: String, classId: String, schedule: String?, room: String?, conflict: String? = null,
) = buildJsonObject {
    put("name", name)
    put("teacher", teacher)
    schedule?.takeIf { it.isNotBlank() }?.let { put("time", it) }
    room?.takeIf { it.isNotBlank() }?.let { put("room", it) }
    put("code", code)
    put("classId", classId)
    put("term", semester.toString())
    put("round", this@coursePreview.name)
    conflict?.takeIf { it.isNotBlank() }?.let { put("conflict", it) }
}

internal fun McpTools.registerCourseTools(
    courses: CourseSelectionRepository, session: SessionManager, owner: LocalAccount, workspace: CourseSelectionWorkspace,
) {
    // All of these tools share the approval mutex. Bound references retained across search pages.
    val selections = mutableMapOf<String, CourseTarget>()
    val drops = mutableMapOf<String, CourseTarget>()
    val favorites = mutableMapOf<String, CourseTarget>()
    fun target(ref: String, entries: Map<String, CourseTarget>) = entries[ref]?.takeIf {
        it.created.elapsedNow() < 5.minutes && it.revision == session.academicRevision
    } ?: throw QueryError("Invalid or expired reference. Query the current classes again.")
    fun selectable(round: CourseSystemEntrance, revision: Long, course: SelectableCourse, category: String, display: JsonObject) =
        CourseTarget(round, revision, CourseCartItem(course.id, course.courseId, course.name, course.teacher,
            course.credits, category, StudyDetailRoute(course.id, course.name)), course, display)
    suspend fun activate(round: CourseSystemEntrance): String {
        checkAccess()
        workspace.activate(CourseSelectionOverview(round))
        checkAccess()
        return workspace.state.value.key
    }
    suspend fun enter(): CourseSystemEntrance {
        if (!session.canSync(owner)) throw QueryError("Sign in to academic affairs in Pomegranate first.")
        val round = courses.enterRound()
        if (!owner.isDemo && round.userId != owner.userId) throw QueryError("Account changed.")
        checkAccess()
        return round
    }
    tool(
        ToolGroup.Selection,
        "search_selectable_courses", "Search the current selection round. Page starts at 1. References expire after five minutes or a submission.",
        fieldsOf(
            "category" to choices(*CourseSelectCategory.entries.map { it.name }.toTypedArray()),
            "query" to textField("Course name"), "page" to integer(1, 100),
        ), required = listOf("category"), approval = Res.string.search_course_or_code, online = true,
    ) { args ->
        val category = CourseSelectCategory.valueOf(args.text("category"))
        val query = args["query"]?.jsonPrimitive?.content.orEmpty()
        val page = args["page"]?.jsonPrimitive?.int ?: 1
        val round = enter()
        val revision = session.academicRevision
        val results = courses.searchPage(query, category, page - 1)
        selections.entries.removeIf { it.value.round != round || it.value.revision != revision || it.value.created.elapsedNow() >= 5.minutes }
        while (selections.size > 80) selections.remove(selections.keys.first())
        results.items.filter {
            category != CourseSelectCategory.Basic && category != CourseSelectCategory.Optional ||
                it.name.contains(query, true) || it.courseId.contains(query, true)
        }.take(20).rows { course ->
            put("name", course.name)
            put("code", course.courseId)
            put("teacher", course.teacher)
            put("schedule", course.schedule)
            put("room", course.classroom)
            put("credits", course.credits)
            put("remaining", course.remaining)
            put("selected", course.isSelected)
            put("conflict", course.conflictDescription)
            if (!course.isSelected && course.isOpenForSelection && !course.isDeleted && course.id.isNotBlank()) {
                val ref = Uuid.random().toString()
                val display = round.coursePreview(course.name, course.teacher, course.courseId, course.id,
                    course.schedule, course.classroom, course.conflictDescription)
                selections[ref] = selectable(round, revision, course, category.name, display)
                put("reference", ref)
            }
        }
    }
    tool(ToolGroup.Selection, "get_selected_courses", "Read the current round's selected classes and fresh drop references.",
        approval = Res.string.selected_courses, online = true) {
        val round = enter()
        val revision = session.academicRevision
        drops.clear()
        val selected = courses.getSelected()
        workspace.activate(CourseSelectionOverview(round, selectedCourses = selected))
        selected.rows { course ->
            put("name", course.name)
            put("code", course.courseId)
            put("teacher", course.teacher)
            put("schedule", course.timeString)
            put("room", course.classroom)
            put("credits", course.credits)
            if (course.id.isNotBlank()) {
                val ref = Uuid.random().toString()
                val display = round.coursePreview(course.name, course.teacher, course.courseId, course.id,
                    course.timeString, course.classroom)
                drops[ref] = CourseTarget(round, revision, CourseCartItem(course.id, course.courseId, course.name,
                    course.teacher, course.credits, "", StudyDetailRoute(course.id, course.name)), null, display)
                put("reference", ref)
            }
        }
    }
    tool(ToolGroup.Selection, "get_selection_credits", "Read credit limits for the current selection round.",
        approval = Res.string.registered_credits, online = true) {
        enter()
        courses.getCredits().progress.rows {
            put("category", it.category)
            put("selected", it.selected)
            put("limit", it.limit)
        }
    }

    tool(ToolGroup.Selection, "get_course_favorites", "Read the current semester's favorites and removal references.",
        approval = Res.string.favorites, online = true) {
        val round = enter()
        val revision = session.academicRevision
        activate(round)
        favorites.clear()
        workspace.state.value.favorites.rows { favorite ->
            val course = favorite.course
            val ref = Uuid.random().toString()
            favorites[ref] = selectable(round, revision, course, favorite.category,
                round.coursePreview(course.name, course.teacher, course.courseId, course.id, course.schedule, course.classroom))
            put("name", course.name)
            put("code", course.courseId)
            put("teacher", course.teacher)
            put("category", favorite.category)
            put("reference", ref)
        }
    }
    fun favorite(args: JsonObject) = target(args.text("reference"), if (args.flag("enabled")) selections else favorites)
    tool(ToolGroup.Selection, "set_course_favorite", "Save a search result or remove a favorite. Does not submit enrollment.",
        fieldsOf("reference" to textField("Search reference to save, favorite reference to remove", 36), "enabled" to booleanField),
        approval = Res.string.mcp_favorite, write = true, detail = {
            listOf(JsonObject(favorite(it).display + ("enabled" to it.getValue("enabled"))))
        }) { args ->
        val entry = favorite(args)
        courses.inCurrentRound(owner, entry.round, entry.revision) {
            val key = activate(entry.round)
            workspace.toggleFavorite(checkNotNull(entry.course), entry.item.category, key, enabled = args.flag("enabled"))
        }
        favorites.clear()
        saved
    }

    for (drop in listOf(false, true)) {
        val targets = if (drop) drops else selections
        val ref = textField(if (drop) "From get_selected_courses" else "From search_selectable_courses", 36)
        val fields = fieldsOf("reference" to ref, "references" to arrayField(ref, 10))
        fun batch(args: JsonObject): List<Pair<CourseTarget, CourseCartItem>> {
            if (("reference" in args) == ("references" in args)) invalid()
            val refs = args["references"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf(args.text("reference"))
            val priorities = args["priorities"]?.jsonArray?.map { it.jsonPrimitive.int }
            if (priorities != null && priorities.size != refs.size) invalid()
            val entries = refs.map { target(it, targets) }
            if (entries.any { it.round != entries.first().round } || entries.distinctBy { it.item.id }.size != entries.size) invalid()
            return entries.mapIndexed { i, entry -> entry to entry.item.copy(priority = priorities?.get(i)) }
        }
        tool(ToolGroup.Selection, if (drop) "drop_course" else "select_course",
            (if (drop) "Drop enrolled classes. Seats may be lost." else "Select classes. Optional priorities (1-3) in reference order.") +
                " Supply reference or references (up to ten). Never retry automatically.",
            if (drop) fields else JsonObject(fields + ("priorities" to arrayField(integer(1, 3), 10))),
            required = emptyList(), approval = if (drop) Res.string.drop_course else Res.string.select_course,
            write = true, online = true, detail = { args ->
                batch(args).map { (entry, item) ->
                    item.priority?.let { JsonObject(entry.display + ("priority" to JsonPrimitive(it))) } ?: entry.display
                }
            },
        ) { args ->
            val entries = batch(args)
            val approved = entries.first().first
            selections.clear()
            drops.clear()
            courses.inCurrentRound(owner, approved.round, approved.revision) {
                val key = activate(approved.round)
                val report = workspace.submit(entries.map { it.second }, drop, key, usePreferences = "priorities" in args) {
                    checkAccess()
                    check(session.academicRevision == approved.revision && session.canSync(owner))
                } ?: throw QueryError("Another submission is in progress.")
                val results = report.results.rows {
                    put("name", it.item.name)
                    put("teacher", it.item.teacher)
                    put("success", it.success)
                    put("skipped", it.skipped)
                    put("uncertain", it.uncertain)
                }
                JsonObject(results + ("success" to JsonPrimitive(report.successCount == entries.size)))
            }
        }
    }
}
