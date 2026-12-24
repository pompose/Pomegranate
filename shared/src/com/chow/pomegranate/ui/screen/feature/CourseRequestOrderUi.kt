package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.basket_context_changed
import com.chow.pomegranate.course_round_ended
import com.chow.pomegranate.cancel
import com.chow.pomegranate.repository.CourseSelectionWorkspace
import com.chow.pomegranate.repository.CourseWorkspaceState
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.repository.requestGroups
import com.chow.pomegranate.repository.savedOrders
import com.chow.pomegranate.request_down
import com.chow.pomegranate.request_order
import com.chow.pomegranate.request_order_hint
import com.chow.pomegranate.request_parallel
import com.chow.pomegranate.request_save_error
import com.chow.pomegranate.request_serial
import com.chow.pomegranate.request_up
import com.chow.pomegranate.save
import com.chow.pomegranate.ui.component.PomTooltipBox
import com.chow.pomegranate.ui.component.sheetInset
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Serializable
internal data class CourseRequestOrderRoute(val ownerKey: String) : NavKey

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RequestOrderAction(work: CourseWorkspaceState, onClick: () -> Unit) {
    val groups = remember(work.favorites) { work.favorites.requestGroups() }
    if (groups.isEmpty()) return
    val title = stringResource(Res.string.request_order)
    val saved = remember(groups) { groups.savedOrders() }
    val configured = saved.isNotEmpty()
    PomTooltipBox(tooltip = { PlainTooltip { Text(title) } }) {
        IconButton(onClick = onClick, enabled = !work.running) {
            BadgedBox(badge = {
                if (configured) Badge(containerColor = MaterialTheme.colorScheme.primary)
            }) {
                Icon(
                    Icons.Rounded.FormatListNumbered,
                    contentDescription = if (configured) "$title · ${saved.size}" else title,
                    tint = if (configured && !work.running) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
        }
    }
}

private val orderDraftSaver = Saver<Map<String, List<String>>, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString(it) },
)

@Composable
internal fun CourseRequestOrderSheet(route: CourseRequestOrderRoute) {
    val workspace = koinInject<CourseSelectionWorkspace>()
    val work by workspace.state.collectAsState()
    val stack = LocalBackStack.current
    val groups = remember(work.favorites) { work.favorites.requestGroups() }
    if (work.key != route.ownerKey || groups.isEmpty() || work.expired) {
        Text(
            stringResource(if (work.expired) Res.string.course_round_ended else Res.string.basket_context_changed),
            Modifier.padding(24.dp),
        )
        return
    }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var orders by rememberSaveable(route.ownerKey, stateSaver = orderDraftSaver) {
        mutableStateOf(groups.savedOrders())
    }
    fun close() {
        if (stack.lastOrNull() == route) stack.removeLastOrNull()
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 720.dp)) {
        val inset = maxWidth.sheetInset()
        Column {
            Text(
                stringResource(Res.string.request_order),
                Modifier.padding(horizontal = inset).padding(bottom = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            RequestOrderList(
                groups, orders, enabled = !saving,
                modifier = Modifier.weight(1f, fill = false).padding(horizontal = inset),
            ) { code, ids ->
                orders = if (ids == null) orders - code else orders + (code to ids)
            }
            HorizontalDivider()
            if (failed) Text(
                stringResource(Res.string.request_save_error),
                Modifier.padding(horizontal = inset),
                color = MaterialTheme.colorScheme.error,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(enabled = !saving, onClick = ::close) { Text(stringResource(Res.string.cancel)) }
                Button(
                    enabled = !saving && !work.running,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        saving = true
                        scope.launch {
                            runSuspendCatching { workspace.saveRequestOrders(route.ownerKey, orders) }
                                .onSuccess { close() }
                                .onFailure { failed = true }
                            saving = false
                        }
                    },
                ) { Text(stringResource(Res.string.save)) }
            }
        }
    }
}

@Composable
internal fun RequestOrderList(
    groups: Map<String, List<FavoriteCourse>>,
    orders: Map<String, List<String>>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onChange: (String, List<String>?) -> Unit,
) {
    val list = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val byKey = remember(groups) { groups.values.flatten().associateBy { it.key } }
    var draggingCode by remember { mutableStateOf<String?>(null) }
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val source = byKey[from.key] ?: return@rememberReorderableLazyListState
        val target = byKey[to.key] ?: return@rememberReorderableLazyListState
        val code = source.course.courseId
        if (!enabled || code != target.course.courseId) return@rememberReorderableLazyListState
        val order = orders[code] ?: return@rememberReorderableLazyListState
        val start = order.indexOf(source.course.id)
        val end = order.indexOf(target.course.id)
        if (start >= 0 && end >= 0 && start != end) {
            onChange(code, order.toMutableList().apply { add(end, removeAt(start)) })
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = list) {
        item {
            Text(stringResource(Res.string.request_order_hint), style = MaterialTheme.typography.bodyMedium)
        }
        groups.forEach { (code, group) ->
            val order = orders[code]
            val serial = order != null
            val rows = if (order == null) group else group.sortedBy { order.indexOf(it.course.id) }
            item {
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().toggleable(serial, enabled, Role.Switch) { checked ->
                        onChange(code, if (checked) group.map { it.course.id } else null)
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            group.first().course.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val mode = if (serial) Res.string.request_serial else Res.string.request_parallel
                        Text(
                            "$code · " + stringResource(mode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(serial, onCheckedChange = null, enabled = enabled)
                }
            }
            itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                val draggable = serial && enabled && (draggingCode == null || draggingCode == code)
                ReorderableItem(reorder, key = row.key, enabled = draggable) { dragging ->
                    val course = row.course
                    val handle = if (!draggable) Modifier else Modifier.longPressDraggableHandle(
                        onDragStarted = {
                            draggingCode = code
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragStopped = { draggingCode = null },
                    )
                    Surface(
                        modifier = handle.fillMaxWidth(),
                        color = if (dragging) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        shadowElevation = if (dragging) 4.dp else 0.dp,
                    ) {
                        Column {
                            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(course.teacher.courseLines().ifBlank { course.id }, style = MaterialTheme.typography.titleSmall)
                                    Text(listOfNotNull(course.schedule, course.classroom).map { it.courseLines() }
                                        .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { course.id },
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (order != null) {
                                    fun move(to: Int) {
                                        onChange(code, order.toMutableList().apply { add(to, removeAt(index)) })
                                    }
                                    Text(
                                        (index + 1).toString(),
                                        Modifier.padding(start = 8.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    IconButton({ move(index - 1) }, enabled = enabled && index > 0) {
                                        Icon(Icons.Rounded.ArrowUpward, stringResource(Res.string.request_up))
                                    }
                                    IconButton({ move(index + 1) }, enabled = enabled && index < rows.lastIndex) {
                                        Icon(Icons.Rounded.ArrowDownward, stringResource(Res.string.request_down))
                                    }
                                }
                            }
                            if (index < rows.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}
