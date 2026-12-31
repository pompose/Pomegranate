package com.chow.pomegranate.ui.screen.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.session.Account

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

@Composable
internal fun AccountGrid(
    state: LazyGridState,
    twoColumns: Boolean,
    padding: PaddingValues,
    profile: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    accounts: LazyGridScope.() -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(if (twoColumns) 2 else 1),
        modifier = modifier.fillMaxSize(),
        state = state,
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        item(key = "current", span = { GridItemSpan(maxLineSpan) }, contentType = "profile") {
            profile()
        }
        accounts()
    }
}
