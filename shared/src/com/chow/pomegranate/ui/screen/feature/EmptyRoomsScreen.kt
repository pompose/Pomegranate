package com.chow.pomegranate.ui.screen.feature

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.twotone.DoorFront
import androidx.compose.material.icons.twotone.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.repository.MAX_ACADEMIC_WEEK
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.component.AcademicRefreshFeedback
import com.chow.pomegranate.ui.component.AnimatedLazyRow
import com.chow.pomegranate.ui.component.FitLabelSize
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.BackToTopButton
import com.chow.pomegranate.ui.component.CachedAcademicTimestamp
import com.chow.pomegranate.ui.component.EmptyContent
import com.chow.pomegranate.ui.component.EmptyMessage
import com.chow.pomegranate.ui.component.ExpressiveActionCard
import com.chow.pomegranate.ui.component.FileImportButton
import com.chow.pomegranate.ui.component.rememberSchoolFilePicker
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.component.LoadingContent
import com.chow.pomegranate.ui.component.PomPullToRefreshBox
import com.chow.pomegranate.ui.component.classroomText
import com.chow.pomegranate.ui.component.sheetInset
import com.chow.pomegranate.ui.component.withoutBottom
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.exam.examTimeNow
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.main.timetable.CompactDateDialog
import com.chow.pomegranate.ui.screen.main.timetable.sectionTimeRanges
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.number
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun EmptyRoomsScreen(viewModel: EmptyRoomsViewModel = koinViewModel()) {
    val stack = LocalBackStack.current
    val state by viewModel.state.collectAsState()
    AcademicRefreshFeedback(viewModel.refreshFailures)
    fun open(route: RoomOverlay) {
        if (stack.lastOrNull() == EmptyRoomsRoute) stack.add(route)
    }
    val now = examTimeNow()
    LaunchedEffect(now.date) { viewModel.updateDate(now.date) }
    LaunchedEffect(state.loading, state.schedules.isEmpty()) {
        if (!state.loading && state.schedules.isEmpty()) {
            while (stack.lastOrNull() is RoomPickerRoute) stack.removeLastOrNull()
        }
    }
    key(state.owner, state.week, now.date) {
        RoomSearch(state, viewModel, now, ::open)
    }
}

@Composable
private fun RoomSearch(
    state: EmptyRoomsState,
    viewModel: EmptyRoomsViewModel,
    now: LocalDateTime,
    open: (RoomOverlay) -> Unit,
) {
    val gridState = rememberLazyGridState()
    var selection by rememberSaveable(stateSaver = roomQuerySaver) { mutableStateOf<RoomQuery?>(null) }
    val query = selection ?: remember(state.campus, state.personal, now) {
        initialRoomQuery(state, now)
    }
    fun select(value: RoomQuery) {
        selection = value
        if (query != value) gridState.requestScrollToItem(0)
    }
    ResultEffect<RoomQuery> { select(it) }
    val picker = rememberSchoolFilePicker()
    RoomBrowser(
        state, now.date, query, gridState, ::select, viewModel::refresh, time = now.time,
        importTimetable = { viewModel.prepareImport(picker.open) { open(RoomImportRoute) } },
        open = open,
    )
}

private val roomQuerySaver = Saver<RoomQuery?, String>(
    save = { query -> query?.let { Json.encodeToString(it) } },
    restore = { Json.decodeFromString(it) },
)

@Composable
private fun campusLabels() = listOf(stringResource(Res.string.campus_canton_short), stringResource(Res.string.campus_foshan_short))

// 空教室同时提供两校区查询，避免把拓新楼显示为另一校区的正式楼名。
@Composable
private fun roomText(building: String, number: String = ""): String {
    val label = classroomText(building + number)
    return if (building == "拓新楼" && label == "实验楼$number") building + number else label
}

@Composable
internal fun RoomBrowser(
    state: EmptyRoomsState,
    today: LocalDate,
    query: RoomQuery,
    gridState: LazyGridState,
    select: (RoomQuery) -> Unit,
    refresh: () -> Unit,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    importTimetable: () -> Unit = {},
    time: LocalTime = LocalTime(0, 0),
    open: (RoomOverlay) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val stack = LocalBackStack.current
    val campus = query.campus
    val rooms = remember(state.schedules, campus) { state.schedules.filter { it.room.campus == campus } }
    val buildings = remember(rooms) {
        rooms.distinctBy { it.room.building }
            .sortedBy { it.accessNote != null }
            .map { it.room.building }
    }
    val filters = remember(query, buildings) {
        if (query.building == null || query.building in buildings) query
        else query.copy(building = null)
    }
    val hasData = state.schedules.isNotEmpty()
    val canRefresh = !state.loading && !state.importing
    val results = remember(rooms, filters) { matchingRoomDays(rooms, filters) }
    val windows = remember(state.personal, state.week, state.campus, campus, query.week, query.day, today) {
        state.studyWindows(filters, today)
    }
    val firstRemaining = filters.firstRemaining(today, state.week, time)
    val studyEnd = windows?.firstOrNull { filters.start in it && filters.end in it }?.last
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val quickWidth = 370.dp * scale
    val wide = maxWidth >= quickWidth * 2
    val buildingRow = @Composable {
        if (buildings.isNotEmpty()) {
            key(campus) {
                BuildingFilters(buildings, filters.building, inline = wide) { select(filters.copy(building = it)) }
            }
        }
    }
    Scaffold(
        contentWindowInsets = contentWindowInsets,
        topBar = {
            PomTopAppBar(
                title = {
                    Text(
                        stringResource(Res.string.empty_rooms), maxLines = 1,
                        autoSize = FitLabelSize(14.sp, 22.sp),
                    )
                },
                navigationIcon = { BackIconButton(onClick = { stack.removeLastOrNull() }) },
                actions = {
                    IconButton(onClick = { open(RoomSourceRoute) }) {
                        Icon(Icons.Outlined.Info, stringResource(Res.string.rooms_guide_title))
                    }
                    IconButton(onClick = refresh, enabled = canRefresh) {
                        Icon(Icons.Rounded.Refresh, stringResource(Res.string.refresh))
                    }
                },
                footer = {
                    if (hasData) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(if (wide) Modifier.width(quickWidth) else Modifier.fillMaxWidth()) {
                                RoomQuickFilters(filters, today, state.week, open)
                            }
                            if (wide) Box(Modifier.weight(1f)) { buildingRow() }
                        }
                        if (!wide) buildingRow()
                        if (filters.week > 0) RoomSummary(filters, results.size, wide)
                        if (filters.week > 0 && windows != null && studyEnd == null) {
                            Text(
                                stringResource(Res.string.rooms_study_busy),
                                Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (filters.week == 0) Spacer(Modifier.height(8.dp))
                    }
                    CachedAcademicTimestamp(
                        state.savedAt,
                        updating = state.loading,
                        manualRefresh = state.refreshing,
                        timestampLabel = if (state.imported) Res.string.rooms_import else Res.string.academic_cache_timestamp,
                    )
                },
            )
        },
        floatingActionButton = { if (hasData) BackToTopButton(gridState) },
    ) { padding ->
        PomPullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = refresh,
            contentPadding = padding,
            enabled = canRefresh && (hasData || state.savedAt != null || state.failed),
        ) {
            val viewport = if (hasData) padding.withoutBottom() else padding
            Column(Modifier.fillMaxSize().padding(viewport)) {
                if (state.loading && state.savedAt == null && !hasData) {
                    LoadingContent()
                    return@Column
                }
                if (state.loginRequired || state.failed || state.savedAt != null && state.schedules.isEmpty()) {
                    val message = when {
                        state.loginRequired -> Res.string.rooms_login
                        state.failed -> Res.string.load_failed
                        else -> Res.string.rooms_unavailable
                    }
                    val recoveryActions: @Composable () -> Unit = {
                        if (state.loginRequired) {
                            TextButton(onClick = { stack.add(LoginRoute) }) { Text(stringResource(Res.string.login)) }
                        }
                        if (state.failed) {
                            TextButton(onClick = refresh) { Text(stringResource(Res.string.retry)) }
                        }
                    }
                    val importError: @Composable () -> Unit = {
                        state.importError?.let { error ->
                            val reason = when (error) {
                                RoomImportError.InvalidFile -> Res.string.school_import_failed
                                RoomImportError.WrongSemester -> Res.string.rooms_import_semester
                                RoomImportError.SaveFailed -> Res.string.save_failed
                            }
                            Text(
                                stringResource(reason), color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (hasData) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                recoveryActions()
                                TextButton(onClick = { stack.add(CourseTimetableRoute) }) {
                                    Text(stringResource(Res.string.course_timetable))
                                }
                            }
                            importError()
                        }
                    } else {
                        EmptyContent(
                            message = stringResource(message),
                        ) {
                            FileImportButton(
                                label = stringResource(Res.string.school_import),
                                enabled = !state.loading,
                                onClick = importTimetable,
                                busy = state.importing,
                            )
                            recoveryActions()
                            importError()
                        }
                    }
                }
                if (hasData) {
                    RoomResults(
                        rooms, results, filters, gridState, padding.calculateBottomPadding(),
                        windows, firstRemaining, studyEnd, select, open,
                    )
                }
            }
        }
    }
}

@Composable
private fun roomShortDate(date: LocalDate): String {
    val months = stringArrayResource(Res.array.months_abbr)
    return stringResource(Res.string.rooms_date, months[date.month.number - 1], date.day.toString())
}

@Composable
private fun BuildingFilters(buildings: List<String>, selected: String?, inline: Boolean, select: (String?) -> Unit) {
    val index = buildings.indexOf(selected) + 1
    val state = rememberLazyListState(index)
    val width by remember(state) { derivedStateOf { state.layoutInfo.viewportSize.width } }
    LaunchedEffect(index, width) {
        if (width == 0) return@LaunchedEffect
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null) state.scrollToItem(index)
        else {
            val left = item.offset - layout.viewportStartOffset
            val right = item.offset + item.size - layout.viewportEndOffset
            if (left < 0) state.scrollBy(left.toFloat())
            else if (right > 0) state.scrollBy(right.toFloat())
        }
    }
    AnimatedLazyRow(
        state = state,
        contentPadding = PaddingValues(start = if (inline) 0.dp else 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(buildings.size + 1, key = { buildings.getOrNull(it - 1).orEmpty() }) { position ->
            val building = buildings.getOrNull(position - 1)
            FilterChip(
                selected = building == selected,
                onClick = { select(building) },
                label = { Text(building?.let { roomText(it) } ?: stringResource(Res.string.notice_filter_all)) },
            )
        }
    }
}

@Composable
private fun RoomQuickFilters(
    query: RoomQuery,
    today: LocalDate,
    currentWeek: Int,
    open: (RoomOverlay) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val compact = maxWidth < 350.dp * LocalDensity.current.fontScale
    val dates = remember(today, currentWeek) { roomDateChoices(today, currentWeek) }
    val selectedDate = query.date(today, currentWeek)
    val dateLabel = when {
        query.week == 0 -> stringResource(Res.string.select_date)
        selectedDate == null -> {
            val week = stringResource(Res.string.week_number, query.week.toString())
            val days = stringArrayResource(Res.array.days_of_week_abbr)
            "$week · ${days[query.day.ordinal]}"
        }
        selectedDate == today -> stringResource(Res.string.notice_filter_today)
        selectedDate == dates.getOrNull(1)?.date -> stringResource(Res.string.calendar_tomorrow)
        else -> roomShortDate(selectedDate)
    }
    val range = query.start..query.end
    val period = roomPresets[range]?.let { stringResource(it) } ?: periodLabel(range)
    val anchor = LocalRoomMenuAnchor.current
    val menu = LocalBackStack.current.lastOrNull()
    DisposableEffect(anchor) {
        onDispose {
            anchor?.campus = null
            anchor?.date = null
        }
    }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        RoomChoice(
            0, campusLabels()[query.campus.ordinal], menu is RoomPickerRoute && menu.picker == RoomPicker.Campus,
            Modifier.onGloballyPositioned { anchor?.campus = it.boundsInRoot().roundToIntRect() },
        ) { open(RoomPickerRoute(RoomPicker.Campus, query)) }
        RoomChoice(
            1, dateLabel, menu is RoomDateRoute || (menu is RoomPickerRoute && menu.picker != RoomPicker.Campus),
            Modifier.onGloballyPositioned { anchor?.date = it.boundsInRoot().roundToIntRect() },
        ) { open(RoomPickerRoute(RoomPicker.Date, query)) }
        RoomChoice(
            2, if (compact) periodNumbers(range) else period, menu is RoomFiltersRoute,
            description = stringResource(Res.string.rooms_select_periods) + " · " + period,
        ) { open(if (query.week == 0) RoomPickerRoute(RoomPicker.Date, query) else RoomFiltersRoute(query)) }
    }
}

private val allDay = 1..12
private val roomPresets = mapOf(
    allDay to Res.string.rooms_all_day,
    1..4 to Res.string.morning,
    5..8 to Res.string.afternoon,
    9..12 to Res.string.rooms_evening,
)

@Composable
private fun periodLabel(range: IntRange) =
    if (range.first == range.last) stringResource(Res.string.timetable_period_number, range.first.toString())
    else stringResource(Res.string.rooms_period_range, "${range.first}–${range.last}")

private fun periodNumbers(range: IntRange) =
    if (range.first == range.last) range.first.toString() else "${range.first}–${range.last}"

@Composable
private fun SingleChoiceSegmentedButtonRowScope.RoomChoice(
    index: Int,
    label: String,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    description: String = label,
    open: () -> Unit,
) {
    SegmentedButton(
        selected = expanded,
        onClick = open,
        shape = SegmentedButtonDefaults.itemShape(index, 3),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 4.dp),
        icon = {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, Modifier.weight(1f, fill = false).clearAndSetSemantics { contentDescription = description },
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, autoSize = FitLabelSize(9.sp, 14.sp),
            )
            val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "Room menu")
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp).rotate(angle))
        }
    }
}

@Composable
internal fun RoomPickerMenu(
    route: RoomPickerRoute,
    today: LocalDate,
    currentWeek: Int,
    manualWeek: Int = route.query.week,
    customDate: () -> Unit,
    chooseWeek: () -> Unit,
    select: (RoomQuery) -> Unit,
) {
    val query = route.query
    @Composable
    fun option(label: String, value: RoomQuery) {
        DropdownMenuItem(
            text = { Text(label) },
            modifier = Modifier.semantics { selected = value == query },
            trailingIcon = if (value == query) ({ Icon(Icons.Rounded.Check, null) }) else null,
            onClick = { select(value) },
        )
    }
    when (route.picker) {
        RoomPicker.Campus -> campusLabels().forEachIndexed { index, label ->
            option(label, query.atCampus(Campus.entries[index]))
        }
        RoomPicker.Week -> for (week in 1..MAX_ACADEMIC_WEEK) {
            option(stringResource(Res.string.week_number, week.toString()), query.copy(week = week))
        }
        RoomPicker.Date -> {
            val dates = remember(today, currentWeek) { roomDateChoices(today, currentWeek) }
            if (dates.isEmpty()) {
                // 只有缺少校历基准时才手选教学周，不猜测日期。
                val days = stringArrayResource(Res.array.days_of_week)
                DropdownMenuItem(
                    text = {
                        Text(if (manualWeek == 0) stringResource(Res.string.rooms_week)
                            else stringResource(Res.string.week_number, manualWeek.toString()))
                    },
                    trailingIcon = { Icon(Icons.Rounded.ExpandMore, null) },
                    onClick = chooseWeek,
                )
                if (manualWeek > 0) for (day in DayOfWeek.entries) {
                    option(days[day.ordinal], query.copy(week = manualWeek, day = day))
                }
            } else {
                dates.forEachIndexed { index, value ->
                    val label = when (index) {
                        0 -> Res.string.notice_filter_today
                        1 -> Res.string.calendar_tomorrow
                        else -> Res.string.rooms_day_after_tomorrow
                    }
                    option(stringResource(label), query.onDate(value))
                }
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.rooms_custom_date)) },
                    trailingIcon = { Icon(Icons.Outlined.DateRange, null) },
                    onClick = customDate,
                )
            }
        }
    }
}

@Composable
internal fun RoomDateDialog(
    query: RoomQuery,
    today: LocalDate,
    currentWeek: Int,
    dismiss: () -> Unit,
    select: (RoomQuery) -> Unit,
) {
    val dates = remember(today, currentWeek) { roomCalendarDates(today, currentWeek) }
    if (dates.isEmpty()) return
    key(today, currentWeek) {
        CompactDateDialog(
            initial = query.date(today, currentWeek) ?: today,
            first = dates.first().date,
            last = dates.last().date,
            confirmLabel = stringResource(Res.string.confirm),
            onCancel = dismiss,
            onConfirm = { date -> dates.find { it.date == date }?.let { select(query.onDate(it)) } },
        )
    }
}

@Composable
private fun RoomSummary(query: RoomQuery, size: Int, wide: Boolean) {
    val times = remember(query.campus) { sectionTimeRanges(query.campus) }
    val count = stringResource(if (size == 1) Res.string.rooms_count_one else Res.string.rooms_count, size)
    val time = "${times[query.start - 1].first}–${times[query.end - 1].second}"
    val summary = if (wide) {
        val week = stringResource(Res.string.week_number, query.week.toString())
        val weekday = stringArrayResource(Res.array.days_of_week)[query.day.ordinal]
        "$week · $weekday · $time · $count"
    } else "$time · $count"
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(summary, style = MaterialTheme.typography.titleSmall)
        RoomLegend()
    }
}

@Composable
private fun RoomResults(
    rooms: List<RoomSchedule>,
    results: List<RoomDay>,
    query: RoomQuery,
    gridState: LazyGridState,
    bottomInset: Dp,
    windows: List<IntRange>?,
    firstRemaining: Int,
    studyEnd: Int?,
    select: (RoomQuery) -> Unit,
    open: (RoomOverlay) -> Unit,
) {
    val (campus, week, _, start, end, onlyFree) = query
    val allDayOnly = start..end == allDay && onlyFree
    val times = remember(campus) { sectionTimeRanges(campus) }
    val buildingNote = if (query.building != null && results.size > 1) {
        results.first().schedule.accessNote?.takeIf { note -> results.all { it.schedule.accessNote == note } }
    } else null
    val filters = { open(RoomFiltersRoute(query)) }
    if (week == 0) {
        EmptyContent(
            contentPadding = PaddingValues(bottom = bottomInset),
            message = stringResource(Res.string.rooms_week),
            icon = Icons.TwoTone.DoorFront,
        ) {
            FilledTonalButton(onClick = { open(RoomPickerRoute(RoomPicker.Date, query)) }) {
                Text(stringResource(Res.string.select_date))
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(320.dp),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp + bottomInset,
        ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (buildingNote != null) {
            item(key = "access-note", span = { GridItemSpan(maxLineSpan) }) {
                AccessNote(buildingNote, detailed = true)
            }
        }
        if (results.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyMessage(
                    stringResource(if (allDayOnly && rooms.isNotEmpty()) Res.string.rooms_no_all_day else Res.string.rooms_none),
                    icon = Icons.TwoTone.SearchOff,
                ) {
                    if (start < end && onlyFree) {
                        val shorter = remember(rooms, query, windows, firstRemaining) {
                            val days = matchingRoomDays(rooms, query.copy(onlyFree = false))
                            shorterRoomQuery(days, query, windows, firstRemaining)
                        }
                        if (shorter != null) {
                            FilledTonalButton(onClick = { select(shorter) }) {
                                val period = periodLabel(shorter.start..shorter.end)
                                Text(stringResource(Res.string.rooms_study_shorten, period))
                            }
                        }
                    }
                    TextButton(onClick = filters) { Text(stringResource(Res.string.rooms_filter)) }
                }
            }
        }
        items(results, key = { it.schedule.room.label }, contentType = { "room" }) { result ->
            val room = result.schedule.room
            val availability = result.availability(start, end)
            val status = when {
                availability.through != null && studyEnd != null && end >= firstRemaining -> stringResource(
                    if (result.schedule.accessNote != null) Res.string.rooms_gap_until else Res.string.rooms_study_until,
                    times[minOf(studyEnd, availability.through) - 1].second,
                )
                availability.through == 12 && start == 1 -> stringResource(Res.string.rooms_free_all_day)
                availability.through != null -> stringResource(Res.string.rooms_free, times[availability.through - 1].second)
                else -> availability.slot.label()
            }
            ExpressiveActionCard(onClick = { open(RoomWeekRoute(room.label, query)) }) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(roomText(room.building, room.number), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
                        Text(
                            status, style = MaterialTheme.typography.titleSmall,
                            color = if (availability.slot == RoomSlot.Free) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                    RoomPeriods(result.slots, start..end)
                    if (buildingNote == null) result.schedule.accessNote?.let { AccessNote(it) }
                }
            }
        }
    }
}

@Composable
private fun AccessNote(access: RoomAccessNote, detailed: Boolean = false) {
    val note = when {
        !detailed -> Res.string.rooms_access_check
        access == RoomAccessNote.Events -> Res.string.rooms_access_events
        else -> Res.string.rooms_access_lab
    }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = color)
        Text(
            stringResource(note), color = color,
            style = if (detailed) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun RoomLegend() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RoomSlot.entries.forEach { slot ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(slot.background(), MaterialTheme.shapes.extraSmall))
                Text(
                    slot.label(), Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private data class Availability(val slot: RoomSlot, val through: Int? = null)

private fun RoomDay.availability(start: Int, end: Int): Availability {
    val through = freeThrough(start)
    return when {
        through >= end -> Availability(RoomSlot.Free, through)
        RoomSlot.Occupied in slots.subList(start - 1, end) -> Availability(RoomSlot.Occupied)
        else -> Availability(RoomSlot.Unknown)
    }
}

@Composable
internal fun RoomFilters(
    initial: RoomQuery,
    state: EmptyRoomsState = EmptyRoomsState(),
    today: LocalDate = currentLocalDate(),
    time: LocalTime = LocalTime(0, 0),
    apply: (RoomQuery) -> Unit,
) {
    var start by rememberSaveable { mutableIntStateOf(initial.start) }
    var end by rememberSaveable { mutableIntStateOf(initial.end) }
    var onlyFree by rememberSaveable { mutableStateOf(initial.onlyFree) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    val windows = remember(state.personal, state.week, state.campus, initial, today) {
        state.studyWindows(initial, today)
    }
    val first = initial.firstRemaining(today, state.week, time)
    val ranges = remember(windows, first) {
        windows?.mapNotNull { window ->
            (maxOf(first, window.first)..window.last).takeUnless { it.isEmpty() }
        }
    }
    val conflict = windows != null && windows.none { start in it && end in it }
    val times = remember(initial.campus) { sectionTimeRanges(initial.campus) }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
        val inset = maxWidth.sheetInset()
        val compact = maxWidth - inset * 2 < 320.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(horizontal = inset),
            ) {
                FlowRow(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.rooms_select_periods), style = MaterialTheme.typography.titleLarge)
                    Text("${times[start - 1].first}–${times[end - 1].second}", style = MaterialTheme.typography.titleMedium)
                }
                val usePresets = ranges == null || ranges == listOf(allDay)
                if (usePresets || !ranges.isNullOrEmpty()) {
                    Text(
                        stringResource(if (windows == null) Res.string.rooms_study_missing else Res.string.rooms_study_windows),
                        Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (range in if (usePresets) roomPresets.keys else ranges.orEmpty()) {
                            FilterChip(
                                selected = start..end == range,
                                onClick = {
                                    start = range.first
                                    end = range.last
                                    pickingEnd = false
                                },
                                label = {
                                    val label = if (usePresets) stringResource(roomPresets.getValue(range)) else periodLabel(range)
                                    if (compact && !usePresets) {
                                        Text(periodNumbers(range), Modifier.clearAndSetSemantics { contentDescription = label })
                                    } else Text(label)
                                },
                            )
                        }
                    }
                }
                Text(
                    stringResource(if (conflict) Res.string.rooms_study_busy else Res.string.rooms_study_choose),
                    Modifier.padding(top = 8.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (conflict) colors.error else colors.onSurfaceVariant,
                )
                for (row in allDay.chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (section in row) {
                            val active = section in start..end
                            val busy = windows != null && windows.none { section in it }
                            Surface(
                                selected = active,
                                onClick = {
                                    if (pickingEnd) {
                                        end = maxOf(start, section)
                                        start = minOf(start, section)
                                    } else {
                                        start = section
                                        end = section
                                    }
                                    pickingEnd = !pickingEnd
                                },
                                modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                                color = if (active) colors.primary else colors.surfaceContainerHigh,
                                contentColor = if (active) colors.onPrimary else colors.onSurface,
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Column(
                                    Modifier.padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        section.toString(), style = MaterialTheme.typography.labelLarge,
                                        textDecoration = if (busy) TextDecoration.LineThrough else null,
                                    )
                                    Text(times[section - 1].first, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 48.dp)
                        .toggleable(onlyFree, role = Role.Switch) { onlyFree = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.rooms_only), Modifier.weight(1f))
                    Switch(checked = onlyFree, onCheckedChange = null)
                }
            }
            Button(
                onClick = { apply(initial.copy(start = start, end = end, onlyFree = onlyFree)) },
                enabled = initial.week > 0,
                modifier = Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 12.dp),
            ) { Text(stringResource(Res.string.apply_filters)) }
        }
    }
}

@Composable
internal fun RoomSource(dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.rooms_guide_title)) },
        text = { Text(stringResource(Res.string.rooms_guide), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.close)) } },
    )
}

@Composable
private fun RoomSlot.label() = stringResource(
    when (this) {
        RoomSlot.Free -> Res.string.rooms_vacant
        RoomSlot.Occupied -> Res.string.rooms_busy
        RoomSlot.Unknown -> Res.string.rooms_unknown
    }
)

@Composable
private fun RoomSlot.background() = with(MaterialTheme.colorScheme) {
    when (this@background) {
        RoomSlot.Free -> primaryContainer
        RoomSlot.Occupied -> surfaceContainerHighest
        RoomSlot.Unknown -> tertiaryContainer
    }
}

private val PeriodNumberSize = FitLabelSize(8.sp, 11.sp)

@Composable
private fun RoomPeriods(slots: List<RoomSlot>, range: IntRange) {
    val shape = MaterialTheme.shapes.extraSmall
    val indicator = MaterialTheme.colorScheme.primary
    val gap = 2.dp
    Row(
        modifier = Modifier.drawBehind {
            val spacing = gap.roundToPx().toFloat()
            val step = (size.width + spacing) / slots.size
            val offset = if (layoutDirection == LayoutDirection.Ltr) range.first - 1 else slots.size - range.last
            val width = step * (range.last - range.first + 1) - spacing
            val height = 2.dp.toPx()
            drawRoundRect(
                color = indicator,
                topLeft = Offset(offset * step, size.height - height),
                size = Size(width.coerceAtLeast(0f), height),
                cornerRadius = CornerRadius(height / 2),
            )
        }.padding(bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        slots.forEachIndexed { index, slot ->
            val period = index + 1
            val label = stringResource(Res.string.class_period, period.toString()) + " · " + slot.label()
            val background = if (period in range && slot == RoomSlot.Free) indicator else slot.background()
            Box(
                Modifier.weight(1f).background(background, shape)
                    .clearAndSetSemantics {
                        contentDescription = label
                        selected = period in range
                    }.padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (slot == RoomSlot.Unknown) "?" else period.toString(),
                    color = if (slot == RoomSlot.Occupied) MaterialTheme.colorScheme.onSurfaceVariant else contentColorFor(background),
                    textDecoration = if (slot == RoomSlot.Occupied) TextDecoration.LineThrough else null,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, autoSize = PeriodNumberSize,
                )
            }
        }
    }
}

@Composable
internal fun RoomWeekDialog(
    schedule: RoomSchedule,
    query: RoomQuery,
    dismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val weekLabel = stringResource(Res.string.week_number, query.week.toString())
    val weekdays = stringArrayResource(Res.array.days_of_week)
    val times = sectionTimeRanges(query.campus)
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(roomText(schedule.room.building, schedule.room.number))
                Text(
                    "$weekLabel · ${weekdays[query.day.ordinal]}",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
            }
        },
        text = {
            val day = remember(schedule, query.week, query.day) { schedule.day(query.week, query.day) }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                schedule.accessNote?.let {
                    AccessNote(it, detailed = true)
                    Spacer(Modifier.height(8.dp))
                }
                day.statusRanges().forEachIndexed { index, range ->
                    if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                    val status = day.slots[range.first - 1]
                    val (icon, tint) = when (status) {
                        RoomSlot.Free -> Icons.Outlined.CheckCircle to colors.primary
                        RoomSlot.Occupied -> Icons.Outlined.EventBusy to colors.onSurfaceVariant
                        RoomSlot.Unknown -> Icons.Outlined.HelpOutline to colors.tertiary
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.padding(end = 8.dp)) {
                            Text(
                                "${times[range.first - 1].first}–${times[range.last - 1].second}",
                                style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                            )
                            Text(periodLabel(range), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(icon, null, Modifier.size(18.dp), tint = tint)
                            Text(status.label(), style = MaterialTheme.typography.labelLarge, color = tint)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.close)) } },
    )
}
