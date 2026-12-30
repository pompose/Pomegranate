package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import com.chow.pomegranate.Res
import com.chow.pomegranate.choice_drag
import com.chow.pomegranate.choice_drag_member
import com.chow.pomegranate.choice_drag_out
import com.chow.pomegranate.choice_drag_to_group
import com.chow.pomegranate.choice_ungrouped
import com.chow.pomegranate.repository.CourseGroup
import com.chow.pomegranate.repository.CourseWorkspaceState
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.repository.FavoriteInsertion
import com.chow.pomegranate.repository.FavoriteMove
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal class FavoriteGroupDrag(
    work: CourseWorkspaceState,
    private val originalGroups: List<CourseGroup>,
    private val sections: Map<String?, List<FavoriteRow>> = work.favoriteResults("").getValue(FavoriteFilter.All)
        .groupBy { work.groupByClass[it.favorite.course.id]?.id },
    private val saving: () -> Boolean = { false },
) {
    internal data class Item(
        val key: String,
        val index: Int,
        val group: CourseGroup? = null,
        val classId: String? = null,
        val additions: List<String> = emptyList(),
    ) {
        val isHeader get() = group != null && classId == null
        val canLeave get() = group?.automatic == false && classId != null
        val canDrag get() = index >= 0 || additions.isNotEmpty() || canLeave
    }

    // 复用添加课程的资格和顺序，搜索只影响可见的目标组，不拆散同一课程。
    private val choices = buildMap {
        for (rows in work.availableChoices(null, emptyList())) {
            val ids = rows.map { it.course.id }
            val groupId = work.groupByClass[ids.first()]?.id
            if (originalGroups.any { it.id != groupId }) ids.forEach { put(it, ids) }
        }
    }
    private val groupItems = originalGroups.mapIndexed { index, group ->
        val additions = if (group.automatic) choices[group.members.firstOrNull()].orEmpty() else emptyList()
        Item(group.id, if (originalGroups.size > 1) index else -1, group, additions = additions)
    }.associateBy { it.key }
    private val ungrouped = sections[null].orEmpty().map { it.favorite }
    private val positions = if (ungrouped.size < 2) emptyMap()
        else ungrouped.mapIndexed { index, row -> row.key to index }.toMap()

    private val groupByClass = work.groupByClass
    private val codes = work.courseCodes
    private val ungroupedHeader = Item("ungrouped", -1)

    fun header(group: CourseGroup) = groupItems[group.id]

    fun course(row: FavoriteCourse): Item {
        val id = row.course.id
        val group = groupByClass[id]
        val index = if (group == null) positions[row.key] else group.rank(id)?.takeIf { group.members.size > 1 }
        return Item(row.key, index ?: -1, group, id, choices[id].orEmpty())
    }

    private val handles = mutableMapOf<LayoutCoordinates, Item>()
    private val cards = mutableMapOf<Any, Card>()
    private var host: LayoutCoordinates? = null
    private var gridOrigin = Offset.Zero
    private var sortGutter = 0f
    private var source by mutableStateOf<Item?>(null)
    private var position by mutableStateOf(Offset.Zero)
    private var lifted: Card? = null
    private var grab = Offset.Zero
    private var width = 0
    private var height = 0.dp

    private class Card(val item: Item, val content: @Composable () -> Unit) {
        var coordinates: LayoutCoordinates? = null
    }

    private val leavingCount by derivedStateOf {
        val from = source
        if (from?.classId == null) 0 else from.group?.sameCourseIds(from.classId, codes).orEmpty().size
    }

    // 预览只移动列表中的占位，直到松手才写入收藏。稳定的 key 让网格为其他卡片做位移动画。
    private var move by mutableStateOf<FavoriteMove?>(null)
    // 松手后仅保留排序结果。保存成功会按新数据重建拖动状态，失败则恢复原顺序。
    private var dropped by mutableStateOf<FavoriteMove?>(null)
    private val orderMove get() = move ?: dropped?.takeIf { saving() }

    val target by derivedStateOf { (move as? FavoriteMove.IntoGroup)?.let { groupItems[it.groupId]?.group } }
    val groups by derivedStateOf {
        val order = orderMove as? FavoriteMove.Groups ?: return@derivedStateOf originalGroups
        originalGroups.moved(order.fromId, order.toId) { it.id }
    }

    private fun <T> List<T>.moved(from: String, to: String, key: (T) -> String): List<T> {
        val start = indexOfFirst { key(it) == from }
        val end = indexOfFirst { key(it) == to }
        if (start < 0 || end < 0) return this
        return toMutableList().apply { add(end, removeAt(start)) }
    }

    // 按完整组内顺序计算顺位，筛选隐藏的教学班仍占用原有顺位。
    private val preview by derivedStateOf {
        val action = orderMove
        val members = originalGroups.associate { it.id to it.members }.toMutableMap()
        var outside = sections[null].orEmpty()
        when (action) {
            is FavoriteMove.Members -> members[action.groupId] = members.getValue(action.groupId)
                .moved(action.fromId, action.toId) { it }
            is FavoriteMove.Ungrouped -> outside = outside.moved(action.fromKey, action.toKey) { it.favorite.key }
            is FavoriteMove.IntoGroup -> action.insertion?.let { at ->
                val ids = members.getValue(action.groupId).toMutableList()
                ids.addAll(ids.indexOf(at.anchor) + if (at.after) 1 else 0, action.ids)
                members[action.groupId] = ids
                val origin = groupByClass[action.ids.first()]
                if (origin == null) outside = outside.filterNot { it.favorite.course.id in action.ids }
                else members[origin.id] = origin.members - action.ids.toSet()
            }
            is FavoriteMove.OutOfGroup -> action.insertion?.let { at ->
                members[action.groupId] = members.getValue(action.groupId) - action.classId
                val index = outside.indexOfFirst { it.favorite.key == at.anchor }
                outside = outside.toMutableList().apply {
                    addAll(if (at.after) index + 1 else index, rowsByClass[action.classId].orEmpty())
                }
            }
            else -> Unit
        }
        val ranks = buildMap { for (ids in members.values) ids.forEachIndexed { rank, id -> put(id, rank) } }
        val rows = members.mapValues { (_, ids) -> ids.flatMap { rowsByClass[it].orEmpty() } }
        Order(rows + (null to outside), ranks)
    }

    private val rowsByClass = sections.values.flatten().groupBy { it.favorite.course.id }
    private data class Order(val rows: Map<String?, List<FavoriteRow>>, val ranks: Map<String, Int>)

    fun rows(groupId: String?) = preview.rows[groupId].orEmpty()
    fun rank(classId: String) = preview.ranks[classId]

    fun vacancyHeight(groupId: String): Dp? {
        val out = move as? FavoriteMove.OutOfGroup ?: return null
        return height.takeIf { out.groupId == groupId && out.insertion != null }
    }

    // 目标卡片已经让位时，用它现在所在的格子找到原始顺序中的目标，支持拖回原位。
    private fun updateMove(grid: LazyStaggeredGridState) {
        val from = source ?: return
        // 按网格的最终位置命中，避开 animateItem 动画中途经过手指的卡片。
        val point = position - gridOrigin
        val layout = grid.layoutInfo
        val hit = layout.visibleItemsInfo.firstOrNull {
            point in Rect(it.offset.toOffset(), it.size.toSize()).inflate(layout.mainAxisItemSpacing / 2f)
        }
        val to = hit?.let { cards[it.key]?.item }
        if (hit == null || to == null) {
            move = null
            return
        }
        if (from == to) {
            // 进入让出的空位时保持当前落点。仅悬停在标题上时，拖回原卡片可取消。
            when (val action = move) {
                is FavoriteMove.IntoGroup -> if (action.insertion == null || from.isHeader) move = null
                is FavoriteMove.OutOfGroup -> if (action.insertion == null) move = null
                else -> Unit
            }
            return
        }
        val rect = Rect(hit.offset.toOffset(), hit.size.toSize())
        val after = point.y >= rect.center.y
        move = when {
            to.group != null && from.additions.isNotEmpty() && from.group != to.group &&
                (!from.isHeader || point.x > rect.left + sortGutter) ->
                FavoriteMove.IntoGroup(to.group.id, from.additions, to.classId?.let { FavoriteInsertion(it, after) })
            from.canLeave && to.group == null -> FavoriteMove.OutOfGroup(
                requireNotNull(from.group).id, requireNotNull(from.classId),
                if (to.classId != null && leavingCount == 1) FavoriteInsertion(to.key, after) else null,
            )
            from.index < 0 || to.index < 0 -> null
            from.isHeader && to.isHeader -> {
                val id = originalGroups.getOrNull(groups.indexOf(to.group))?.id ?: return
                if (id == from.key) null else FavoriteMove.Groups(from.key, id)
            }
            !from.isHeader && !to.isHeader && from.group == to.group -> {
                val id = from.group?.id
                val index = rows(id).indexOfFirst { it.favorite.key == to.key }
                val anchor = sections[id]?.getOrNull(index)?.favorite ?: return
                when {
                    from.group == null -> if (anchor.key == from.key) null else FavoriteMove.Ungrouped(from.key, anchor.key)
                    from.classId == anchor.course.id -> null
                    else -> FavoriteMove.Members(from.group.id, requireNotNull(from.classId), anchor.course.id)
                }
            }
            else -> null
        }
    }

    @Composable
    fun UngroupedHeader() {
        val palette = MaterialTheme.colorScheme
        val highlighted = move is FavoriteMove.OutOfGroup
        val leaving = source?.canLeave == true
        Surface(
            Modifier.fillMaxWidth().then(destination(ungroupedHeader)),
            shape = MaterialTheme.shapes.medium,
            color = when {
                highlighted -> palette.primaryContainer
                leaving -> palette.surfaceContainerHigh
                else -> palette.surface
            },
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.choice_ungrouped), style = MaterialTheme.typography.titleMedium)
                if (leaving) Text(
                    stringResource(Res.string.choice_drag_out),
                    style = MaterialTheme.typography.bodySmall, color = palette.primary,
                )
            }
        }
    }

    @Composable
    fun Handle(item: Item, floating: Boolean) {
        var coordinates by remember(this, item) { mutableStateOf<LayoutCoordinates?>(null) }
        DisposableEffect(this, item) {
            onDispose { coordinates?.let { handles.remove(it) } }
        }
        Icon(
            Icons.Rounded.DragHandle,
            stringResource(
                when {
                    item.canLeave -> Res.string.choice_drag_member
                    item.additions.isNotEmpty() -> Res.string.choice_drag_to_group
                    else -> Res.string.choice_drag
                },
            ),
            Modifier.size(48.dp).then(if (floating) Modifier else Modifier.onGloballyPositioned {
                coordinates = it
                handles[it] = item
            }).padding(12.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    @Composable
    fun destination(item: Item, content: @Composable () -> Unit = {}): Modifier {
        // 浮层单独绘制整张卡片，列表回收原位置时也能继续跟手。
        val current by rememberUpdatedState(content)
        val card = remember(this, item) { Card(item) { current() } }
        DisposableEffect(this, item) {
            cards[item.key] = card
            onDispose { cards.remove(item.key) }
        }
        return Modifier.onGloballyPositioned { card.coordinates = it }
            .graphicsLayer { alpha = if (source == item) 0f else 1f }
    }

    // 由列表接管手柄上的手势，自动滚动回收源卡片后仍能继续拖动。
    @Composable
    fun gestures(grid: LazyStaggeredGridState, onDrop: (FavoriteMove) -> Unit): Modifier {
        val haptic = LocalHapticFeedback.current
        val commit by rememberUpdatedState(onDrop)
        return Modifier.onGloballyPositioned { host = it }.pointerInput(this@FavoriteGroupDrag) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val point = host?.localToRoot(down.position) ?: return@awaitEachGesture
                val choice = handles.entries.firstOrNull { (layout, _) ->
                    layout.isAttached && point in layout.boundsInRoot()
                }?.value ?: return@awaitEachGesture
                val card = cards[choice.key] ?: return@awaitEachGesture
                val layout = card.coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                grab = point - layout.positionInRoot()
                val slot = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == choice.key } ?: return@awaitEachGesture
                gridOrigin = down.position - grab - slot.offset.toOffset()
                width = layout.size.width
                height = layout.size.height.toDp()
                down.consume()
                sortGutter = 88.dp.toPx()
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        val released = change.changedToUp()
                        change.consume()
                        val moved = position != change.position
                        position = change.position
                        if (source == null && !released && (position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            lifted = card
                            source = choice
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            updateMove(grid)
                        } else if (moved) updateMove(grid)
                        if (released) {
                            dropped = move
                            move?.let(commit)
                            break
                        }
                    }
                } finally {
                    source = null
                    lifted = null
                    move = null
                }
            }
        }
    }

    @Composable
    fun Preview(grid: LazyStaggeredGridState, bottomInset: Dp = 0.dp) {
        if (source == null) return
        val density = LocalDensity.current
        LaunchedEffect(grid, density, bottomInset) {
            val inset = with(density) { bottomInset.toPx() }
            val zone = with(density) { 64.dp.toPx() }
            grid.scroll {
                var previous = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    val y = position.y
                    // 在底部系统栏上方就开始滚动，手指停住时仍逐帧更新落点。
                    val height = (grid.layoutInfo.viewportSize.height - inset).coerceAtLeast(0f)
                    val edge = minOf(zone, height / 3)
                    val distance = (y - edge).coerceAtMost(0f) + (y - height + edge).coerceAtLeast(0f)
                    if (distance != 0f) {
                        val seconds = ((now - previous) / 1e9f).coerceAtMost(0.05f)
                        if (scrollBy(distance.coerceIn(-edge, edge) * 12f * seconds) != 0f) updateMove(grid)
                    }
                    previous = now
                }
            }
        }
        val content = lifted?.content ?: return
        val shape = MaterialTheme.shapes.large
        Box(
            Modifier.clearAndSetSemantics {}.layout { measurable, constraints ->
                val preview = measurable.measure(Constraints.fixedWidth(width))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val offset = position - grab
                    preview.place(
                        offset.x.roundToInt().coerceIn(0, (constraints.maxWidth - preview.width).coerceAtLeast(0)),
                        offset.y.roundToInt(),
                    )
                }
            }.graphicsLayer {
                this.shape = shape
                shadowElevation = 10.dp.toPx()
                alpha = 0.97f
            },
        ) { content() }
    }
}

@Composable
internal fun FavoriteDragCard(
    drag: FavoriteGroupDrag?,
    item: FavoriteGroupDrag.Item?,
    content: @Composable (Modifier, Boolean) -> Unit,
) {
    val modifier = if (drag == null || item == null) Modifier else drag.destination(item) {
        content(Modifier, true)
    }
    content(modifier, false)
}
