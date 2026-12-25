package com.chow.pomegranate.ui.screen.account

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.session.Account
import kotlinx.coroutines.launch

// 没有退出记录的旧版本按保存顺序回退，临时登录则始终以当前学号为准。
internal fun profileAccountId(accounts: List<Account>, currentId: String?): String? =
    currentId ?: accounts.firstOrNull { it.isLastUsed }?.userId ?: accounts.firstOrNull()?.userId

// 网格跟踪卡片位置，AnimatedContent 跟踪位置内的账号。删除账号时保留其余卡片的 key。
internal data class AccountSlot(val key: Long, val userId: String)

internal val AccountSlotsSaver = listSaver<List<AccountSlot>, Any>(
    save = { slots -> slots.flatMap { listOf(it.key, it.userId) } },
    restore = { values -> values.chunked(2).map { AccountSlot(it[0] as Long, it[1] as String) } },
)

internal fun accountSlots(accounts: List<Account>, currentId: String?, previous: List<AccountSlot>): List<AccountSlot> {
    val remaining = accounts.mapTo(linkedSetOf()) { it.userId }
    val slots = previous.filterTo(mutableListOf()) { remaining.remove(it.userId) }
    var nextKey = (previous.lastOrNull()?.key ?: 0L) + 1
    for (id in remaining) slots.add(AccountSlot(nextKey++, id))
    val index = slots.indexOfFirst { it.userId == currentId }
    if (index > 0) {
        val first = slots.first()
        val selected = slots[index]
        slots[index] = selected.copy(userId = first.userId)
        slots[0] = first.copy(userId = selected.userId)
    }
    return slots
}

// 登录和退出后从顶部展示资料，普通切号保持位置。
@Composable
internal fun rememberAccountGridState(currentId: String?): LazyGridState =
    key(currentId != null) { rememberLazyGridState() }

// 只补足短列表缺少的收起距离；内容本来就放得下时不引入滚动。
internal fun profileBottomGap(overflow: Int, range: Int): Int =
    if (overflow in 1 until range) range - overflow else 0

@Composable
internal fun accountBottomPadding(state: LazyGridState, range: Int): Dp {
    val density = LocalDensity.current
    val base = with(density) { 16.dp.roundToPx() }
    val gap by remember(state, range, base) {
        derivedStateOf {
            if (range == 0 || state.firstVisibleItemIndex != 0) return@derivedStateOf 0
            val layout = state.layoutInfo
            val visible = layout.visibleItemsInfo
            if (visible.none { it.index == layout.totalItemsCount - 1 }) return@derivedStateOf 0
            val bottom = visible.maxOf { it.offset.y + it.size.height }
            val overflow = bottom + state.firstVisibleItemScrollOffset + base - layout.viewportEndOffset
            profileBottomGap(overflow, range)
        }
    }
    return with(density) { (base + gap).toDp() }
}

internal fun profileSnapDistance(offset: Int, range: Int): Int = when {
    offset <= 0 || offset >= range -> 0
    offset < range - offset -> -offset
    else -> range - offset
}

internal fun LazyGridState.profileOffset(range: Int): Int =
    if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.coerceIn(0, range) else range

/** 拖动时同步跟随。快速回顶时，用弹簧补完列表跳过的展开帧。 */
@Composable
internal fun rememberProfileProgress(state: LazyGridState, range: Int): State<Float> {
    val position = remember(state) { Animatable(0f, visibilityThreshold = 0.001f) }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val scrollProgress = remember(state, range) {
        derivedStateOf {
            if (range == 0) 0f else state.profileOffset(range).toFloat() / range
        }
    }
    LaunchedEffect(scrollProgress, spatial) {
        snapshotFlow { scrollProgress.value }.collect { target ->
            val gap = position.value - target
            if (gap <= 0f || (!position.isRunning && gap < 0.09f)) {
                position.snapTo(target)
            } else {
                launch { position.animateTo(target, spatial) }
            }
        }
    }
    // 吸顶时跟随滚动，回顶时保留弹簧进度。两层阴影与资料区共用同一帧的进度。
    return remember(scrollProgress, position, range) {
        derivedStateOf {
            if (range == 0) 0f else maxOf(scrollProgress.value, position.value).coerceAtMost(1f)
        }
    }
}

internal fun profileShadowFraction(progress: Float): Float = profileTransition(progress, 0.55f, 1f)

internal fun profileTransition(progress: Float, start: Float, end: Float): Float {
    val t = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
internal fun rememberAccountFlingBehavior(state: LazyGridState, range: Int): FlingBehavior {
    val defaultFling = ScrollableDefaults.flingBehavior()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val decay = rememberSplineBasedDecay<Float>()
    return remember(state, range, defaultFling, spatial, decay) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                // 惯性终点在资料区内时，直接带着松手速度吸附，不先减速到零。
                val start = state.firstVisibleItemScrollOffset
                if (range == 0) return with(defaultFling) { performFling(initialVelocity) }
                val projected = decay.calculateTargetValue(start.toFloat(), initialVelocity)
                val settleNow = state.firstVisibleItemIndex == 0 && start in 1 until range &&
                    projected > 0f && projected < range && state.canScrollForward
                val remaining = if (settleNow) 0f else with(defaultFling) { performFling(initialVelocity) }
                if (state.firstVisibleItemIndex != 0 || !state.canScrollForward) return remaining
                val offset = state.firstVisibleItemScrollOffset
                val distance = if (settleNow) {
                    if (projected < range / 2f) -offset else range - offset
                } else profileSnapDistance(offset, range)
                if (distance == 0) return remaining

                var consumed = 0f
                val velocity = if (settleNow) initialVelocity else 0f
                animate(0f, distance.toFloat(), initialVelocity = velocity, animationSpec = spatial) { value, _ ->
                    // 弹簧的超调不能把列表推过资料栏边界。
                    val target = value.coerceIn(-offset.toFloat(), (range - offset).toFloat())
                    consumed += scrollBy(target - consumed)
                }
                return remaining
            }
        }
    }
}
