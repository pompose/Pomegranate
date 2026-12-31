package com.chow.pomegranate.mcp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.ui.navigation.navigationDialogProperties
import com.chow.pomegranate.ui.screen.feature.label
import com.chow.pomegranate.ui.screen.main.modules.ModuleStyle
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun McpRequestDialog(prompt: McpPrompt, decide: (Decision) -> Unit) {
    var decision by remember(prompt) { mutableStateOf(Decision.Once) }
    val drop = prompt.action == Res.string.drop_course
    val colors = MaterialTheme.colorScheme
    val (kind, question) = when {
        prompt.action in setOf(Res.string.delete_account,
            Res.string.connection_method, Res.string.check_for_updates, Res.string.version_history) ->
            Res.string.mcp_open to Res.string.mcp_open_question
        prompt.group == ToolGroup.Accounts -> Res.string.account_management to Res.string.mcp_write
        prompt.action == Res.string.mcp_refresh -> Res.string.mcp_write_action to Res.string.mcp_write
        prompt.online && prompt.write -> Res.string.mcp_submit_action to Res.string.mcp_submit
        prompt.write -> Res.string.mcp_write_action to Res.string.mcp_write
        prompt.online -> Res.string.mcp_online_action to Res.string.mcp_online
        else -> Res.string.mcp_read_action to Res.string.mcp_read
    }
    val editing = prompt.detail.size == 2 && when (prompt.action) {
        Res.string.exam_edit, Res.string.edit_course_information, Res.string.edit_replacement_rule -> true
        else -> false
    }
    val short = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() < 500.dp * fontScale }
    AlertDialog(
        properties = navigationDialogProperties,
        modifier = Modifier.padding(horizontal = 10.dp).width(466.dp),
        onDismissRequest = { decide(Decision.Deny) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ExpressiveIconBadge(prompt.group.icon, 0, false,
                    containerColor = if (drop) colors.errorContainer else null,
                    contentColor = if (drop) colors.onErrorContainer else null)
                Column(Modifier.weight(1f)) {
                    Text("MCP  ·  " + stringResource(kind), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    Text(stringResource(prompt.action), style = MaterialTheme.typography.titleLarge)
                }
                if (prompt.detail.size > 1 && !editing) {
                    Text(stringResource(Res.string.mcp_request_count, prompt.detail.size),
                        style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
            }
        },
        text = {
            // Keep the scope visible when there is room. Short windows need a single scroll area.
            RequestContent(scrollable = short, spacing = 14.dp) {
                if (drop) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, null, Modifier.size(18.dp), tint = colors.error)
                    Text(stringResource(Res.string.drop_courses_warning), color = colors.error)
                }
                if (prompt.action == Res.string.class_reminder_switch || prompt.action == Res.string.class_reminder_exam_switch) {
                    Text(stringResource(Res.string.mcp_notification_only))
                }
                RequestContent(
                    modifier = if (short) Modifier else Modifier.weight(1f, fill = false).heightIn(max = 314.dp),
                    scrollable = !short, spacing = 10.dp,
                ) {
                    if (prompt.detail.isEmpty()) Text(stringResource(question), style = MaterialTheme.typography.bodyLarge)
                    prompt.detail.forEachIndexed { index, record ->
                        RequestRecord(prompt, record, if (editing) {
                            stringResource(if (index == 0) Res.string.mcp_before else Res.string.mcp_after)
                        } else null)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.mcp_grant), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((choice, label) in listOf(
                            Decision.Once to Res.string.mcp_once_scope,
                            Decision.Session to Res.string.mcp_session_scope,
                            Decision.Always to Res.string.mcp_always_scope,
                        )) {
                            val selected = decision == choice
                            Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f).fillMaxHeight(),
                                color = if (selected) colors.primary else colors.surfaceContainerHighest,
                                contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant) {
                                Box(Modifier.selectable(selected, role = Role.RadioButton) { decision = choice }
                                    .heightIn(min = 42.dp).padding(4.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button({ decide(decision) }, colors = if (drop) ButtonDefaults.buttonColors(
                containerColor = colors.error, contentColor = colors.onError,
            ) else ButtonDefaults.buttonColors()) {
                val label = when (prompt.action) {
                    Res.string.drop_course -> Res.string.confirm_drop_course
                    Res.string.select_course -> Res.string.select_course
                    else -> Res.string.confirm
                }
                Text(stringResource(label))
            }
        },
        dismissButton = { TextButton({ decide(Decision.Deny) }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun RequestContent(
    scrollable: Boolean, spacing: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxWidth()) {
        Column(
            if (scrollable) Modifier.verticalScroll(scroll) else Modifier,
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        if (scrollable) Box(Modifier.matchParentSize()) {
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
private fun RequestRecord(prompt: McpPrompt, record: JsonObject, heading: String?) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerHighest.copy(alpha = .65f), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (heading != null) Text(heading, style = MaterialTheme.typography.labelLarge, color = colors.primary)
            record["name"]?.let { Text(it.jsonPrimitive.content, style = MaterialTheme.typography.titleMedium) }
            record.forEach { (key, value) ->
                if (key == "name") return@forEach
                val label = if (key == "room" && prompt.group == ToolGroup.Electricity) Res.string.campus_card_dorm else fieldNames[key]
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(label?.let { stringResource(it) } ?: key, Modifier.widthIn(min = 88.dp * LocalDensity.current.fontScale),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text(fieldValue(key, value), style = MaterialTheme.typography.bodyMedium,
                        color = if (key == "conflict") colors.error else colors.onSurface)
                }
            }
        }
    }
}

private val fieldNames = mapOf(
    "userId" to Res.string.username, "saveAccount" to Res.string.save_account,
    "account" to Res.string.saved_account, "nickname" to Res.string.nickname, "service" to Res.string.login,
    "policy" to Res.string.vpn_connection_policy,
    "fromAccount" to Res.string.current_account, "toAccount" to Res.string.mcp_target_account,
    "teacher" to Res.string.instructor, "time" to Res.string.time, "room" to Res.string.classroom,
    "code" to Res.string.course_id, "classId" to Res.string.mcp_class_id, "term" to Res.string.semester,
    "round" to Res.string.mcp_round, "conflict" to Res.string.schedule_conflict_details, "priority" to Res.string.mcp_priority,
    "date" to Res.string.mcp_date, "days" to Res.string.mcp_days, "startSection" to Res.string.mcp_start_section,
    "endSection" to Res.string.mcp_end_section, "minSections" to Res.string.mcp_min_sections, "weeks" to Res.string.week,
    "weekday" to Res.string.weekday, "sections" to Res.string.periods, "class" to Res.string.class_group,
    "note" to Res.string.note, "start" to Res.string.exam_start, "end" to Res.string.exam_end, "campus" to Res.string.campus,
    "category" to Res.string.mcp_category, "query" to Res.string.library_keyword, "page" to Res.string.mcp_page,
    "state" to Res.string.mcp_state, "id" to Res.string.mcp_id, "title" to Res.string.mcp_notice,
    "data" to Res.string.mcp_data, "primary" to Res.string.mcp_primary, "minutes" to Res.string.mcp_minutes,
    "enabled" to Res.string.mcp_enabled, "threshold" to Res.string.meter_threshold, "theme" to Res.string.theme_mode,
    "language" to Res.string.app_language, "week" to Res.string.week, "automaticWeek" to Res.string.mcp_auto_week,
    "primaryColor" to Res.string.mcp_color, "moduleStyle" to Res.string.module_style, "target" to Res.string.mcp_target,
    "source" to Res.string.original_text, "replacement" to Res.string.replace_with, "showExams" to Res.string.timetable_show_exams,
    "showSelectionBadge" to Res.string.show_selection_badge, "showAuditBadge" to Res.string.show_audit_badge,
    "showImportedExams" to Res.string.exam_show_imports, "compactGrades" to Res.string.mcp_compact,
    "updatePrompts" to Res.string.update_startup_prompt,
)

private val dataNames = mapOf(
    "timetable" to Res.string.timetable, "school_timetable" to Res.string.course_timetable,
    "calendar" to Res.string.campus_calendar, "exams" to Res.string.exam_schedule, "grades" to Res.string.course_transcript,
    "level_grades" to Res.string.level_transcript, "academic_program" to Res.string.academic_program,
    "academic_alerts" to Res.string.academic_alert, "exemptions" to Res.string.exemption,
    "cet" to Res.string.cet_exam_time, "academic_plan" to Res.string.academic_plan, "academic_progress" to Res.string.academic_progress,
    "extracurricular_transcript" to Res.string.second_classroom_grades, "extracurricular_logs" to Res.string.mcp_logs,
)

@Composable
private fun fieldValue(key: String, value: JsonElement): String {
    if (value == JsonNull) return stringResource(Res.string.restore_default)
    if (value is JsonArray) return value.joinToString(", ") { it.jsonPrimitive.content }
    val item = value.jsonPrimitive
    val raw = item.content
    if (key == "primary") return stringResource(if (item.boolean) Res.string.major else Res.string.minor)
    if (!item.isString && item.booleanOrNull != null) return stringResource(if (item.boolean) Res.string.yes else Res.string.no)
    val label = when (key) {
        "service" -> when (raw) {
            "both" -> Res.string.academic_and_second_classroom
            "webvpn" -> Res.string.connect_webvpn
            "second_classroom" -> Res.string.extracurricular
            else -> Res.string.academic_affairs_system
        }
        "policy" -> when (raw) {
            "Automatic" -> Res.string.auto
            "Manual" -> Res.string.vpn_manual
            else -> Res.string.vpn_ask
        }
        "category" -> CourseSelectCategory.valueOf(raw).label
        "weekday" -> return stringArrayResource(Res.array.days_of_week)[item.int - 1]
        "minutes" -> return raw + " " + stringResource(Res.string.class_reminder_minutes)
        "state" -> when (raw) {
            "Enrolled" -> Res.string.event_registered
            "PendingStart" -> Res.string.event_not_started
            "Ongoing" -> Res.string.in_progress
            "Finished" -> Res.string.ended
            else -> null
        }
        "data" -> if (raw.startsWith("graduation_")) {
            val major = if (raw == "graduation_primary") Res.string.major else Res.string.minor
            return stringResource(Res.string.graduation_audit) + " · " + stringResource(major)
        } else dataNames[raw]
        "theme" -> when (raw) {
            "dark" -> Res.string.dark
            "light" -> Res.string.light
            else -> Res.string.auto
        }
        "campus" -> if (raw == "guangzhou") Res.string.campus_canton else Res.string.campus_foshan
        "target" -> if (raw == "Classroom") Res.string.classroom else Res.string.course
        "moduleStyle" -> ModuleStyle.fromId(raw).title
        "language" -> AppLanguage.entries.firstOrNull { it.tag == raw }?.title
        "primaryColor" -> if (raw == "default") Res.string.mcp_default else null
        else -> null
    }
    return label?.let { stringResource(it) } ?: raw
}
