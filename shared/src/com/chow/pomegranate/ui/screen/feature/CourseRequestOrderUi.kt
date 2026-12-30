package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.basket_context_changed
import com.chow.pomegranate.cancel
import com.chow.pomegranate.choice_confirm
import com.chow.pomegranate.choice_duplicate
import com.chow.pomegranate.choice_example
import com.chow.pomegranate.choice_name
import com.chow.pomegranate.choice_exclude
import com.chow.pomegranate.choice_exclude_action
import com.chow.pomegranate.choice_exclude_hint
import com.chow.pomegranate.choice_exclude_sections
import com.chow.pomegranate.choice_rename
import com.chow.pomegranate.otp_more_actions
import com.chow.pomegranate.choice_new
import com.chow.pomegranate.choice_remove
import com.chow.pomegranate.course_round_ended
import com.chow.pomegranate.repository.CourseGroup
import com.chow.pomegranate.repository.CourseSelectionWorkspace
import com.chow.pomegranate.repository.FavoriteMove
import com.chow.pomegranate.request_save_error
import com.chow.pomegranate.ui.component.LocalAppCoroutineScope
import com.chow.pomegranate.ui.component.PomTextField
import com.chow.pomegranate.ui.component.sheetInset
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Serializable
internal data class CourseRequestOrderRoute(val ownerKey: String, val groupId: String? = null) : NavKey

@Serializable
internal data class CourseGroupPickerRoute(val ownerKey: String, val groupId: String) : NavKey

@Serializable
internal data class CourseGroupRemoveRoute(val ownerKey: String, val groupId: String) : NavKey

@Serializable
internal data class CourseGroupExcludeRoute(val editor: CourseRequestOrderRoute, val ids: List<String>) : NavKey

// 写入不随弹层关闭而取消。各页面只展示工作区已保存的成员和顺序。
internal class GroupEdits(
    private val workspace: CourseSelectionWorkspace,
    private val ownerKey: String,
    private val scope: CoroutineScope,
) {
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun save(group: CourseGroup, remove: Boolean = false, onSuccess: () -> Unit = {}) =
        write(onSuccess) { workspace.saveGroup(ownerKey, group, remove) }

    fun move(move: FavoriteMove) = write { workspace.moveFavorite(ownerKey, move) }

    private fun write(onSuccess: () -> Unit = {}, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            runSuspendCatching { action() }
                .onSuccess { onSuccess() }
                .onFailure { failed = true }
            busy = false
        }
    }
}

@Composable
internal fun rememberGroupEdits(workspace: CourseSelectionWorkspace, ownerKey: String): GroupEdits {
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    return remember(workspace, ownerKey, scope) { GroupEdits(workspace, ownerKey, scope) }
}

@Composable
private fun GroupEditError() {
    Text(stringResource(Res.string.request_save_error), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun CourseRequestOrderSheet(route: CourseRequestOrderRoute) {
    val workspace = koinInject<CourseSelectionWorkspace>()
    val work by workspace.state.collectAsState()
    val stack = LocalBackStack.current
    val group = work.groups.find { it.id == route.groupId }
    if (work.key != route.ownerKey || route.groupId != null && group == null || work.expired) {
        Text(
            stringResource(if (work.expired) Res.string.course_round_ended else Res.string.basket_context_changed),
            Modifier.padding(24.dp).navigationBarsPadding(),
        )
        return
    }
    val edits = rememberGroupEdits(workspace, route.ownerKey)
    var renaming by rememberSaveable(route) { mutableStateOf(false) }
    val enabled = !edits.busy && !work.running
    GroupSheetContent {
        if (group == null || renaming) {
            var name by rememberSaveable(route) { mutableStateOf(group?.name.orEmpty()) }
            val duplicate = work.groups.any { it.id != group?.id && !it.automatic && it.name == name.trim() }
            val label = stringResource(if (group == null) Res.string.choice_new else Res.string.choice_rename)
            val valid = enabled && name.isNotBlank() && !duplicate
            fun confirm() {
                if (!valid || stack.lastOrNull() != route) return
                edits.save(group?.copy(name = name) ?: CourseGroup(name = name)) {
                    if (group == null && stack.lastOrNull() == route) stack.popDestination()
                    renaming = false
                }
            }
            Column(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(label, style = MaterialTheme.typography.titleLarge)
                PomTextField(
                    name, { name = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    label = stringResource(Res.string.choice_name), placeholder = stringResource(Res.string.choice_example),
                    enabled = enabled, isError = duplicate,
                    supportingText = if (duplicate) stringResource(Res.string.choice_duplicate) else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { confirm() },
                )
                if (edits.failed) GroupEditError()
                GroupSheetActions {
                    Button(onClick = ::confirm, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(label) }
                }
            }
            return@GroupSheetContent
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                group.name,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (group.automatic) {
                TextButton(onClick = { renaming = true }, enabled = enabled) {
                    Text(stringResource(Res.string.choice_rename))
                }
            } else Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }, enabled = enabled) {
                    Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.otp_more_actions))
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.choice_rename)) },
                        onClick = { menu = false; renaming = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.choice_remove), color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menu = false
                            if (stack.lastOrNull() == route) stack.add(CourseGroupRemoveRoute(route.ownerKey, group.id))
                        },
                    )
                }
            }
        }
        if (edits.failed) GroupEditError()
        CourseChoiceEditor(
            work, group, enabled = enabled,
            modifier = Modifier.weight(1f, fill = false),
            onPick = {
                if (stack.lastOrNull() == route) stack.add(CourseGroupPickerRoute(route.ownerKey, group.id))
            },
            onExclude = { ids ->
                if (stack.lastOrNull() == route) stack.add(CourseGroupExcludeRoute(route, ids))
            },
        ) { edits.save(it) }
    }
}

@Composable
internal fun GroupSheetActions(content: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = if (maxWidth < 300.dp || maxHeight < 320.dp) 6.dp else 12.dp
        Row(Modifier.fillMaxWidth().padding(vertical = gap), horizontalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

@Composable
private fun GroupSheetContent(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = maxWidth.sheetInset()), content = content)
    }
}

@Composable
internal fun CourseGroupPickerSheet(route: CourseGroupPickerRoute) {
    val workspace = koinInject<CourseSelectionWorkspace>()
    val work by workspace.state.collectAsState()
    val stack = LocalBackStack.current
    val group = work.groups.find { it.id == route.groupId }
    if (work.key != route.ownerKey || work.expired || group == null) {
        Text(
            stringResource(if (work.expired) Res.string.course_round_ended else Res.string.basket_context_changed),
            Modifier.padding(24.dp),
        )
        return
    }
    val edits = rememberGroupEdits(workspace, route.ownerKey)
    fun close() {
        if (stack.lastOrNull() == route) stack.popDestination()
    }
    GroupSheetContent {
        if (edits.failed) GroupEditError()
        CourseChoicePicker(
            work, group, enabled = !work.running && !edits.busy,
            onCancel = ::close,
            onAdd = { ids ->
                if (stack.lastOrNull() == route) edits.save(group.copy(members = group.members + ids), onSuccess = ::close)
            },
        )
    }
}

@Composable
internal fun CourseGroupExcludeDialog(route: CourseGroupExcludeRoute) {
    val workspace = koinInject<CourseSelectionWorkspace>()
    val work by workspace.state.collectAsState()
    val stack = LocalBackStack.current
    val edits = rememberGroupEdits(workspace, route.editor.ownerKey)
    val group = work.groups.find { it.id == route.editor.groupId }
    val courses = remember(work.favorites, route) {
        val favorites = work.favorites.associateBy { it.course.id }
        route.ids.mapNotNull { favorites[it]?.course }
    }
    val valid = work.key == route.editor.ownerKey && !work.expired &&
        group?.automatic == false && group.members.containsAll(route.ids) &&
        courses.isNotEmpty() && courses.size == route.ids.size
    CourseRemovalDialog(
        title = if (route.ids.size == 1) stringResource(Res.string.choice_exclude)
            else stringResource(Res.string.choice_exclude_sections, route.ids.size),
        message = stringResource(if (valid) Res.string.choice_exclude_hint else Res.string.basket_context_changed),
        confirmLabel = stringResource(Res.string.choice_exclude_action),
        dismissLabel = stringResource(Res.string.cancel),
        busy = edits.busy,
        error = if (edits.failed) stringResource(Res.string.request_save_error) else null,
        enabled = valid && !work.running,
        onDismiss = { if (stack.lastOrNull() == route) stack.popDestination() },
        onConfirm = {
            if (stack.lastOrNull() == route && group != null) {
                edits.save(group.copy(members = group.members - route.ids.toSet())) {
                    if (stack.lastOrNull() == route) stack.popDestination()
                }
            }
        },
    ) {
        if (valid) courses.forEach { course ->
            CourseRemovalCard(
                course.name, course.schedule.courseLines(), course.teacher.courseLines(), course.classroom?.courseLines(),
            )
        }
    }
}

@Composable
internal fun CourseGroupRemoveDialog(route: CourseGroupRemoveRoute) {
    val stack = LocalBackStack.current
    val workspace = koinInject<CourseSelectionWorkspace>()
    val work by workspace.state.collectAsState()
    val group = work.groups.find { it.id == route.groupId && !it.automatic }
    val edits = rememberGroupEdits(workspace, route.ownerKey)
    fun close() {
        if (!edits.busy && stack.lastOrNull() == route) stack.popDestination()
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(Res.string.choice_remove)) },
        text = {
            Column {
                Text(stringResource(Res.string.choice_confirm))
                if (edits.failed) GroupEditError()
            }
        },
        confirmButton = {
            TextButton(
                enabled = !edits.busy && !work.running && !work.expired && work.key == route.ownerKey && group != null,
                onClick = {
                    if (stack.lastOrNull() == route && group != null) {
                        edits.save(group, remove = true) {
                            if (stack.lastOrNull() == route) {
                                stack.popDestination()
                                if (stack.lastOrNull() == CourseRequestOrderRoute(route.ownerKey, route.groupId)) {
                                    stack.popDestination()
                                }
                            }
                        }
                    }
                },
            ) { Text(stringResource(Res.string.choice_remove), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = ::close, enabled = !edits.busy) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
