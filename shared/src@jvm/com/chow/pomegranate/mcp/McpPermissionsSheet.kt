package com.chow.pomegranate.mcp

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.*
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.chow.pomegranate.ui.component.LocalAppCoroutineScope
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.settings.McpPermissionsRoute
import com.chow.pomegranate.ui.screen.settings.SettingDropdownValue
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal sealed interface PermissionPage {
    data object Modes : PermissionPage
    data object Groups : PermissionPage
    data class Group(val category: ToolGroup) : PermissionPage

    fun parent() = if (this is Group) Groups else Modes
}

@Composable
internal fun PermissionsDestination(service: DesktopMcp) {
    val status by service.status.collectAsState()
    val running = status as? McpStatus.Running
    val stack = LocalBackStack.current
    val close = { if (stack.lastOrNull() == McpPermissionsRoute) stack.popDestination(); Unit }
    if (running == null) {
        LaunchedEffect(Unit) { close() }
        return
    }
    val snackbar = LocalSnackbarHostState.current
    val scope = LocalAppCoroutineScope.current
    val updated = stringResource(Res.string.mcp_permissions_saved)
    var saving by remember(running) { mutableStateOf(false) }
    val page = remember(running.permissions) { mutableStateOf<PermissionPage>(PermissionPage.Modes) }
    NavigationBackHandler(
        state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
        isBackEnabled = page.value != PermissionPage.Modes && stack.lastOrNull() == McpPermissionsRoute,
        onBackCompleted = { page.value = page.value.parent() },
    )
    key(running.permissions) {
        McpPermissionsSheet(running.permissions, close, saving, page, running.guest) { changes ->
            if (saving || scope == null) return@McpPermissionsSheet
            saving = true
            scope.launch {
                try {
                    running.permissions.save(changes)
                } catch (_: QueryError) {
                    return@launch
                } finally {
                    saving = false
                }
                close()
                snackbar.showSnackbar(updated)
            }
        }
    }
}

private val Access.label get() = when (this) {
    Access.Ask -> Res.string.mcp_ask
    Access.Allow -> Res.string.mcp_allow
    Access.Always -> Res.string.mcp_always
    Access.Block -> Res.string.mcp_block
}

internal val ToolGroup.icon get() = when (this) {
    ToolGroup.Selection -> Icons.AutoMirrored.Rounded.PlaylistAddCheck
    ToolGroup.Timetable -> Icons.Rounded.CalendarMonth
    ToolGroup.Exams -> Icons.AutoMirrored.Rounded.Assignment
    ToolGroup.Study -> Icons.Rounded.School
    ToolGroup.Activities -> Icons.Rounded.Groups
    ToolGroup.Electricity -> Icons.Rounded.Bolt
    ToolGroup.Campus -> Icons.Rounded.Map
    ToolGroup.Settings -> Icons.Rounded.Settings
    ToolGroup.Sync -> Icons.Rounded.Sync
    ToolGroup.Accounts -> Icons.Rounded.ManageAccounts
}

@Composable
private fun RowScope.PermissionValue(label: String, bulk: Boolean = false, value: @Composable () -> Unit) {
    FlowRow(
        Modifier.weight(1f),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.padding(end = 12.dp),
            style = if (bulk) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
        value()
    }
}

@Composable
private fun PermissionRow(
    label: String, selected: Access?, bulk: Boolean = false, default: Boolean = false, choose: (Access) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { expanded = true }.heightIn(min = if (bulk) 56.dp else 50.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (bulk) Icon(Icons.Rounded.Tune, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        PermissionValue(label, bulk) {
            SettingDropdownValue(expanded, { expanded = false }, selected, Access.entries, { it.label }, choose,
                mixedLabel = if (default) Res.string.mcp_default else Res.string.class_reminder_custom)
        }
    }
}

@Composable
private fun ModePicker(
    selected: PermissionMode?,
    guest: Boolean,
    compact: Boolean,
    select: (PermissionMode) -> Unit,
    customize: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    Box {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (mode in PermissionMode.entries) {
                    val checked = mode == selected
                    val background by animateColorAsState(
                        if (checked) colors.primaryContainer.copy(alpha = 0.55f) else colors.surfaceContainerLow,
                    )
                    val icon = when (mode) {
                        PermissionMode.Default -> Icons.Rounded.Shield
                        PermissionMode.ReadOnly -> Icons.Rounded.Visibility
                        PermissionMode.AskBeforeChanges -> Icons.AutoMirrored.Rounded.FactCheck
                        PermissionMode.Full -> Icons.Rounded.LockOpen
                    }
                    val hint = if (guest && mode == PermissionMode.Full) Res.string.mcp_guest_full_hint else mode.hint
                    Surface(color = background, shape = MaterialTheme.shapes.large) {
                        Row(
                            Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton) { select(mode) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            if (!compact) Icon(icon, null, Modifier.size(22.dp), tint = if (checked) colors.primary else colors.onSurfaceVariant)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(mode.label), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                            RadioButton(selected = checked, onClick = null)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(onClick = customize)
                    .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Rounded.Tune, null, Modifier.size(22.dp), tint = colors.primary)
                Text(stringResource(Res.string.mcp_customize), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (selected == null) Icon(Icons.Rounded.Check, null, tint = colors.primary)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        Box(Modifier.matchParentSize()) {
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
internal fun McpPermissionsSheet(
    permissions: McpPermissions, close: () -> Unit, saving: Boolean = false,
    page: MutableState<PermissionPage> = remember(permissions) { mutableStateOf(PermissionPage.Modes) },
    guest: Boolean = false,
    save: (Map<String, Access>) -> Unit,
) {
    val rules by permissions.rules.collectAsState()
    val groups = remember(rules) { rules.entries.groupBy { it.value.group }.toSortedMap() }
    var draft by remember(permissions) { mutableStateOf(rules.mapValues { it.value.access }) }
    val changes = draft.filter { (name, access) -> access != rules.getValue(name).access }
    val modes = page.value == PermissionPage.Modes
    val group = (page.value as? PermissionPage.Group)?.category
    val selected = rules.permissionMode(draft)
    val targets = group?.let { groups.getValue(it) } ?: rules.entries.toList()
    val defaults = targets.associate { it.key to it.value.default }
    val isDefault = defaults.all { (key, access) -> draft[key] == access }
    val overviewList = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val compact = with(LocalDensity.current) {
        minOf(LocalWindowInfo.current.containerSize.width.toDp(), 620.dp) < 440.dp * fontScale
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 12.dp else 22.dp).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!modes) {
                IconButton({ page.value = page.value.parent() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.mcp_back))
                }
            }
            val title = when {
                group != null -> group.title
                !modes -> Res.string.mcp_customize
                guest -> Res.string.mcp_guest_permissions
                else -> Res.string.mcp_permissions
            }
            Text(stringResource(title), Modifier.weight(1f).padding(start = if (compact && modes) 12.dp else 0.dp),
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
            if (!modes) {
                val restore = { draft += defaults }
                val label = stringResource(Res.string.restore_default)
                if (compact) {
                    IconButton(enabled = !saving && !isDefault, onClick = restore) { Icon(Icons.Rounded.Restore, label) }
                } else {
                    TextButton(enabled = !saving && !isDefault, onClick = restore) { Text(label) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (modes) {
            Box(Modifier.weight(1f, fill = false)) {
                ModePicker(
                    selected, guest, compact,
                    select = { mode -> draft = rules.mapValues { mode.access(it.value) } },
                    customize = { page.value = PermissionPage.Groups },
                )
            }
        } else {
            Surface(shape = MaterialTheme.shapes.large, color = colors.primaryContainer.copy(alpha = 0.47f)) {
                key(group) {
                    PermissionRow(
                        stringResource(if (group == null) Res.string.mcp_all else Res.string.mcp_group),
                        targets.map { draft.getValue(it.key) }.distinct().singleOrNull(),
                        bulk = true, default = isDefault,
                    ) { choice -> draft += targets.associate { it.key to choice } }
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 468.dp).animateContentSize()) {
                Crossfade(group, label = "Permission group") { active ->
                    val list = if (active == null) overviewList else rememberLazyListState()
                    Box {
                        LazyColumn(Modifier.fillMaxWidth(), state = list) {
                            if (active == null) {
                                groups.forEach { (category, tools) ->
                                    item(category.name) {
                                        val uniform = tools.map { draft.getValue(it.key) }.distinct().singleOrNull()
                                        val default = tools.all { draft[it.key] == it.value.default }
                                        val label = uniform?.label ?: if (default) Res.string.mcp_default else Res.string.class_reminder_custom
                                        Row(
                                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { page.value = PermissionPage.Group(category) }
                                                .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(category.icon, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                                            PermissionValue(stringResource(category.title)) {
                                                Text(stringResource(label), style = MaterialTheme.typography.labelLarge,
                                                    color = if (default) colors.onSurfaceVariant else colors.primary)
                                            }
                                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                            } else {
                                for ((name, rule) in groups.getValue(active).sortedByDescending { it.value.write }) {
                                    item(name) {
                                        PermissionRow(stringResource(rule.label), draft.getValue(name)) { draft += name to it }
                                    }
                                }
                            }
                        }
                        Box(Modifier.matchParentSize()) {
                            VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(close, enabled = !saving) { Text(stringResource(Res.string.cancel)) }
            Button(enabled = !saving && changes.isNotEmpty(), onClick = { save(changes) }) {
                val replace = selected != null && rules.permissionMode() == null
                Text(stringResource(if (replace) Res.string.mcp_replace_custom else Res.string.save))
            }
        }
    }
}
