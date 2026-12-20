package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.electricity_energy_unit
import com.chow.pomegranate.meter_access
import com.chow.pomegranate.meter_account
import com.chow.pomegranate.meter_background_unavailable
import com.chow.pomegranate.meter_channels
import com.chow.pomegranate.meter_confirmed
import com.chow.pomegranate.meter_daily
import com.chow.pomegranate.meter_disable_system
import com.chow.pomegranate.meter_incomplete
import com.chow.pomegranate.meter_low
import com.chow.pomegranate.meter_mail
import com.chow.pomegranate.meter_mail_settings
import com.chow.pomegranate.meter_monthly
import com.chow.pomegranate.meter_notification_settings
import com.chow.pomegranate.meter_notification_settings_failed
import com.chow.pomegranate.meter_recipient_count
import com.chow.pomegranate.meter_refresh_time
import com.chow.pomegranate.meter_report_time
import com.chow.pomegranate.meter_reports
import com.chow.pomegranate.meter_status_balance
import com.chow.pomegranate.meter_status_both_failed
import com.chow.pomegranate.meter_status_checked
import com.chow.pomegranate.meter_status_incomplete
import com.chow.pomegranate.meter_status_mail_failed
import com.chow.pomegranate.meter_status_system_failed
import com.chow.pomegranate.meter_status_unreachable
import com.chow.pomegranate.meter_system
import com.chow.pomegranate.meter_threshold
import com.chow.pomegranate.meter_weekly
import com.chow.pomegranate.not_set
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.service.electricity.*
import com.chow.pomegranate.timetable_more_actions
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.utils.timeFormat
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun MeterPolling() {
    val repository = koinInject<MeterAlertRepository>()
    LaunchedEffect(repository) { repository.poll() }
}

@Composable
internal fun MeterSettingsScreen(room: String, model: MeterSettingsViewModel = koinViewModel()) {
    val stack = LocalBackStack.current
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val confirmedMessage = stringResource(Res.string.meter_confirmed)
    val demo = model.demo
    val access = if (demo) null else rememberMeterAccess(false)
    val config = model.config ?: return LoadingContent()
    val status by remember(model, room, demo) { model.status(room) }.collectAsStateWithLifecycle(null)
    var requesting by remember { mutableStateOf(false) }
    var pendingEnable by rememberSaveable { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<StringResource?>(null) }
    LaunchedEffect(model, room) { model.load(room) }
    val settings = model.settings ?: return LoadingContent()
    val busy = model.busy || requesting
    val blocked = access?.notificationsEnabled == false

    fun update(options: MeterOptions, confirmed: Boolean = false) {
        if (busy || options.room != room || options == settings) return
        feedback = null
        if (!options.valid() || (options.email && config.account(options.accountId) == null)) {
            feedback = Res.string.meter_incomplete
            return
        }
        if (!confirmed && options.needsMailConfirmation(settings)) {
            model.confirmation = options
            stack.add(MeterConfirmMailRoute(room))
            return
        }
        fun persist(allowed: Boolean) {
            requesting = false
            if (!allowed) {
                feedback = Res.string.meter_access
                return
            }
            // 点击后立即返回也要完成本次写入。
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                if (model.save(options)) snackbar.showSnackbar(confirmedMessage)
            }
        }
        if (!demo && options.active && !settings.active) {
            if (access == null) return
            requesting = true
            access.requestNetwork(::persist)
        } else persist(true)
    }
    ResultEffect<MeterMailChange> { update(it.options, it.confirmed) }
    val account = config.account(settings.accountId)
    fun pickAccount() {
        if (!busy) stack.add(MeterAccountsRoute(room))
    }
    ResultEffect<MeterTimeSelection> {
        update(if (it.refresh) settings.copy(refreshTime = it.time) else settings.copy(reportTime = it.time))
    }
    ResultEffect<MeterLimitSelection> { update(settings.copy(threshold = it.threshold)) }
    LaunchedEffect(access?.notificationsEnabled, pendingEnable) {
        if (pendingEnable && access?.notificationsEnabled == true) {
            update(settings.copy(system = true))
            pendingEnable = false
        }
    }

    fun requestNotifications() {
        if (access == null || busy) return
        requesting = true
        access.requestNotifications { granted ->
            requesting = false
            pendingEnable = !granted
            if (granted) {
                update(settings.copy(system = true))
            } else if (access.openNotificationSettings != null && access.shouldExplainNotifications?.invoke() != true &&
                stack.lastOrNull() is MeterSettingsRoute
            ) {
                stack.add(MeterNotificationRoute(settings = true, channel = access.channelBlocked))
            }
        }
    }

    fun openNotificationSettings(enableOnReturn: Boolean = true) {
        pendingEnable = enableOnReturn
        runCatching { access?.openNotificationSettings?.invoke() }.onFailure {
            pendingEnable = false
            feedback = Res.string.meter_notification_settings_failed
        }
    }

    ResultEffect<MeterNotificationConfirmed> {
        if (it.settings) openNotificationSettings() else requestNotifications()
    }

    fun toggleSystem(enabled: Boolean) {
        pendingEnable = false
        when {
            !enabled || access == null -> update(settings.copy(system = enabled))
            access.channelBlocked -> stack.add(MeterNotificationRoute(settings = true, channel = true))
            access.shouldExplainNotifications?.invoke() == true -> stack.add(MeterNotificationRoute(settings = false))
            else -> requestNotifications()
        }
    }

    val listState = rememberLazyListState()
    Scaffold(topBar = {
        PomTopAppBar(
            title = { Text(electricityRoomFor(null, room)?.label() ?: room) },
            navigationIcon = { BackIconButton(onClick = { stack.popDestination() }) },
            actions = {
                ElectricityInfoButton()
                if (model.busy) PomLoadingIndicator(size = 20.dp)
                if (access?.showNotificationSettingsMenu == true && access.notificationUnavailable == null) {
                    NotificationSettingsMenu { openNotificationSettings(enableOnReturn = false) }
                }
            },
        )
    }, floatingActionButton = { BackToTopButton(listState) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding.withoutBottom()), contentAlignment = Alignment.TopCenter) {
            AnimatedLazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 16.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                (feedback ?: model.feedback)?.let { message ->
                    item("feedback") { Text(stringResource(message), color = MaterialTheme.colorScheme.error) }
                }
                item("channels") { SettingsHeading(Res.string.meter_channels) }
                item("system") {
                    MeterToggle(
                        Res.string.meter_system, Icons.Rounded.Notifications, 0, settings.system && !blocked,
                        busy || access?.notificationUnavailable != null, ::toggleSystem,
                    )
                }
                access?.notificationUnavailable?.let { message ->
                    item("notification-unavailable") { SettingsNote(stringResource(message)) }
                }
                if (blocked && settings.system) item("disable-system") {
                    Box {
                        TextButton(onClick = { toggleSystem(false) }, enabled = !busy) {
                            Text(stringResource(Res.string.meter_disable_system))
                        }
                    }
                }
                item("email") {
                    MeterToggle(Res.string.meter_mail, Icons.Rounded.Email, 1, settings.email, busy) { enabled ->
                        if (enabled && (account == null || !settings.validMail())) pickAccount()
                        else update(settings.copy(email = enabled))
                    }
                }
                if (settings.email) item("sender") {
                    PomSettingValueRow(
                        stringResource(Res.string.meter_account), Icons.Rounded.AccountCircle, 2,
                        value = account?.sender ?: stringResource(Res.string.not_set),
                        onClick = ::pickAccount,
                    )
                }
                if (settings.email && account != null) item("mail-settings") {
                    PomSettingValueRow(
                        stringResource(Res.string.meter_mail_settings), Icons.Rounded.People, 3,
                        value = when (val count = settings.recipients.size) {
                            0 -> stringResource(Res.string.not_set)
                            1 -> settings.recipients.single().address.ifBlank { stringResource(Res.string.not_set) }
                            else -> stringResource(Res.string.meter_recipient_count, count)
                        },
                        onClick = { if (!busy) stack.add(MeterMailRoute(room)) },
                    )
                }
                if (settings.active) {
                    if (access?.backgroundRefreshAvailable == false) {
                        item("background") { SettingsNote(stringResource(Res.string.meter_background_unavailable)) }
                    }
                    item("refresh-time") {
                        PomSettingValueRow(
                            stringResource(Res.string.meter_refresh_time), Icons.Rounded.Update, 0,
                            value = timeFormat.format(settings.refreshTime),
                            onClick = { if (!busy) stack.add(MeterTimeRoute(settings.refreshTime, refresh = true)) },
                        )
                    }
                    item("reports") { SettingsHeading(Res.string.meter_reports) }
                    item("low") {
                        MeterToggle(Res.string.meter_low, Icons.Rounded.ElectricBolt, 2, settings.low, busy) {
                            update(settings.copy(low = it))
                        }
                    }
                    if (settings.low) item("limit") {
                        PomSettingValueRow(
                            stringResource(Res.string.meter_threshold), Icons.Rounded.Tune, 3,
                            value = stringResource(Res.string.electricity_energy_unit, settings.threshold),
                            onClick = { if (!busy) stack.add(MeterLimitRoute(settings.threshold)) },
                        )
                    }
                    item("day") {
                        MeterToggle(Res.string.meter_daily, Icons.Rounded.Today, 0, settings.daily, busy) {
                            update(settings.copy(daily = it))
                        }
                    }
                    item("week") {
                        MeterToggle(Res.string.meter_weekly, Icons.Rounded.DateRange, 1, settings.weekly, busy) {
                            update(settings.copy(weekly = it))
                        }
                    }
                    item("month") {
                        MeterToggle(Res.string.meter_monthly, Icons.Rounded.CalendarMonth, 2, settings.monthly, busy) {
                            update(settings.copy(monthly = it))
                        }
                    }
                    if (settings.daily || settings.weekly || settings.monthly) item("report-time") {
                        PomSettingValueRow(
                            stringResource(Res.string.meter_report_time), Icons.Rounded.Schedule, 3,
                            value = timeFormat.format(settings.reportTime),
                            onClick = { if (!busy) stack.add(MeterTimeRoute(settings.reportTime)) },
                        )
                    }
                }
                if (!demo) status?.let { item("status") { SettingsNote(it.label()) } }
            }
        }
    }
}

@Composable
private fun NotificationSettingsMenu(onSettings: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, stringResource(Res.string.timetable_more_actions))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.meter_notification_settings)) },
                onClick = {
                    expanded = false
                    onSettings()
                },
            )
        }
    }
}

@Composable
internal fun MeterStatus.label(): String = when (outcome) {
    MeterOutcome.Updated -> if (remaining == null) stringResource(Res.string.meter_status_checked, time)
        else stringResource(Res.string.meter_status_balance, time, remaining)
    MeterOutcome.Unreachable -> stringResource(Res.string.meter_status_unreachable, time)
    MeterOutcome.Incomplete -> stringResource(Res.string.meter_status_incomplete, time)
    MeterOutcome.MailFailed -> stringResource(Res.string.meter_status_mail_failed, time)
    MeterOutcome.SystemFailed -> stringResource(Res.string.meter_status_system_failed, time)
    MeterOutcome.BothFailed -> stringResource(Res.string.meter_status_both_failed, time)
}

@Composable
internal fun SettingsHeading(title: StringResource) {
    Text(
        stringResource(title), Modifier.padding(start = 4.dp, top = 4.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun SettingsNote(text: String) {
    Text(
        text, Modifier.padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun MeterToggle(
    title: StringResource,
    icon: ImageVector,
    variant: Int,
    checked: Boolean,
    busy: Boolean,
    change: (Boolean) -> Unit,
) {
    PomSettingRow(
        stringResource(title), icon, variant,
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        trailing = { Switch(checked, onCheckedChange = null, enabled = !busy) },
        onClick = { if (!busy) change(!checked) },
    )
}
