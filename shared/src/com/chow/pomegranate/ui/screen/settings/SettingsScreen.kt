package com.chow.pomegranate.ui.screen.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Domain
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.VpnKey
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.ui.screen.main.modules.campusVpnAvailable
import com.chow.pomegranate.ui.screen.main.modules.supportsAutomaticVpn
import com.chow.pomegranate.ui.screen.main.modules.supportsVpnRecords
import com.chow.pomegranate.vpn.VpnPreference
import com.chow.pomegranate.vpn_ask
import com.chow.pomegranate.vpn_manual
import com.chow.pomegranate.vpn_records_debug
import com.chow.pomegranate.vpn_connection_policy
import androidx.compose.material.icons.twotone.SpaceDashboard
import androidx.compose.material3.Button
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.BuildConfig
import com.chow.pomegranate.Res
import com.chow.pomegranate.app_language
import com.chow.pomegranate.app_name
import com.chow.pomegranate.apply
import com.chow.pomegranate.auto
import com.chow.pomegranate.check_for_updates
import com.chow.pomegranate.class_reminder
import com.chow.pomegranate.class_reminder_custom
import com.chow.pomegranate.reminder.ClassReminderRoute
import com.chow.pomegranate.reminder.ClassReminderScreen
import com.chow.pomegranate.connection_method
import com.chow.pomegranate.demo_mode
import com.chow.pomegranate.dev_by_chow
import com.chow.pomegranate.downloading
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.AppLanguageSettings
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.ic_logo
import com.chow.pomegranate.language_save_failed
import com.chow.pomegranate.module_style
import com.chow.pomegranate.name_replacements
import com.chow.pomegranate.network.WebVpnSession
import com.chow.pomegranate.next_week
import com.chow.pomegranate.previous_week
import com.chow.pomegranate.ready_to_install
import com.chow.pomegranate.repository.AcademicWeekSelection
import com.chow.pomegranate.reset_to_automatic_week
import com.chow.pomegranate.resume_download
import com.chow.pomegranate.save_failed
import com.chow.pomegranate.service.update.PROJECT_URL
import com.chow.pomegranate.service.update.UpdateInstaller
import com.chow.pomegranate.set_current_week
import com.chow.pomegranate.settings
import com.chow.pomegranate.settings_about
import com.chow.pomegranate.settings_advanced
import com.chow.pomegranate.settings_appearance
import com.chow.pomegranate.settings_mcp
import com.chow.pomegranate.settings_preferences
import com.chow.pomegranate.settings_project
import com.chow.pomegranate.ui.component.AnimatedLazyColumn
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.DropdownArrow
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.component.PomLoadingIndicator
import com.chow.pomegranate.ui.component.PomSettingRow
import com.chow.pomegranate.ui.component.PomSettingValueRow
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.component.rememberCurrentDate
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.login.ConnectionSettingsRoute
import com.chow.pomegranate.ui.screen.login.connectionPolicyLabel
import com.chow.pomegranate.ui.screen.main.modules.LocalModuleStyle
import com.chow.pomegranate.ui.screen.main.modules.ModuleStyle
import com.chow.pomegranate.ui.theme.PomegranateExpressiveTheme
import com.chow.pomegranate.ui.theme.ThemeMode
import com.chow.pomegranate.update_available
import com.chow.pomegranate.update_startup_prompt
import com.chow.pomegranate.version_history
import com.chow.pomegranate.week
import com.chow.pomegranate.week_number
import com.chow.pomegranate.week_tooltip
import com.chow.pomegranate.week_twenty
import com.chow.pomegranate.week_zero
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

internal class DesktopSettings(
    val host: @Composable () -> Unit,
    val item: @Composable () -> Unit,
    val dialog: @Composable (McpDialogRoute) -> Unit,
    val verification: @Composable (McpVerificationRoute) -> Unit,
    val permissions: @Composable () -> Unit,
)

internal val LocalDesktopSettings = staticCompositionLocalOf<DesktopSettings?> { null }

@Serializable
internal data object McpPermissionsRoute : NavKey

// Request details, credentials and pending decisions never enter saved navigation state.
@Serializable
internal data class McpVerificationRoute(val id: String) : NavKey

@Serializable
internal data class McpDialogRoute(val requestId: String? = null) : NavKey

/**
 * 设置页导航入口。
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun EntryProviderScope<NavKey>.settingsEntry(updateInstaller: UpdateInstaller?) {
    entry<SettingsRoute> { SettingsContent(viewModel = koinViewModel<SettingsViewModel>(), updateInstaller = updateInstaller) }
    entry<AppUpdateRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        AppUpdateSheet(
            it,
            updateInstaller
        )
    }
    entry<VersionHistoryRoute>(
        metadata = ListDetailSceneStrategy.listPane(
            sceneKey = "versions",
            detailPlaceholder = { VersionDetailsScreen(null, updateInstaller) },
        ),
    ) { VersionHistoryScreen(updateInstaller) }
    entry<VersionDetailsRoute>(
        metadata = ListDetailSceneStrategy.detailPane(sceneKey = "versions") +
            BottomSheetSceneStrategy.adaptiveDetail(scrollBottomInset = true),
    ) { VersionDetailsScreen(it.tag, updateInstaller) }
    entry<WeekSettingRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { WeekSettingSheet(it) }
    entry<McpPermissionsRoute>(metadata = BottomSheetSceneStrategy.bottomSheet(maxWidth = 620.dp)) {
        LocalDesktopSettings.current?.permissions?.invoke()
    }
    entry<McpVerificationRoute> { route -> LocalDesktopSettings.current?.verification?.invoke(route) }
    entry<McpDialogRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        LocalDesktopSettings.current?.dialog?.invoke(route)
    }
    entry<ClassReminderRoute> { ClassReminderScreen() }
    entry<ClassroomRulesRoute> { ClassroomRulesScreen() }
    entry<ClassroomRuleEditorRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        ClassroomRuleEditorSheet(
            it
        )
    }
    entry<ClassroomBuiltinRulesRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        ClassroomBuiltinRulesSheet(
            it
        )
    }
    entry<ClassroomRuleDeleteRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        ClassroomRuleDeleteDialog(
            it
        )
    }
}

/**
 * 设置页路由。
 */
@Serializable
data object SettingsRoute : NavKey

@Serializable
data class WeekSettingRoute(
    val week: Int,
    val manual: Boolean = false,
    val date: LocalDate? = null
) : NavKey

private data class WeekSelection(val week: Int?, val date: LocalDate?)

@Composable
private fun pendingUpdateLabel(): String? {
    val updates = LocalAppUpdateViewModel.current ?: return null
    val state by updates.state.collectAsState()
    val latest by updates.latest.collectAsState()
    val label = when (state) {
        is AppUpdateState.Downloading -> Res.string.downloading
        is AppUpdateState.Paused -> Res.string.resume_download
        is AppUpdateState.Ready -> Res.string.ready_to_install
        is AppUpdateState.Available -> Res.string.update_available
        null -> if (latest != null) Res.string.update_available else return null
    }
    return stringResource(label)
}

@Preview
@Composable
private fun SettingsContentPreview() {
    PomegranateExpressiveTheme {
        SettingsContent()
    }
}


/**
 * 设置页内容。
 */
@Composable
private fun SettingsContent(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel? = null,
    updateInstaller: UpdateInstaller? = null,
) {
    val backStack = LocalBackStack.current
    if (viewModel != null) {
        ResultEffect<WeekSelection> { viewModel.setWeek(it.week, it.date) }
        val snackbar = LocalSnackbarHostState.current
        val saveFailed = stringResource(Res.string.save_failed)
        LaunchedEffect(viewModel, saveFailed) {
            viewModel.saveErrors.collect { snackbar.showSnackbar(saveFailed) }
        }
    }
    val today = rememberCurrentDate()
    LaunchedEffect(today) { viewModel?.updateDate(today) }

    val updates = LocalAppUpdateViewModel.current
    val desktopSettings = LocalDesktopSettings.current
    val scope = rememberCoroutineScope()
    val language = LocalAppLanguage.current
    val snackbar = if (updates != null) LocalSnackbarHostState.current else null
    var checking by remember { mutableStateOf(false) }

    fun checkForUpdates() {
        if (updates == null || snackbar == null || checking || backStack.lastOrNull() != SettingsRoute) return
        checking = true
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val message = try {
                updates.checkFromSettings(updateInstaller)
            } finally {
                checking = false
            }
            if (backStack.lastOrNull() != SettingsRoute) return@launch
            if (message == null) backStack.add(AppUpdateRoute())
            else snackbar.showSnackbar(language.text(message))
        }
    }

    // 主题模式
    val themeMode = viewModel?.themeMode?.collectAsState()?.value ?: ThemeMode.Auto

    // 周次
    val week = viewModel?.week?.collectAsState()?.value ?: AcademicWeekSelection()
    val weekSetting = WeekSettingRoute(week.week ?: 0, week.manual, today)
    val demoMode = viewModel?.demoMode?.collectAsState()?.value == true
    val demoModeLabel = stringResource(Res.string.demo_mode)
    val demoModeError = viewModel?.demoModeError?.collectAsState()?.value
    val connection = if (viewModel != null && !demoMode) koinInject<WebVpnSession>() else null
    val gateway = if (demoMode) koinInject<DemoModeRepository>().webVpn else connection?.state
    val connectionState = gateway?.collectAsState()?.value
    LaunchedEffect(connection) { connection?.initialize() }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopBar(
                onBack = {
                    backStack.removeLastOrNull()
                },
            )
        },
    ) { innerPadding ->
        AnimatedLazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 720.dp)
                .fillMaxWidth(),
            contentPadding = innerPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "theme") {
                SectionHeading(Res.string.settings_appearance)
                ThemeModeSetting(
                    themeMode = themeMode,
                    onThemeModeChange = { viewModel?.setThemeMode(it) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }

            item(key = "module_style") {
                ModuleStyleSetting(LocalModuleStyle.current) { viewModel?.setModuleStyle(it) }
            }

            item(key = "language") { LanguageSetting(viewModel != null) }

            item(key = "week") {
                SectionHeading(Res.string.settings_preferences, Modifier.padding(top = 12.dp))
                PomSettingRow(
                    stringResource(Res.string.week), Icons.Rounded.CalendarMonth, 2,
                    trailing = {
                        val label = stringResource(Res.string.week_number, weekSetting.week)
                        Text(
                            if (week.week != null && !week.manual) "${stringResource(Res.string.auto)} · $label" else label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    onClick = { backStack.add(weekSetting) })
            }

            item(key = "class_reminder") {
                PomSettingRow(
                    stringResource(Res.string.class_reminder), Icons.Outlined.Notifications, 3,
                    onClick = { backStack.add(ClassReminderRoute) })
            }

            item(key = "replacements") {
                PomSettingRow(
                    stringResource(Res.string.name_replacements), Icons.Rounded.Domain, 4,
                    onClick = { backStack.add(ClassroomRulesRoute) })
            }

            item(key = "connection") {
                SectionHeading(Res.string.settings_advanced, Modifier.padding(top = 12.dp))
                PomSettingValueRow(
                    stringResource(Res.string.connection_method), Icons.Rounded.Language, 3,
                    value = connectionState?.policy?.let { connectionPolicyLabel(it) } ?: stringResource(Res.string.auto),
                    onClick = { backStack.add(ConnectionSettingsRoute) })
            }

            if (campusVpnAvailable && viewModel != null) item(key = "vpnPreference") {
                val mode by remember(viewModel, demoMode) { viewModel.vpnPreference(demoMode) }
                    .collectAsState(VpnPreference.default)
                val choices = VpnPreference.entries.filter { supportsAutomaticVpn || it != VpnPreference.Automatic }
                DropdownSetting(
                    title = Res.string.vpn_connection_policy,
                    icon = Icons.Rounded.VpnKey,
                    variant = 1,
                    selected = mode.takeIf { it in choices } ?: VpnPreference.Ask,
                    choices = choices,
                    label = {
                        when (it) {
                            VpnPreference.Ask -> Res.string.vpn_ask
                            VpnPreference.Automatic -> Res.string.auto
                            VpnPreference.Manual -> Res.string.vpn_manual
                        }
                    },
                    onSelect = { viewModel.setVpnPreference(demoMode, it) },
                )
            }

            if (campusVpnAvailable && (supportsVpnRecords || demoMode) && viewModel != null) item(key = "vpnRecording") {
                val enabled by remember(viewModel, demoMode) { viewModel.vpnRecording(demoMode) }.collectAsState(false)
                PomSettingRow(
                    stringResource(Res.string.vpn_records_debug), Icons.Outlined.History, 1,
                    modifier = Modifier.semantics {
                        role = Role.Switch
                        toggleableState = ToggleableState(enabled)
                    },
                    trailing = { Switch(checked = enabled, onCheckedChange = null) },
                    onClick = { viewModel.setVpnRecording(demoMode, !enabled) },
                )
            }

            item(key = "demo") {
                PomSettingRow(
                    demoModeLabel, Icons.Rounded.Science, 1,
                    modifier = Modifier.semantics {
                        role = Role.Switch
                        toggleableState = ToggleableState(demoMode)
                    },
                    trailing = { Switch(checked = demoMode, onCheckedChange = null) },
                    onClick = { viewModel?.setDemoMode(!demoMode) })
                demoModeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }

            if (desktopSettings != null) item(key = "mcp") {
                SectionHeading(Res.string.settings_mcp, Modifier.padding(top = 12.dp))
                desktopSettings.item()
            }

            item(key = "app") {
                SectionHeading(Res.string.settings_about, Modifier.padding(top = 12.dp))
                AppInfo(
                    updateLabel = pendingUpdateLabel(),
                    checking = checking,
                    onUpdate = if (updates == null) null else ::checkForUpdates,
                )
            }

            if (updates != null) item(key = "startup") {
                val enabled by updates.startupPromptsEnabled.collectAsState()
                val error by updates.startupPromptsError.collectAsState()
                PomSettingRow(
                    stringResource(Res.string.update_startup_prompt),
                    Icons.Outlined.Notifications,
                    0,
                    modifier = Modifier.semantics {
                        role = Role.Switch
                        toggleableState = ToggleableState(enabled)
                    },
                    trailing = { Switch(checked = enabled, onCheckedChange = null) },
                    onClick = { updates.setStartupPromptsEnabled(!enabled) },
                )
                error?.let {
                    Text(
                        stringResource(it), Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            item(key = "history") {
                PomSettingRow(
                    stringResource(Res.string.version_history), Icons.Outlined.History, 1,
                    onClick = { backStack.add(VersionHistoryRoute) },
                )
            }

            item(key = "project") { ProjectRow() }
        }
    }
}

@Composable
private fun SectionHeading(title: StringResource, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(title),
        modifier = modifier.padding(start = 4.dp, bottom = 10.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun ModuleStyleSetting(selected: ModuleStyle, onSelect: (ModuleStyle) -> Unit) {
    DropdownSetting(
        title = Res.string.module_style,
        icon = Icons.TwoTone.SpaceDashboard,
        variant = 1,
        selected = selected,
        choices = ModuleStyle.entries,
        label = ModuleStyle::title,
        onSelect = onSelect,
    )
}

@Composable
private fun LanguageSetting(enabled: Boolean) {
    val preferences = if (enabled) koinInject<AppLanguageSettings>() else null
    val language = LocalAppLanguage.current
    val saveError = stringResource(Res.string.language_save_failed)
    val snackbar = if (enabled) LocalSnackbarHostState.current else null
    val scope = rememberCoroutineScope()

    DropdownSetting(
        title = Res.string.app_language,
        icon = Icons.Rounded.Language,
        variant = 0,
        selected = language,
        choices = AppLanguage.entries,
        label = AppLanguage::title,
    ) { choice ->
        if (preferences != null) scope.launch {
            try {
                preferences.set(choice)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbar?.showSnackbar(saveError)
            }
        }
    }
}

@Composable
private fun <T> DropdownSetting(
    title: StringResource,
    icon: ImageVector,
    variant: Int,
    selected: T,
    choices: List<T>,
    label: (T) -> StringResource,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    PomSettingValueRow(
        title = stringResource(title),
        icon = icon,
        variant = variant,
        trailing = {
            SettingDropdownValue(expanded, { expanded = false }, selected, choices, label, onSelect)
        },
        onClick = { expanded = true },
    )
}

@Composable
internal fun MenuCheckmark(checked: Boolean, modifier: Modifier = Modifier, onShown: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val motion = MaterialTheme.motionScheme
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(checked) {
        progress.animateTo(if (checked) 1f else 0f, if (checked) tween(160) else motion.fastEffectsSpec())
        if (checked) shown()
    }
    Icon(
        Icons.Rounded.Check, contentDescription = null,
        modifier = modifier.size(20.dp).graphicsLayer {
            alpha = progress.value.coerceIn(0f, 1f)
            scaleX = .45f + .55f * progress.value
            scaleY = scaleX
        },
    )
}

@Composable
internal fun <T> SettingDropdownValue(
    expanded: Boolean,
    dismiss: () -> Unit,
    selected: T?,
    choices: List<T>,
    label: (T) -> StringResource,
    onSelect: (T) -> Unit,
    mixedLabel: StringResource = Res.string.class_reminder_custom,
) {
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(selected?.let(label) ?: mixedLabel),
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            DropdownArrow(expanded, tint = MaterialTheme.colorScheme.primary)
        }
        var pending by remember(expanded) { mutableStateOf<T?>(null) }
        DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
            choices.forEach { choice ->
                val checked = (pending ?: selected) == choice
                DropdownMenuItem(
                    modifier = Modifier.semantics { this.selected = checked },
                    text = { Text(stringResource(label(choice))) },
                    trailingIcon = {
                        MenuCheckmark(checked) {
                            if (pending == choice && expanded) dismiss()
                        }
                    },
                    onClick = {
                        if (pending == null) {
                            if (choice == selected) dismiss() else {
                                // 立即提交选择，等新勾选标记出现后再关闭菜单。
                                pending = choice
                                onSelect(choice)
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * 顶部导航。
 */
@Composable
private fun TopBar(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PomTopAppBar(
        title = {
            Text(
                stringResource(Res.string.settings),
            )
        },
        modifier = modifier,
        navigationIcon = {
            // 返回按钮
            BackIconButton(
                onClick = onBack,
            )
        },
    )
}

@Composable
private fun ProjectRow() {
    val uriHandler = LocalUriHandler.current
    Surface(
        onClick = { uriHandler.openUri(PROJECT_URL) },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(
                Icons.Rounded.Code, 2, pressed = false,
                modifier = Modifier.size(32.dp), iconSize = 20.dp,
            )
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_project), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(Res.string.dev_by_chow), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AppInfo(updateLabel: String?, checking: Boolean = false, onUpdate: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val action = if (onUpdate == null) Modifier else Modifier.clickable(
        role = Role.Button,
        enabled = !checking,
        onClickLabel = stringResource(Res.string.check_for_updates),
        onClick = onUpdate,
    )
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().then(action).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(Res.drawable.ic_logo), null, Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.titleMedium)
                    if (updateLabel != null) Surface(shape = CircleShape, color = colors.primaryContainer) {
                        Text(
                            updateLabel, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                Text(
                    BuildConfig.versionName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            if (checking) PomLoadingIndicator(size = 24.dp)
        }
    }
}

/** 周次独立选择目的地，设置页只展示当前值。 */
@Composable
private fun WeekSettingSheet(route: WeekSettingRoute) {
    val slider = rememberSliderState(
        value = route.week.coerceIn(0, 20).toFloat(),
        steps = 19,
        trackRange = 0f..20f,
    )
    val draft = slider.value.roundToInt()
    val backStack = LocalBackStack.current
    val results = LocalResultEventBus.current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            stringResource(Res.string.set_current_week),
            style = MaterialTheme.typography.titleLarge
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(
                onClick = { slider.value -= 1f },
                enabled = draft > 0
            ) { Icon(Icons.Rounded.Remove, stringResource(Res.string.previous_week)) }
            Text(
                stringResource(Res.string.week_number, draft),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
            FilledTonalIconButton(
                onClick = { slider.value += 1f },
                enabled = draft < 20
            ) { Icon(Icons.Rounded.Add, stringResource(Res.string.next_week)) }
        }
        val weekLabel = stringResource(Res.string.week)
        Column {
            Slider(
                state = slider,
                onValueChange = { slider.value = it },
                onValueChangeFinished = null,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = weekLabel })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(Res.string.week_zero),
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    stringResource(Res.string.week_twenty),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        Text(
            stringResource(Res.string.week_tooltip), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                results.sendResult(WeekSelection(draft, route.date))
                backStack.removeLastOrNull()
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.apply)) }
            if (route.manual) {
                TextButton(
                    onClick = {
                        results.sendResult(WeekSelection(null, route.date))
                        backStack.removeLastOrNull()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(Res.string.reset_to_automatic_week)) }
            }
        }
    }
}
