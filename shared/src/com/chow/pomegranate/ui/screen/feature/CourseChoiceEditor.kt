package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.choice_add
import com.chow.pomegranate.cancel
import com.chow.pomegranate.choice_add_count
import com.chow.pomegranate.choice_drag
import com.chow.pomegranate.choice_exclude
import com.chow.pomegranate.choice_exclude_sections
import com.chow.pomegranate.choice_sections
import com.chow.pomegranate.choice_empty
import com.chow.pomegranate.search_course_or_instructor
import com.chow.pomegranate.no_matching_favorite_courses
import com.chow.pomegranate.repository.CourseGroup
import com.chow.pomegranate.repository.CourseWorkspaceState
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.request_down
import com.chow.pomegranate.request_up
import com.chow.pomegranate.ui.component.AnimatedSearchField
import com.chow.pomegranate.ui.component.StudySearchButton
import com.chow.pomegranate.ui.component.StudySearch
import com.chow.pomegranate.ui.navigation.keepSheetStill
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal fun CourseWorkspaceState.availableChoices(groupId: String?, memberIds: List<String>): List<List<FavoriteCourse>> {
    val members = memberIds.toSet()
    return favorites.distinctBy { it.course.id }.filter {
        val group = groupByClass[it.course.id]
        it.course.id !in members && it.course.id !in blockedGroupAdditions &&
            (group == null || group.automatic || group.id == groupId)
    }.groupBy { (course) ->
        // 没有课程编号的教学班各自独立。
        course.courseId to course.id.takeIf { course.courseId.isBlank() }
    }.values.map { rows ->
        val order = groupByClass[rows.first().course.id]?.members.orEmpty()
        rows.sortedBy { order.indexOf(it.course.id) }
    }
}

@Composable
internal fun CourseChoiceEditor(
    work: CourseWorkspaceState,
    group: CourseGroup,
    enabled: Boolean,
    onPick: () -> Unit,
    onExclude: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    onChange: (CourseGroup) -> Unit,
) {
    val courses = remember(work.favorites) { work.favorites.associateBy { it.course.id } }
    // 拖动时同步预览顺序，松手后只写入最终位置。
    var preview by remember(group) { mutableStateOf<CourseGroup?>(null) }
    val draft = preview ?: group
    val order = draft.members
    val available = remember(work, draft.id, order) { work.availableChoices(draft.id, order).isNotEmpty() }
    val haptic = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val start = order.indexOfFirst { "class:$it" == from.key }
        val end = order.indexOfFirst { "class:$it" == to.key }
        if (enabled && start >= 0 && end >= 0 && start != end) preview = draft.move(start, end)
    }
    LazyColumn(
        modifier.fillMaxWidth().keepSheetStill(),
        state = list,
        contentPadding = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom).asPaddingValues(),
    ) {
        itemsIndexed(order, key = { _, id -> "class:$id" }) { index, id ->
            val favorite = courses[id] ?: return@itemsIndexed
            val canDrag = enabled && order.size > 1
            ReorderableItem(reorder, key = "class:$id", enabled = canDrag) { dragging ->
                var menu by remember { mutableStateOf(false) }
                val fixed = group.automatic
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                    shadowElevation = if (dragging) 4.dp else 0.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            if (order.size > 1) Icon(
                                Icons.Rounded.DragHandle, stringResource(Res.string.choice_drag),
                                Modifier.draggableHandle(
                                    enabled = canDrag,
                                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragStopped = {
                                        val moved = preview
                                        preview = null
                                        if (enabled && moved != null && moved != group) onChange(moved)
                                    },
                                ).padding(horizontal = 12.dp, vertical = 22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (menu) DropdownMenu(true, onDismissRequest = { menu = false }) {
                                if (index > 0) DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.request_up)) },
                                    onClick = { menu = false; onChange(draft.move(index, index - 1)) },
                                )
                                if (index < order.lastIndex) DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.request_down)) },
                                    onClick = { menu = false; onChange(draft.move(index, index + 1)) },
                                )
                                if (!fixed) {
                                    val siblings = draft.sameCourseIds(id, work.courseCodes)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (siblings.size == 1) stringResource(Res.string.choice_exclude)
                                                else stringResource(Res.string.choice_exclude_sections, siblings.size),
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        onClick = {
                                            menu = false
                                            onExclude(siblings)
                                        },
                                    )
                                }
                            }
                        }
                        Row(
                            Modifier.weight(1f).clickable(enabled = enabled) { menu = true }
                                .heightIn(min = 68.dp).padding(start = 4.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                Box(Modifier.defaultMinSize(28.dp, 28.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                                    Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            CourseLabel(favorite, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (available) item(key = "add") {
            TextButton(onClick = onPick, enabled = enabled) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.choice_add))
            }
        } else if (order.isEmpty()) item {
            Text(stringResource(Res.string.choice_empty), Modifier.padding(vertical = 16.dp))
        }
    }
}

@Composable
internal fun ColumnScope.CourseChoicePicker(
    work: CourseWorkspaceState,
    group: CourseGroup,
    enabled: Boolean,
    onCancel: () -> Unit,
    list: LazyListState = rememberLazyListState(),
    onAdd: (List<String>) -> Unit,
) {
    val available = remember(work, group) {
        work.availableChoices(group.id, group.members)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val eligibleIds = remember(available) { available.flatten().mapTo(hashSetOf()) { it.course.id } }
    val chosen = selection.filter { it in eligibleIds }
    val matches = remember(available, query) {
        val keyword = CourseKeyword(query)
        available.filter { rows -> rows.any { keyword.matches(it.course) } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.choice_add), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        StudySearchButton(searching, query) { searching = !searching }
    }
    AnimatedSearchField(searching, Modifier.padding(vertical = 12.dp)) {
        StudySearch(query, { query = it; list.requestScrollToItem(0) }, stringResource(Res.string.search_course_or_instructor))
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list) {
        if (matches.isEmpty()) item {
            Text(stringResource(Res.string.no_matching_favorite_courses), Modifier.padding(vertical = 16.dp))
        }
        items(matches, key = { "class:${it.first().course.id}" }) { rows ->
            val ids = rows.map { it.course.id }
            val checked = ids.first() in chosen
            Row(
                Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) {
                    selection = if (checked) chosen - ids.toSet() else chosen + ids
                }.heightIn(min = 64.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Checkbox(checked, onCheckedChange = null, enabled = enabled)
                CourseLabel(rows.first(), Modifier.weight(1f), rows)
            }
        }
    }
    HorizontalDivider()
    GroupSheetActions {
        FilledTonalButton(onClick = onCancel) { Text(stringResource(Res.string.cancel)) }
        Button(onClick = { onAdd(chosen) }, modifier = Modifier.weight(1f), enabled = enabled && chosen.isNotEmpty()) {
            Text(stringResource(Res.string.choice_add_count, chosen.size))
        }
    }
}

@Composable
private fun CourseLabel(favorite: FavoriteCourse, modifier: Modifier, sections: List<FavoriteCourse> = emptyList()) {
    val course = favorite.course
    Column(modifier.padding(vertical = 6.dp)) {
        Text(course.name, style = MaterialTheme.typography.titleSmall)
        val description = if (sections.size > 1) {
            listOf(stringResource(Res.string.choice_sections, sections.size)) + sections.map { it.course.teacher }.distinct()
        } else listOf(course.teacher, course.schedule, course.classroom.orEmpty())
        Text(
            description.map { it.courseLines() }.filter { it.isNotBlank() }.joinToString(" · ").ifBlank { course.id },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (sections.isEmpty()) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
