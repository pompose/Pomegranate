package com.chow.pomegranate.mcp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.*
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.i18n.AppLanguageSettings
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.tool.clipboard.writePlainText
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.feature.observeRoomPlan
import com.chow.pomegranate.ui.screen.settings.DesktopSettings
import com.chow.pomegranate.ui.screen.login.LoginScreen
import com.chow.pomegranate.ui.screen.login.LoginVerification
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.login.SecondClassLoginRoute
import com.chow.pomegranate.ui.screen.login.WebVpnLoginRoute
import com.chow.pomegranate.ui.screen.settings.McpVerificationRoute
import com.chow.pomegranate.ui.screen.settings.McpDialogRoute
import com.chow.pomegranate.ui.screen.settings.McpPermissionsRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.currentKoinScope
import org.koin.compose.koinInject
import org.koin.core.scope.Scope

private const val START = "start"

@Composable
internal fun desktopMcpSettings(service: DesktopMcp, open: () -> Unit): DesktopSettings {
    val onOpen by rememberUpdatedState(open)
    return remember(service) {
        DesktopSettings(
            host = { McpHost(service) { onOpen() } },
            item = { McpSettings(service) },
            dialog = { route -> McpDialog(service, route) },
            permissions = { PermissionsDestination(service) },
            verification = { route ->
                val stack = LocalBackStack.current
                val challenge = service.challenge?.takeIf { it.first == route }?.second
                if (challenge == null) {
                    LaunchedEffect(route) { if (stack.lastOrNull() == route) stack.popDestination() }
                } else LoginScreen(
                    initialTarget = challenge.request.target,
                    gatewayOnly = challenge.gatewayOnly,
                    verification = challenge,
                )
            },
        )
    }
}

@Composable
private fun McpHost(service: DesktopMcp, open: () -> Unit) {
    val stack = LocalBackStack.current
    val snackbar = LocalSnackbarHostState.current
    val openWindow by rememberUpdatedState(open)
    val verificationScope = rememberCoroutineScope()
    DisposableEffect(service, stack) {
        service.navigate = { route ->
            withContext(Dispatchers.Main.immediate) {
                if (stack.lastOrNull() is McpDialogRoute || stack.lastOrNull() == McpPermissionsRoute) {
                    throw QueryError("Finish the current dialog first.")
                }
                if (route in stack && stack.lastOrNull() != route) throw QueryError("Page already open.")
                openWindow()
                if (stack.lastOrNull() != route) stack.add(route)
            }
        }
        service.verify = { verification ->
            withContext(Dispatchers.Main.immediate) {
                if (stack.any { it is McpVerificationRoute || it is LoginRoute || it is SecondClassLoginRoute || it is WebVpnLoginRoute }) {
                    throw QueryError("Finish the current login first.")
                }
                val route = McpVerificationRoute(java.util.UUID.randomUUID().toString())
                val navigate = service.navigate ?: throw QueryError("App window unavailable.")
                navigate(route)
                service.challenge = route to verification
                verificationScope.launch {
                    try {
                        combine(snapshotFlow { route in stack }, service.status) { present, status ->
                            present && status is McpStatus.Running
                        }.takeWhile { it }.collect()
                        stack.remove(route)
                    } finally {
                        if (service.challenge?.first == route) service.challenge = null
                    }
                }
            }
        }
        onDispose {
            service.navigate = null
            service.verify = null
            service.challenge = null
        }
    }
    val saveFailed by rememberUpdatedState(stringResource(Res.string.save_failed))
    LaunchedEffect(service) {
        service.saveErrors.collect { snackbar.showSnackbar(saveFailed) }
    }
    val started by rememberUpdatedState(stringResource(Res.string.mcp_started))
    val stopped by rememberUpdatedState(stringResource(Res.string.mcp_stopped))
    val failed by rememberUpdatedState(stringResource(Res.string.mcp_failed))
    LaunchedEffect(service) {
        var previous = service.status.value
        service.status.collectLatest { status ->
            val changed = status != previous && !(previous == McpStatus.Starting && status == McpStatus.Off) &&
                !(previous is McpStatus.Running && status is McpStatus.Running)
            previous = status
            if (changed) when (status) {
                McpStatus.Failed -> snackbar.showSnackbar(failed)
                McpStatus.Off -> snackbar.showSnackbar(stopped)
                is McpStatus.Running -> snackbar.showSnackbar(started)
                else -> Unit
            }
        }
    }
    val session = koinInject<SessionManager>()
    val preferences = koinInject<AppPreferenceRepository>()
    val koin = currentKoinScope()
    val appScope = LocalAppCoroutineScope.current
    LaunchedEffect(service, appScope) {
        if (appScope == null) return@LaunchedEffect
        val port = preferences.get(PORT_KEY)?.toIntOrNull()?.takeIf { it in portRange } ?: DEFAULT_PORT
        service.start(appScope, session.localAccount, port, McpStartup(preferences, koin.get()), restore = true) {
            registerAll(koin, it, service::showVerification)
        }
    }
    LaunchedEffect(service, stack) {
        service.pending.collectLatest { prompt ->
            if (prompt == null) return@collectLatest
            val route = McpDialogRoute(prompt.id)
            try {
                if (stack.lastOrNull() == McpPermissionsRoute) return@collectLatest
                open()
                stack.add(route)
                snapshotFlow { stack.lastOrNull() }.takeWhile { it == route }.collect()
            } finally {
                prompt.decision.complete(Decision.Deny)
                stack.remove(route)
            }
        }
    }
}

@Composable
private fun savedPort(): Int? {
    val preferences = koinInject<AppPreferenceRepository>()
    val raw by remember(preferences) { preferences.observe(PORT_KEY) }.collectAsState(initial = "")
    if (raw == "") return null
    return raw?.toIntOrNull()?.takeIf { it in portRange } ?: DEFAULT_PORT
}

@Composable
private fun McpSettings(service: DesktopMcp) {
    val status by service.status.collectAsState()
    val port = savedPort() ?: return
    val stack = LocalBackStack.current
    McpCard(
        status, port, onPort = { stack.add(McpDialogRoute()) },
        onPermissions = { stack.add(McpPermissionsRoute) },
    ) { enable ->
        if (enable) stack.add(McpDialogRoute(START)) else service.stop()
    }
}

@Composable
internal fun McpCard(
    status: McpStatus, port: Int, onPort: () -> Unit, onPermissions: () -> Unit, onToggle: (Boolean) -> Unit,
) {
    val running = status is McpStatus.Running || status == McpStatus.Stopping
    val enabled = status != McpStatus.Starting && status != McpStatus.Stopping
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PomSettingRow(
            stringResource(if (status is McpStatus.Running && status.guest) Res.string.mcp_guest else Res.string.mcp_title),
            Icons.Rounded.Hub, 2,
            modifier = Modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(running)
            },
            trailing = { Switch(checked = running, onCheckedChange = null, enabled = enabled) },
        ) { if (enabled) onToggle(!running) }
        if (enabled) {
            PomSettingValueRow(stringResource(Res.string.mcp_port), Icons.Rounded.SettingsEthernet, 3, port.toString(), onPort)
        }
        if (status is McpStatus.Running) {
            val rules by status.permissions.rules.collectAsState()
            PomSettingValueRow(
                stringResource(Res.string.mcp_permissions), Icons.Rounded.AdminPanelSettings, 3,
                stringResource(rules.permissionMode()?.label ?: Res.string.class_reminder_custom), onPermissions,
            )
            ConnectionRow(
                stringResource(Res.string.mcp_address), Icons.Rounded.Link, 1, status.url, status.url,
                stringResource(Res.string.copy_link), stringResource(Res.string.link_copied),
            )
            ConnectionRow(
                stringResource(Res.string.mcp_token), Icons.Rounded.VpnKey, 3, "•••• •••• ••••", status.token,
                stringResource(Res.string.mcp_copy_token), stringResource(Res.string.mcp_token_copied),
            )
        }
    }
}

@Composable
private fun McpDialog(service: DesktopMcp, route: McpDialogRoute) {
    val stack = LocalBackStack.current
    val close = { if (stack.lastOrNull() == route) stack.popDestination(); Unit }
    val port = savedPort() ?: return
    val scope = LocalAppCoroutineScope.current ?: return
    val session = koinInject<SessionManager>()
    val koin = currentKoinScope()
    val preferences = koinInject<AppPreferenceRepository>()
    val snackbar = LocalSnackbarHostState.current
    val failed = stringResource(Res.string.save_failed)
    val saved = stringResource(Res.string.mcp_port_saved)
    when (route.requestId) {
        null -> {
            val switched = stringResource(Res.string.mcp_port_changed)
            val busy = stringResource(Res.string.mcp_port_busy)
            val unavailable = stringResource(Res.string.mcp_port_failed)
            McpPortDialog(port, close) { number ->
                val status = service.status.value
                close()
                scope.launch {
                    val message = try {
                        when (status) {
                            is McpStatus.Running -> when (service.changePort(status, number)) {
                                PortChange.Saved -> switched
                                PortChange.Busy -> busy
                                PortChange.Failed -> unavailable
                            }
                            McpStatus.Off, McpStatus.Failed -> {
                                preferences.set(PORT_KEY, number.toString())
                                saved
                            }
                            else -> busy
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed
                    }
                    snackbar.showSnackbar(message)
                }
            }
        }
        START -> {
            // Wait for the first real emission. A null account is a valid guest, not a loading state.
            var ready by remember(session) { mutableStateOf(false) }
            var owner by remember(session) { mutableStateOf<LocalAccount?>(null) }
            LaunchedEffect(session) {
                owner = session.localAccount.first()
                ready = true
                session.localAccount.takeWhile { it == owner }.collect()
                close()
            }
            if (!ready) return
            AlertDialog(
                onDismissRequest = close,
                title = { Text(stringResource(Res.string.mcp_start)) },
                text = {
                    Text(stringResource(if (owner == null) Res.string.mcp_guest_access else Res.string.mcp_access),
                        Modifier.verticalScroll(rememberScrollState()))
                },
                confirmButton = {
                    TextButton(onClick = {
                        close()
                        service.start(scope, session.localAccount, port, McpStartup(preferences, koin.get())) {
                            registerAll(koin, it, service::showVerification)
                        }
                    }) { Text(stringResource(Res.string.confirm)) }
                },
                dismissButton = { TextButton(close) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        else -> {
            val pending by service.pending.collectAsState()
            val prompt = pending?.takeIf { it.id == route.requestId }
            if (prompt == null) {
                LaunchedEffect(route) { close() }
                return
            }
            McpRequestDialog(prompt) { decision ->
                if (stack.lastOrNull() == route && prompt === service.pending.value) {
                    prompt.decision.complete(decision)
                    close()
                }
            }
        }
    }
}

@Composable
private fun ConnectionRow(
    title: String, icon: ImageVector, variant: Int, display: String, value: String,
    copyLabel: String, confirmation: String,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val failed = stringResource(Res.string.clipboard_copy_failed)
    var copies by remember(value) { mutableIntStateOf(0) }
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copies) {
        if (copies > 0) {
            copied = true
            delay(2_000)
            copied = false
        }
    }
    SettingRowSurface(icon, variant, Modifier, onClick = {
        scope.launch {
            val message = try {
                clipboard.writePlainText(value)
                copies++
                confirmation
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed
            }
            snackbar.currentSnackbarData?.takeIf { it.visuals.message == message }?.dismiss()
            snackbar.showSnackbar(message)
        }
    }) {
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
            Text(display, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, copyLabel,
            Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

internal fun McpTools.registerAll(
    scope: Scope, owner: LocalAccount?,
    verify: suspend (LoginVerification) -> Unit = { throw QueryError("Verification unavailable.") },
) {
    registerLoginTools(scope.get(), owner, { scope.get() }, verify)
    if (owner == null) return registerPublicCampusTools(scope)
    val weeks = scope.get<AcademicWeekRepository>()
    val language = scope.get<AppLanguageSettings>()
    val exams = scope.get<PersonalExamRepository>()
    val preferences = scope.get<AppPreferenceRepository>()
    registerAcademicTools(AcademicQueries(
        week = { date -> weeks.savedWeeks(owner, currentLocalDate()).first().week(date) },
        schedule = { date, days ->
            scope.get<TodayScheduleRepository>().saved(owner, currentLocalDate(), language.language.first(), date, days).first()
        },
        school = { term -> scope.get<SchoolTimetableRepository>().readSavedEntry(owner, term) },
        calendar = { term -> scope.get<CampusCalendarRepository>().readSaved(owner, term) },
        exams = { term -> exams.observe(owner, term).first() },
        plan = { term ->
            val index = preferences.get(PreferenceKeys.CAMPUS)?.toIntOrNull()
            val campus = Campus.entries.getOrNull(index ?: -1) ?: Campus.Canton
            campus to observeRoomPlan(owner, term, scope.get(), exams).first()
        },
    ))
    registerStudyTools(scope, owner)
    registerCampusTools(scope, owner)
    registerCourseTools(scope.get(), scope.get(), owner, scope.get())
    registerLocalActions(scope, owner)
    registerPreferenceTools(scope, owner.isDemo)
    registerAccountTools(scope.get(), owner, scope.get())
    registerDesktopPreferences(scope, owner.isDemo)
    registerRoomTools(scope, owner.isDemo)
}

@Composable
internal fun McpPortDialog(port: Int, close: () -> Unit, save: (Int) -> Unit) {
    val value = rememberTextFieldState(port.toString())
    val number = value.text.toString().toIntOrNull()?.takeIf { it in portRange }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(Res.string.mcp_port)) },
        text = {
            OutlinedTextField(
                state = value,
                inputTransformation = {
                    if (length > 5 || asCharSequence().any { it !in '0'..'9' }) revertAllChanges()
                },
                label = { Text("1024–65535") }, lineLimits = TextFieldLineLimits.SingleLine, isError = number == null,
            )
        },
        confirmButton = {
            TextButton(enabled = number != null && number != port, onClick = { number?.let(save) }) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(Res.string.cancel)) } },
    )
}
