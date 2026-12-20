package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.campus_card_dorm
import com.chow.pomegranate.campus_card_select_room
import com.chow.pomegranate.description
import com.chow.pomegranate.electricity_building_not_found
import com.chow.pomegranate.electricity_checking
import com.chow.pomegranate.electricity_choose_room_hint
import com.chow.pomegranate.electricity_custom
import com.chow.pomegranate.electricity_custom_range
import com.chow.pomegranate.electricity_custom_title
import com.chow.pomegranate.electricity_daily_list
import com.chow.pomegranate.electricity_energy_unit
import com.chow.pomegranate.electricity_latest_reading
import com.chow.pomegranate.electricity_low_balance_banner
import com.chow.pomegranate.electricity_month
import com.chow.pomegranate.electricity_no_reading
import com.chow.pomegranate.electricity_no_records
import com.chow.pomegranate.electricity_query
import com.chow.pomegranate.electricity_query_failed
import com.chow.pomegranate.electricity_remaining
import com.chow.pomegranate.electricity_remaining_short
import com.chow.pomegranate.electricity_room_not_found
import com.chow.pomegranate.electricity_unreachable
import com.chow.pomegranate.electricity_updated_at
import com.chow.pomegranate.electricity_usage_unknown
import com.chow.pomegranate.electricity_week
import com.chow.pomegranate.electricity_yesterday
import com.chow.pomegranate.electricity_yesterday_no_data
import com.chow.pomegranate.electricity_yesterday_title
import com.chow.pomegranate.meter_alerts
import com.chow.pomegranate.meter_holiday_updates
import com.chow.pomegranate.refresh
import com.chow.pomegranate.retry
import com.chow.pomegranate.save_failed
import com.chow.pomegranate.timetable_more_actions
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.service.electricity.*
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import com.chow.pomegranate.utils.runSuspendCatching

@Composable
internal expect fun ElectricityAccess(content: @Composable () -> Unit)

@Composable
internal fun ElectricityScreen(viewModel: ElectricityViewModel = koinViewModel()) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val stack = LocalBackStack.current
    val tabs = ElectricityTab.entries
    val pager = key(state.demo, state.room?.key) {
        rememberPagerState(initialPage = state.tab.ordinal) { tabs.size }
    }
    val listState = rememberLazyListState()
    val details = tabs.map { tab ->
        key(state.demo, state.room?.key, tab, state.rangeFor(tab)) { rememberScrollState() }
    }
    val detail = details[pager.settledPage]
    val showBackToTop by remember(listState, detail) {
        derivedStateOf {
            if (detail.canScrollBackward) detail.lastScrolledBackward
            else listState.canScrollBackward && (listState.lastScrolledBackward || detail.lastScrolledBackward)
        }
    }
    // 向上滑动先收起宿舍信息，日期吸顶后再滚动当前分页的明细。
    val collapseHeader = remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || !listState.canScrollForward) return Offset.Zero
                return Offset(0f, -listState.dispatchRawDelta(-available.y))
            }
        }
    }
    LaunchedEffect(pager, pager.settledPage) {
        viewModel.selectTab(tabs[pager.settledPage])
    }
    ResultEffect<ElectricityRangeSelection> {
        viewModel.selectRange(it.start, it.end)
        pager.requestScrollToPage(ElectricityTab.Custom.ordinal)
    }

    LaunchedEffect(viewModel, state.demo, state.room?.code, state.refreshTime) {
        if (!state.demo && state.room != null) viewModel.refreshDaily(state.refreshTime)
    }
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val language = LocalAppLanguage.current
    LaunchedEffect(viewModel, language, snackbar) {
        viewModel.failures.collectLatest { failure ->
            if (failure != null) snackbar.showSnackbar(language.text(failure.messageResource()))
        }
    }
    val canRefresh = state.canRefresh
    val showRetry = state.failure != null && canRefresh
    val retryInBalanceRow = showRetry && state.latest == null && state.latestError != null
    Scaffold(topBar = {
        PomTopAppBar(
            title = { Text(stringResource(Res.string.electricity_query)) },
            navigationIcon = { BackIconButton(onClick = { stack.popDestination() }) },
            actions = {
                ElectricityInfoButton()
                IconButton(onClick = viewModel::refresh, enabled = canRefresh) {
                    Icon(Icons.Rounded.Refresh, stringResource(Res.string.refresh))
                }
                ElectricityMoreButton(state.demo)
            },
            footer = {
                key(state.demo, state.room?.key) {
                    CachedAcademicTimestamp(
                        state.updatedAtMillis,
                        manualRefresh = state.refreshing,
                        timestampLabel = Res.string.electricity_updated_at,
                        consumeTimestamp = viewModel::consumeTimestamp,
                    )
                }
            },
        )
    }, floatingActionButton = {
        BackToTopButton(showBackToTop) {
            scope.launch {
                detail.animateScrollTo(0)
                listState.animateScrollToItem(0)
            }
        }
    }) { padding ->
        if (!state.showContent) {
            LoadingContent(contentPadding = padding)
            return@Scaffold
        }
        PomPullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            enabled = canRefresh,
            modifier = Modifier.padding(padding.withoutBottom()),
        ) {
            val showPager = state.room != null && state.latestLoaded
            val bottom = 16.dp + padding.calculateBottomPadding()
            LazyColumn(
                state = listState,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    bottom = if (showPager) 0.dp else bottom,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("room") {
                    Box(Modifier.padding(top = 16.dp)) {
                        ElectricityRoomRow(state.room) { stack.add(ElectricityRoomsRoute) }
                    }
                }
                if (state.room == null) {
                    item("choose-room") { HintCard(stringResource(Res.string.electricity_choose_room_hint)) }
                } else if (retryInBalanceRow) {
                    item("balance") {
                        PomSettingValueRow(
                            stringResource(Res.string.electricity_remaining), Icons.Rounded.ElectricBolt, 0,
                            value = stringResource(Res.string.retry),
                            onClick = viewModel::refresh,
                        )
                    }
                } else {
                    item("balance") { LatestBalanceCard(state) }
                }
                if (showRetry && !retryInBalanceRow) item("retry") {
                    FilledTonalButton(
                        onClick = { if (state.latestError != null) viewModel.refresh() else viewModel.retryUsage() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.retry)) }
                }
                item("alerts") {
                    PomSettingRow(
                        stringResource(Res.string.meter_alerts), Icons.Rounded.Notifications, 1,
                        onClick = { stack.add(MeterSubscriptionsRoute) },
                    )
                }
                if (showPager) {
                    // 最后一项固定占一屏，切换长短内容或隐藏日期都不会改变外层滚动范围。
                    item("usage") {
                        Column(Modifier.fillParentMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            val selected = tabs[pager.currentPage]
                            StudyTabs(
                                labels = listOf(
                                    stringResource(Res.string.electricity_yesterday),
                                    stringResource(Res.string.electricity_week),
                                    stringResource(Res.string.electricity_month),
                                    stringResource(Res.string.electricity_custom),
                                ),
                                selected = pager.currentPage,
                            ) { index ->
                                if (tabs[index] == ElectricityTab.Custom &&
                                    (state.customRange == null || selected == ElectricityTab.Custom)
                                ) {
                                    stack.add(state.rangePickerRoute())
                                } else {
                                    scope.launch { pager.animateScrollToPage(index) }
                                }
                            }
                            HorizontalPager(
                                state = pager,
                                modifier = Modifier.fillMaxWidth()
                                    .weight(1f)
                                    .nestedScroll(collapseHeader),
                                verticalAlignment = Alignment.Top,
                                pageSpacing = 16.dp,
                            ) { index ->
                                val tab = tabs[index]
                                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                                    state.rangeFor(tab)?.let { (start, end) ->
                                        Text(
                                            stringResource(Res.string.electricity_custom_title, start.toString(), end.toString()),
                                            Modifier.padding(top = 8.dp, bottom = 4.dp),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                    Column(
                                        Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp)
                                            .verticalScroll(details[index]).padding(bottom = bottom),
                                    ) {
                                        UsageContent(state, tab) { stack.add(state.rangePickerRoute()) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageContent(state: ElectricityUiState, tab: ElectricityTab, onSelectRange: () -> Unit) {
    val page = state.pages[tab]
    when {
        tab == ElectricityTab.Yesterday -> YesterdayCard(state)
        tab == ElectricityTab.Custom && state.customRange == null -> {
            FilledTonalButton(onClick = onSelectRange, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.electricity_custom_range))
            }
        }
        page?.usage != null -> CustomUsageCard(page.usage)
        page?.error == null -> LoadingContent(Modifier.height(128.dp))
    }
}

@Composable
internal fun ElectricityMoreButton(demo: Boolean) {
    val repository = koinInject<MeterAlertRepository>()
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val failed = stringResource(Res.string.save_failed)
    val enabled by remember(repository, demo) { repository.holidayUpdates(demo) }.collectAsStateWithLifecycle(null)
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled != null) {
            Icon(Icons.Rounded.MoreVert, stringResource(Res.string.timetable_more_actions))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.meter_holiday_updates)) },
                trailingIcon = { Switch(checked = enabled == true, onCheckedChange = null) },
                onClick = {
                    val value = enabled != true
                    expanded = false
                    scope.launch {
                        runSuspendCatching { repository.setHolidayUpdates(demo, value) }
                            .onFailure { snackbar.showSnackbar(failed) }
                    }
                },
            )
        }
    }
}

@Composable
internal fun ElectricityInfoButton() {
    val stack = LocalBackStack.current
    IconButton(onClick = { stack.add(ElectricityInfoRoute) }) {
        Icon(Icons.Outlined.Info, stringResource(Res.string.description))
    }
}

@Composable
internal fun ElectricityRoomRow(room: ElectricityRoom?, onClick: () -> Unit) {
    PomSettingValueRow(
        stringResource(Res.string.campus_card_dorm), Icons.Rounded.Apartment, 0,
        value = room?.label() ?: stringResource(Res.string.campus_card_select_room),
        onClick = onClick,
    )
}

@Composable
private fun LatestBalanceCard(state: ElectricityUiState) {
    val latest = state.latest
    val low = state.lowBalance
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (low) colors.errorContainer
        else colors.surfaceContainerLow,
        contentColor = if (low) colors.onErrorContainer
        else colors.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ExpressiveIconBadge(
                    icon = Icons.Rounded.ElectricBolt,
                    variant = if (low) 1 else 0,
                    pressed = false,
                    containerColor = if (low) colors.error.copy(alpha = 0.14f).compositeOver(colors.errorContainer) else null,
                    contentColor = if (low) colors.onErrorContainer else null,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(Res.string.electricity_remaining),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (low) colors.onErrorContainer
                        else colors.onSurfaceVariant,
                    )
                    when {
                        latest != null -> Text(
                            stringResource(Res.string.electricity_energy_unit, latest.remaining),
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        state.latestLoading -> Text(
                            stringResource(Res.string.electricity_checking),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        state.latestLoaded && state.latestError == null -> Text(
                            stringResource(Res.string.electricity_no_reading),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (state.latestLoading && !state.refreshing) PomLoadingIndicator(size = 22.dp)
            }
            if (latest != null) {
                Text(
                    stringResource(Res.string.electricity_latest_reading, latest.readingAt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (low) colors.onErrorContainer
                    else colors.onSurfaceVariant,
                )
                if (low) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = colors.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            stringResource(
                                Res.string.electricity_low_balance_banner,
                                formatElectricityThreshold(state.threshold),
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YesterdayCard(state: ElectricityUiState) {
    val yesterday = state.yesterday
    val date = state.today.minus(1, DateTimeUnit.DAY)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(Res.string.electricity_yesterday_title, date.toString()),
                style = MaterialTheme.typography.titleMedium,
            )
            when {
                yesterday == null || yesterday.days.isEmpty() -> Text(
                    stringResource(Res.string.electricity_yesterday_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val day = yesterday.days.first()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                if (day.usage != null) {
                                    stringResource(
                                        Res.string.electricity_energy_unit,
                                        formatElectricityValue(day.usage),
                                    )
                                } else {
                                    stringResource(Res.string.electricity_usage_unknown)
                                },
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(Res.string.electricity_remaining_short, day.remaining),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (day.usage == null) {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomUsageCard(usage: ElectricityUsage) {
    val maxUsage = remember(usage.days) {
        maxOf(1.0, usage.days.mapNotNull { it.usage }.maxOrNull() ?: 0.0)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (usage.days.isNotEmpty()) UsageSummary(usage)
            if (usage.days.isEmpty()) {
                Text(
                    stringResource(Res.string.electricity_no_records),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(Res.string.electricity_daily_list),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp),
                )
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val compact = maxWidth / LocalDensity.current.fontScale < 312.dp
                    Column {
                        usage.days.forEach { day -> UsageDayRow(day, maxUsage, compact) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun UsageDayRow(day: ElectricityDay, maxUsage: Double, compact: Boolean) {
    val usageFraction = day.usage?.let { (it / maxUsage).coerceIn(0.0, 1.0).toFloat() } ?: 0f
    val usageText = if (day.usage != null) {
        stringResource(Res.string.electricity_energy_unit, formatElectricityValue(day.usage))
    } else {
        stringResource(Res.string.electricity_usage_unknown)
    }
    val remaining = stringResource(Res.string.electricity_remaining_short, day.remaining)
    val style = MaterialTheme.typography.bodyLarge
    val modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    if (compact) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(day.date.toString(), Modifier.padding(end = 8.dp), style = style)
                Text(usageText, style = MaterialTheme.typography.titleMedium)
            }
            Text(remaining, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
            UsageBar(usageFraction, Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.widthIn(max = 144.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(day.date.toString(), style = style)
                Text(remaining, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            UsageBar(usageFraction, Modifier.weight(1f))
            Text(usageText, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 72.dp))
        }
    }
}

@Composable
private fun UsageBar(fraction: Float, modifier: Modifier) {
    Box(
        modifier.height(8.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun HintCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            text,
            modifier = Modifier.padding(18.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun ElectricityFailure.messageResource() = when (this) {
    ElectricityFailure.BuildingNotFound -> Res.string.electricity_building_not_found
    ElectricityFailure.RoomNotFound -> Res.string.electricity_room_not_found
    ElectricityFailure.Unreachable -> Res.string.electricity_unreachable
    ElectricityFailure.Response, ElectricityFailure.SessionExpired -> Res.string.electricity_query_failed
}
