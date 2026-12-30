package com.chow.pomegranate.ui.screen.main.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.reminder.ClassReminderRoute
import com.chow.pomegranate.reminder.ClassReminders
import com.chow.pomegranate.ui.component.AppSnackbarHost
import com.chow.pomegranate.ui.component.CourseBadge
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.main.modules.Module
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

internal val LocalTimetableViewModel = staticCompositionLocalOf<TimetableViewModel?> { null }

// Only the presentation context belongs to the route. Read the current account's data at action time.
@Serializable
internal data class TimetableOptionsRoute(
    val dayView: Boolean,
    val showReturn: Boolean,
    val week: Int,
    val topInset: Int,
    val bottomInset: Int,
) : NavKey

internal fun MutableList<NavKey>.openTimetableOption(parent: TimetableOptionsRoute, destination: NavKey) {
    if (lastOrNull() == parent) add(destination)
}

// 返回或取消只弹出子页。选定学期或完成导出时，才一起关闭「更多」。
internal fun MutableList<NavKey>.finishTimetableOption(child: NavKey) {
    if (lastOrNull() != child || !popDestination()) return
    if (lastOrNull() is TimetableOptionsRoute) popDestination()
}

@Composable
internal fun TimetableOptionsSheet(route: TimetableOptionsRoute, model: TimetableViewModel) {
    val stack = LocalBackStack.current
    val plan by koinInject<ClassReminders>().current.collectAsState()
    val reminder = plan?.takeIf { it.owner != null }?.settings
    val state by model.uiState.collectAsState()
    val otherWeeks by model.showOtherWeeks.collectAsState()
    val exams by model.showExams.collectAsState()
    val badges by model.visibleBadges.collectAsState()
    val autoGenerate by model.autoGenerateTimetable.collectAsState()
    val style by (if (route.dayView) model.dayCardStyle else model.weekCardStyle).collectAsState()
    val openToday = LocalOpenToday.current
    fun close() = stack.lastOrNull() == route && stack.popDestination()
    val snackbar = remember { SnackbarHostState() }
    var showSelectionHint by remember(autoGenerate != null) { mutableStateOf(false) }
    if (showSelectionHint && autoGenerate == true) {
        val message = stringResource(
            Res.string.selection_timetable_refresh_hint,
            stringResource(Module.CourseSelection.label), stringResource(Res.string.refresh),
        )
        LaunchedEffect(message) {
            snackbar.showSnackbar(message)
            showSelectionHint = false
        }
    }
    Box(Modifier.fillMaxWidth()) {
        TimetableOptionsContent(
            dayView = route.dayView,
            canExport = !(state as? TimetableUiState.Success)?.timetable?.courses.isNullOrEmpty(),
            reminderLabel = reminder?.let {
                when {
                    !it.active -> stringResource(Res.string.timetable_reminder_off)
                    it.enabled && it.exams && it.minutes != it.examMinutes ->
                        stringResource(Res.string.timetable_reminder_split, it.minutes, it.examMinutes)
                    else -> stringResource(Res.string.timetable_reminder_minutes, if (it.enabled) it.minutes else it.examMinutes)
                }
            },
            style = style ?: if (route.dayView) TimetableCardStyle.Neutral else TimetableCardStyle.Classic,
            otherWeeks = otherWeeks, exams = exams, badges = badges, autoGenerate = autoGenerate,
            onRefresh = { if (close()) model.refresh() },
            onSemester = { stack.openTimetableOption(route, PersonalTimetableSemestersRoute(model.semester.value)) },
            onExport = {
                val table = (model.uiState.value as? TimetableUiState.Success)?.timetable
                if (table != null && table.courses.isNotEmpty()) {
                    stack.openTimetableOption(
                        route,
                        TimetableImageRoute(
                            table.copy(userId = "", note = null), model.campus.value,
                            model.customizations.value.mapValues { (_, value) -> value.copy(note = "") },
                            model.weekCardStyle.value ?: TimetableCardStyle.Classic, model.visibleBadges.value,
                            route.week, route.topInset, route.bottomInset,
                        )
                    )
                }
            },
            onReturn = if (route.showReturn) ({ if (close()) model.returnToToday() }) else null,
            onTodayWindow = openToday?.let { open -> { if (close()) open() } },
            onReminders = { stack.openTimetableOption(route, ClassReminderRoute) },
            onStyle = { model.setCardStyle(route.dayView, it) },
            onOtherWeeks = model::setShowOtherWeeks, onExams = model::setShowExams,
            onBadge = model::setBadgeVisible,
            onAutoGenerate = { enabled ->
                showSelectionHint = enabled
                model.setAutoGenerateTimetable(enabled)
            },
        )
        AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
internal fun TimetableOptionsContent(
    dayView: Boolean, canExport: Boolean, reminderLabel: String?, style: TimetableCardStyle,
    otherWeeks: Boolean, exams: Boolean, badges: Set<CourseBadge>, autoGenerate: Boolean?,
    onRefresh: () -> Unit, onSemester: () -> Unit, onExport: () -> Unit,
    onReturn: (() -> Unit)?, onTodayWindow: (() -> Unit)?, onReminders: () -> Unit,
    onStyle: (TimetableCardStyle) -> Unit, onOtherWeeks: (Boolean) -> Unit, onExams: (Boolean) -> Unit,
    onBadge: (CourseBadge, Boolean) -> Unit, onAutoGenerate: (Boolean) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(Res.string.timetable_options),
            Modifier.padding(vertical = 4.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Shortcut(Res.string.timetable_refresh_short, Icons.Rounded.Refresh, onRefresh)
            Shortcut(Res.string.timetable_semester_short, Icons.Rounded.CalendarMonth, onSemester)
            Shortcut(Res.string.timetable_export_short, Icons.Rounded.Image, onExport, canExport)
            if (onTodayWindow != null) Shortcut(Res.string.timetable_today_short, Icons.Rounded.Today, onTodayWindow)
        }
        OptionsGroup {
            if (onReturn != null) {
                ActionRow(
                    if (dayView) Res.string.back_to_today else Res.string.back_to_current_week,
                    Icons.Rounded.Today, onReturn,
                )
            }
            ActionRow(Res.string.class_reminder, Icons.Rounded.Notifications, onReminders, reminderLabel)
            if (autoGenerate != null) {
                OptionSwitch(Res.string.auto_generate_selection_timetable, autoGenerate, onAutoGenerate, Icons.Rounded.EventRepeat)
            }
        }
        TimetableCardStylePicker(dayView, style, onStyle)
        OptionsGroup {
            OptionSwitch(Res.string.show_courses_outside_week, otherWeeks, onOtherWeeks)
            OptionSwitch(Res.string.timetable_show_exams, exams, onExams)
            OptionSwitch(Res.string.show_selection_badge, CourseBadge.Selection in badges, { onBadge(CourseBadge.Selection, it) })
            OptionSwitch(Res.string.show_audit_badge, CourseBadge.Audit in badges, { onBadge(CourseBadge.Audit, it) })
        }
    }
}

@Composable
private fun RowScope.Shortcut(label: StringResource, icon: ImageVector, click: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable(enabled = enabled, role = Role.Button, onClick = click)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(56.dp, 44.dp).background(
                if (enabled) colors.primaryContainer else colors.surfaceContainerHighest, MaterialTheme.shapes.large,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (enabled) colors.onPrimaryContainer else colors.onSurface.copy(alpha = .38f))
        }
        Text(
            stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f),
        )
    }
}

@Composable
private fun OptionsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun ActionRow(label: StringResource, icon: ImageVector, click: () -> Unit, value: String? = null) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        FlowRow(
            Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(label), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OptionSwitch(label: StringResource, checked: Boolean, change: (Boolean) -> Unit, icon: ImageVector? = null) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)
            .heightIn(min = if (icon == null) 50.dp else 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}
