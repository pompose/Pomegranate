package com.chow.pomegranate.reminder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.ExpandableContent
import com.chow.pomegranate.ui.component.ExpansionArrow
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.ui.component.SettingRowSurface
import com.chow.pomegranate.ui.component.PomTextField
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.utils.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource
import org.koin.compose.koinInject
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
internal data object ClassReminderRoute : NavKey

private enum class ReminderTarget { Class, Exam, ClassAlarm, ExamAlarm }

@Composable
internal fun ClassReminderScreen() {
    val repository = koinInject<ClassReminders>()
    val demo = koinInject<DemoModeRepository>()
    val plan by repository.current.collectAsState()
    val failed by repository.failed.collectAsState()
    val backStack = LocalBackStack.current
    val scope = rememberCoroutineScope()
    val owner = plan?.owner
    var saveFailed by remember(owner) { mutableStateOf(false) }
    fun save(
        enabled: Boolean? = null, minutes: Int? = null, alarm: Boolean? = null,
        exams: Boolean? = null, examAlarm: Boolean? = null, examMinutes: Int? = null,
    ) {
        if (owner == null) return
        scope.launch {
            saveFailed = runSuspendCatching {
                repository.save(owner, enabled, minutes, demo, alarm, exams, examAlarm, examMinutes)
            }.isFailure
        }
    }
    val access = if (owner != null) rememberReminderAccess() else null
    ReminderContent(
        plan, access, failed, saveFailed,
        onEnabled = { save(enabled = it) }, onMinutes = { save(minutes = it) }, onExamMinutes = { save(examMinutes = it) },
        onBack = { backStack.removeLastOrNull() }, onExams = { save(exams = it) },
        onAlarm = if (supportsClassAlarm) ({ save(alarm = it) }) else null,
        onExamAlarm = if (supportsClassAlarm) ({ save(examAlarm = it) }) else null,
    )
}

@Composable
internal fun ReminderContent(
    plan: ReminderPlan?, access: ReminderAccess?, failed: Boolean, saveFailed: Boolean,
    onEnabled: (Boolean) -> Unit, onMinutes: (Int) -> Unit, onBack: () -> Unit,
    onExams: (Boolean) -> Unit, onAlarm: ((Boolean) -> Unit)? = null, onExamAlarm: ((Boolean) -> Unit)? = null,
    onExamMinutes: (Int) -> Unit,
) {
    Scaffold(topBar = {
        PomTopAppBar(
            title = { Text(stringResource(Res.string.class_reminder_title)) },
            navigationIcon = { BackIconButton(onClick = onBack) },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxWidth().wrapContentWidth().widthIn(max = 720.dp)
                .fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (failed || saveFailed) {
                Text(
                    stringResource(if (saveFailed) Res.string.save_failed else Res.string.class_reminder_failed),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (plan == null) {
                if (!failed) LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            if (access == null) {
                Text(stringResource(Res.string.class_reminder_login))
                return@Column
            }
            val permission = access.permission
            val settings = plan.settings
            val enabled = settings.active
            var awaiting by key(plan.owner) { rememberSaveable { mutableStateOf<ReminderTarget?>(null) } }
            var startedAt by remember(plan.owner) { mutableIntStateOf(0) }
            var openFailed by remember { mutableStateOf(false) }
            fun openSettings(target: ReminderTarget?, open: () -> Unit) {
                openFailed = runCatching(open).isFailure
                startedAt = permission.notificationCheck
                awaiting = if (openFailed) null else target
            }
            fun enable(target: ReminderTarget) {
                val open = permission.openNotificationSettings
                openFailed = false
                if (open != null && (permission.channelBlocked || permission.notificationSettingsRequired())) {
                    openSettings(target, open)
                } else {
                    startedAt = permission.notificationCheck
                    awaiting = target
                    permission.requestNotifications { granted -> if (!granted) awaiting = null }
                }
            }
            val alarmSettings = access.exactSettings ?: access.alarmSettings
            val alarmAllowed = alarmSettings == null && access.requestAlarm == null
            LaunchedEffect(plan.owner, permission.notificationCheck, permission.notificationsEnabled, alarmAllowed, awaiting) {
                val target = awaiting ?: return@LaunchedEffect
                val needsAlarm = target == ReminderTarget.ClassAlarm || target == ReminderTarget.ExamAlarm
                val granted = permission.notificationsEnabled == true && (!needsAlarm || alarmAllowed)
                if (!granted && permission.notificationCheck == startedAt) return@LaunchedEffect
                awaiting = null
                if (!granted) return@LaunchedEffect
                when (target) {
                    ReminderTarget.Class -> onEnabled(true)
                    ReminderTarget.Exam -> onExams(true)
                    ReminderTarget.ClassAlarm -> if (settings.enabled) onAlarm?.invoke(true)
                    ReminderTarget.ExamAlarm -> if (settings.exams) onExamAlarm?.invoke(true)
                }
            }
            val unavailable = when (permission.notificationUnavailable) {
                Res.string.meter_tray_unavailable -> Res.string.class_reminder_tray
                else -> permission.notificationUnavailable
            }
            @Composable
            fun ReminderSwitch(
                target: ReminderTarget, label: StringResource, icon: ImageVector, checked: Boolean, onChange: (Boolean) -> Unit,
                alarm: Boolean, onMode: ((Boolean) -> Unit)?, minutes: Int, onLead: (Int) -> Unit,
            ) = key(plan.owner, target) {
                val alarmTarget = if (target == ReminderTarget.Class) ReminderTarget.ClassAlarm else ReminderTarget.ExamAlarm
                // Start collapsed. A switch tap can precede the permission result and the saved setting.
                var showDetails by rememberSaveable { mutableStateOf(false) }
                val expanded = checked && showDetails
                val title = stringResource(label)
                fun toggle() {
                    showDetails = !checked
                    when {
                        checked -> {
                            if (awaiting == alarmTarget) awaiting = null
                            onChange(false)
                        }
                        permission.notificationsEnabled == true -> onChange(true)
                        unavailable == null -> enable(target)
                    }
                }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        SettingRowSurface(icon, 3, Modifier, onClick = {
                            if (checked) showDetails = !showDetails else toggle()
                        }) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.bodyLarge)
                                ExpandableContent(checked && !expanded) {
                                    val mode = when {
                                        permission.notificationsEnabled == false -> Res.string.class_reminder_blocked
                                        alarm && alarmAllowed && onMode != null -> Res.string.class_reminder_alarm
                                        else -> Res.string.class_reminder_notification
                                    }
                                    Text(
                                        stringResource(mode) + " · " + stringResource(Res.string.timetable_reminder_minutes, minutes),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            if (checked) ExpansionArrow(
                                expanded,
                                contentDescription = stringResource(if (expanded) Res.string.collapse else Res.string.expand),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Switch(
                                checked, null, enabled = checked || unavailable == null,
                                modifier = Modifier.semantics { contentDescription = title }
                                    .toggleable(checked, enabled = checked || unavailable == null, role = Role.Switch) { toggle() },
                            )
                        }
                        ExpandableContent(expanded) {
                            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                if (onMode != null) {
                                    FlowRow(
                                        modifier = Modifier.padding(bottom = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilterChip(
                                            selected = !alarm || !alarmAllowed,
                                            onClick = {
                                                if (awaiting == alarmTarget) awaiting = null
                                                if (alarm) onMode(false)
                                            },
                                            label = { Text(stringResource(Res.string.class_reminder_notification)) },
                                        )
                                        FilterChip(
                                            selected = alarm && alarmAllowed,
                                            enabled = permission.notificationsEnabled == true,
                                            onClick = {
                                                if (!alarmAllowed) {
                                                    if (access.requestAlarm != null) {
                                                        access.requestAlarm { if (it) onMode(true) }
                                                    } else if (alarmSettings != null) {
                                                        openSettings(alarmTarget, alarmSettings)
                                                    }
                                                } else if (!alarm) onMode(true)
                                            },
                                            label = { Text(stringResource(Res.string.class_reminder_alarm)) },
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(stringResource(Res.string.class_reminder_lead), style = MaterialTheme.typography.titleMedium)
                                    if (permission.notificationsEnabled == true && access.exactSettings != null) {
                                        Text(
                                            stringResource(Res.string.class_reminder_may_delay),
                                            modifier = Modifier
                                                .background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.small)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                                LeadTimePicker(minutes, onLead)
                            }
                        }
                    }
                }
            }
            ReminderSwitch(
                ReminderTarget.Class, Res.string.class_reminder_switch, Icons.Outlined.Notifications, settings.enabled, onEnabled,
                settings.alarm, onAlarm, settings.minutes, onMinutes,
            )
            ReminderSwitch(
                ReminderTarget.Exam, Res.string.class_reminder_exam_switch, Icons.Outlined.Event, settings.exams, onExams,
                settings.examAlarm, onExamAlarm, settings.examMinutes, onExamMinutes,
            )
            // Both reminders use the same system permissions. Opening settings here never opts in to an alarm.
            if (enabled) {
                val blocked = permission.notificationsEnabled == false
                val open = when (permission.notificationsEnabled) {
                    false -> permission.openNotificationSettings
                    true -> access.exactSettings
                    null -> null
                }
                if (open != null) ReminderPermissionCard(blocked) { openSettings(null, open) }
                if (permission.notificationsEnabled == true && !failed) NextReminder(plan)
            }
            if (unavailable != null) Text(stringResource(unavailable), color = MaterialTheme.colorScheme.error)
            if (openFailed) Text(stringResource(Res.string.meter_notification_settings_failed), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ReminderPermissionCard(blocked: Boolean, onOpen: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(
                if (blocked) Icons.Outlined.Notifications else Icons.Rounded.Schedule,
                variant = 3, pressed = false, modifier = Modifier.size(32.dp), iconSize = 20.dp,
            )
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(if (blocked) Res.string.class_reminder_blocked else Res.string.class_reminder_exact_settings),
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = onOpen, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                    Text(stringResource(Res.string.class_reminder_go_to_settings))
                }
            }
        }
    }
}

@Composable
private fun LeadTimePicker(minutes: Int, onMinutes: (Int) -> Unit) {
    val custom = minutes !in leadMinutes
    var input by rememberSaveable(minutes) { mutableStateOf<String?>(null) }
    val draft = input
    val chipPadding = PaddingValues(horizontal = 2.dp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (value in leadMinutes) {
            FilterChip(
                selected = draft == null && value == minutes,
                contentPadding = chipPadding,
                onClick = {
                    input = null
                    if (value != minutes) onMinutes(value)
                },
                label = { Text(stringResource(Res.string.exam_minutes, value)) },
            )
        }
        val showValue = draft == null && custom
        val description = stringResource(Res.string.class_reminder_custom_value, minutes)
        FilterChip(
            selected = custom || draft != null,
            contentPadding = chipPadding,
            onClick = { input = if (draft != null) null else if (custom) minutes.toString() else "" },
            label = {
                when {
                    draft != null -> Text(stringResource(Res.string.cancel))
                    showValue -> Text(stringResource(Res.string.exam_minutes, minutes),
                        Modifier.clearAndSetSemantics { contentDescription = description })
                    else -> Text(stringResource(Res.string.class_reminder_custom))
                }
            },
            trailingIcon = if (showValue) ({
                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
            }) else null,
        )
    }
    if (draft != null) {
        val focus = remember { FocusRequester() }
        val parsed = draft.toIntOrNull()?.takeIf { it in reminderMinuteRange }
        val range = "${reminderMinuteRange.first}–${reminderMinuteRange.last}"
        val invalid = draft.isNotEmpty() && parsed == null
        fun applyMinutes() {
            if (parsed == null) return
            input = null
            if (parsed != minutes) onMinutes(parsed)
        }
        Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PomTextField(
                value = draft,
                onValueChange = { input = it },
                inputTransformation = InputTransformation.byValue { old, text ->
                    if (text.length <= 4 && text.all(Char::isDigit)) text else old
                },
                modifier = Modifier.weight(1f).focusRequester(focus),
                label = stringResource(Res.string.class_reminder_minutes),
                placeholder = range,
                isError = invalid,
                supportingText = if (invalid) range else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                onKeyboardAction = { applyMinutes() },
            )
            Button(onClick = ::applyMinutes, enabled = parsed != null) { Text(stringResource(Res.string.confirm)) }
        }
        LaunchedEffect(focus) { focus.requestFocus() }
    }
}

@Composable
private fun NextReminder(plan: ReminderPlan) {
    val now by produceState(Clock.System.now().toEpochMilliseconds(), plan) {
        while (true) {
            value = Clock.System.now().toEpochMilliseconds()
            delay(60_000 - value % 60_000)
        }
    }
    val next = plan.alerts.firstOrNull { it.fire > now }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (next == null) {
                Text(stringResource(plan.hint ?: Res.string.class_reminder_empty))
            } else {
                val at = Instant.fromEpochMilliseconds(next.fire).toLocalDateTime(campusZone)
                val time = timeFormat.format(at.time)
                val whenText = monthDayFormat.format(at.date) + "  " + time
                val label = stringResource(Res.string.class_reminder_next, whenText)
                Text(label, style = MaterialTheme.typography.labelLarge)
                Text(next.title, style = MaterialTheme.typography.titleMedium)
                Text(next.body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
