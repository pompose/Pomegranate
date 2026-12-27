package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.twotone.DoorFront
import androidx.compose.material.icons.twotone.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.repository.MAX_ACADEMIC_WEEK
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.component.AnimatedLazyRow
import com.chow.pomegranate.ui.component.FitLabelSize
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.BackToTopButton
import com.chow.pomegranate.ui.component.CachedAcademicTimestamp
import com.chow.pomegranate.ui.component.EmptyContent
import com.chow.pomegranate.ui.component.ExpressiveActionCard
import com.chow.pomegranate.ui.component.FileImportButton
import com.chow.pomegranate.ui.component.rememberSchoolFilePicker
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.component.classroomText
import com.chow.pomegranate.ui.component.withoutBottom
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.main.timetable.sectionTimeRanges
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.timeFormat
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Instant

@Composable
internal fun EmptyRoomsScreen(viewModel: EmptyRoomsViewModel = koinViewModel()) {
    val stack = LocalBackStack.current
    val state by viewModel.state.collectAsState()
    fun open(route: RoomOverlay) {
        if (stack.lastOrNull() == EmptyRoomsRoute) stack.add(route)
    }
    val gridState = rememberLazyGridState()
    var selection by rememberSaveable(stateSaver = roomQuerySaver) { mutableStateOf<RoomQuery?>(null) }
    val query = selection ?: remember(state.week, state.campus, viewModel.today) {
        initialRoomQuery(state, viewModel.today)
    }
    fun select(value: RoomQuery) {
        if (query != value) {
            selection = value
            gridState.requestScrollToItem(0)
        }
    }
    ResultEffect<RoomQuery> { select(it) }
    val picker = rememberSchoolFilePicker()
    RoomBrowser(
        state, viewModel.today, query, gridState, ::select, viewModel::refresh,
        importTimetable = { viewModel.prepareImport(picker.open) { open(RoomImportRoute) } },
        open = ::open,
    )
}

private val roomQuerySaver = Saver<RoomQuery?, String>(
    save = { query -> query?.let { Json.encodeToString(it) } },
    restore = { Json.decodeFromString(it) },
)

internal fun initialRoomQuery(state: EmptyRoomsState, today: LocalDate) =
    RoomQuery(state.campus, state.week, today.dayOfWeek, 1, 12, true)

@Composable
private fun campusLabels() = listOf(stringResource(Res.string.campus_canton_short), stringResource(Res.string.campus_foshan_short))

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
    open: (RoomOverlay) -> Unit,
) {
    val stack = LocalBackStack.current
    val campus = query.campus
    val rooms = remember(state.schedules, campus) { state.schedules.filter { it.room.campus == campus } }
    val buildings = remember(rooms) { rooms.map { it.room.building }.distinct() }
    var building by rememberSaveable(campus) { mutableStateOf<String?>(null) }
    val selectedBuilding = building?.takeIf { it in buildings }
    val hasData = state.schedules.isNotEmpty()
    val filters = { open(RoomFiltersRoute(query)) }
    Scaffold(
        contentWindowInsets = contentWindowInsets,
        topBar = {
            PomTopAppBar(
                title = {
                    Text(
                        stringResource(Res.string.empty_rooms), maxLines = 1,
                        autoSize = TextAutoSize.StepBased(14.sp, 22.sp),
                    )
                },
                navigationIcon = { BackIconButton(onClick = { stack.removeLastOrNull() }) },
                actions = {
                    if (hasData) IconButton(onClick = filters) {
                        Icon(Icons.Rounded.Tune, stringResource(Res.string.rooms_filter))
                    }
                    IconButton(onClick = { open(RoomSourceRoute) }) {
                        Icon(Icons.Outlined.Info, stringResource(Res.string.rooms_estimate))
                    }
                    if (!state.loading && !state.importing) AcademicRefreshAction(refresh)
                },
                footer = {
                    if (hasData) {
                        val listState = key(campus) { rememberLazyListState() }
                        val quickFilters = @Composable { RoomQuickFilters(query, today, state.week, select, filters) }
                        val buildingFilters = @Composable {
                            AnimatedLazyRow(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(buildings.size + 1) { index ->
                                    val name = buildings.getOrNull(index - 1)
                                    FilterChip(
                                        selected = selectedBuilding == name,
                                        onClick = {
                                            building = name
                                            gridState.requestScrollToItem(0)
                                        },
                                        label = {
                                            Text(if (name == null) stringResource(Res.string.notice_filter_all) else classroomText(name))
                                        },
                                    )
                                }
                            }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val quickWidth = 360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                            if (maxWidth >= quickWidth + 260.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(quickWidth)) { quickFilters() }
                                    Box(Modifier.weight(1f)) { buildingFilters() }
                                }
                            } else {
                                Column {
                                    quickFilters()
                                    buildingFilters()
                                }
                            }
                        }
                    }
                    CachedAcademicTimestamp(
                        state.savedAt,
                        updating = state.loading,
                        timestampLabel = if (state.imported) Res.string.rooms_import else Res.string.academic_cache_timestamp,
                    )
                },
            )
        },
        floatingActionButton = { if (hasData) BackToTopButton(gridState) },
    ) { padding ->
        val viewport = if (hasData) padding.withoutBottom() else padding
        Column(Modifier.fillMaxSize().padding(viewport)) {
            if (state.importing || state.loading && state.savedAt == null) LinearProgressIndicator(Modifier.fillMaxWidth())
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
            if (hasData) RoomResults(rooms, selectedBuilding, query, gridState, padding.calculateBottomPadding(), open)
        }
    }
}

@Composable
private fun RoomQuickFilters(
    query: RoomQuery,
    today: LocalDate,
    currentWeek: Int,
    select: (RoomQuery) -> Unit,
    filters: () -> Unit,
) {
    val campuses = campusLabels()
    val weekdays = stringArrayResource(Res.array.days_of_week)
    val times = sectionTimeRanges(query.campus)
    val weekLabel = stringResource(Res.string.week_number, query.week.toString())
    val dates = remember(today, currentWeek) { roomDateChoices(today, currentWeek) }
    val months = stringArrayResource(Res.array.months_abbr)
    @Composable
    fun shortDate(date: LocalDate) = stringResource(
        Res.string.rooms_date, months[date.month.number - 1], date.day.toString(),
    )
    val dateLabels = dates.mapIndexed { index, (date, _) ->
        val day = weekdays[date.dayOfWeek.ordinal]
        when (index) {
            0 -> stringResource(Res.string.notice_filter_today) + " · " + day
            1 -> stringResource(Res.string.calendar_tomorrow) + " · " + day
            else -> "${shortDate(date)} · $day"
        }
    }
    val offset = (query.week - currentWeek) * 7 + query.day.ordinal - today.dayOfWeek.ordinal
    val dateLabel = when {
        query.week == 0 -> stringResource(Res.string.rooms_week)
        currentWeek == 0 -> "$weekLabel · ${weekdays[query.day.ordinal]}"
        offset == 0 -> stringResource(Res.string.notice_filter_today)
        offset == 1 -> stringResource(Res.string.calendar_tomorrow)
        else -> shortDate(today.plus(offset, DateTimeUnit.DAY))
    }
    val periods = roomPeriodChoices.map { range ->
        val label = roomPresets[range]?.let { stringResource(it) }
            ?: stringResource(Res.string.timetable_period_number, range.first.toString())
        "$label  ${times[range.first - 1].first}–${times[range.last - 1].second}"
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoomChoice(campuses[query.campus.ordinal], campuses, query.campus.ordinal) {
            select(query.copy(campus = Campus.entries[it]))
        }
        if (dates.isEmpty()) {
            TextButton(onClick = filters) { Text(dateLabel) }
        } else {
            RoomChoice(dateLabel, dateLabels, offset.takeIf { it in dates.indices }) { index ->
                val date = dates[index]
                select(query.copy(week = date.week, day = date.date.dayOfWeek))
            }
        }
        RoomChoice(
            roomPresets[query.start..query.end]?.let { stringResource(it) }
                ?: "${times[query.start - 1].first}–${times[query.end - 1].second}",
            periods,
            roomPeriodChoices.indexOf(query.start..query.end),
        ) { index ->
            select(query.withPeriod(roomPeriodChoices[index]))
        }
    }
}

private val allDay = 1..12
private val roomPresets = mapOf(
    allDay to Res.string.rooms_all_day,
    1..4 to Res.string.morning,
    5..8 to Res.string.afternoon,
    9..12 to Res.string.rooms_evening,
)
private val roomPeriodChoices = roomPresets.keys.toList() + allDay.map { it..it }

private fun RoomQuery.withPeriod(range: IntRange) =
    copy(start = range.first, end = range.last, onlyFree = range == allDay || onlyFree)

internal data class RoomDate(val date: LocalDate, val week: Int)

internal fun roomDateChoices(today: LocalDate, week: Int): List<RoomDate> {
    if (week !in 1..MAX_ACADEMIC_WEEK) return emptyList()
    val remaining = (MAX_ACADEMIC_WEEK - week + 1) * 7 - today.dayOfWeek.ordinal
    return List(minOf(7, remaining)) { offset ->
        RoomDate(today.plus(offset, DateTimeUnit.DAY), week + (today.dayOfWeek.ordinal + offset) / 7)
    }
}

@Composable
private fun RoomChoice(label: String, options: List<String>, selected: Int?, choose: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { if (options.size == 1) choose(0) else expanded = true },
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            Text(label, maxLines = 1)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            options.forEachIndexed { index, value ->
                DropdownMenuItem(
                    text = { Text(value) },
                    trailingIcon = if (index == selected) ({ Icon(Icons.Rounded.Check, null) }) else null,
                    onClick = {
                        expanded = false
                        choose(index)
                    },
                )
            }
        }
    }
}

@Composable
private fun RoomResults(
    rooms: List<RoomSchedule>,
    selectedBuilding: String?,
    query: RoomQuery,
    gridState: LazyGridState,
    bottomInset: Dp,
    open: (RoomOverlay) -> Unit,
) {
    val (campus, week, _, start, end, onlyFree) = query
    val allDayOnly = start..end == allDay && onlyFree
    val times = remember(campus) { sectionTimeRanges(campus) }
    val results = remember(rooms, selectedBuilding, query) {
        matchingRoomDays(rooms, selectedBuilding, query)
    }
    if (results.isEmpty()) {
        val message = when {
            week == 0 -> Res.string.rooms_week
            allDayOnly && rooms.isNotEmpty() -> Res.string.rooms_no_all_day
            else -> Res.string.rooms_none
        }
        EmptyContent(
            contentPadding = PaddingValues(bottom = bottomInset),
            message = stringResource(message),
            icon = if (week == 0) Icons.TwoTone.DoorFront else Icons.TwoTone.SearchOff,
        )
        return
    }
    val colors = MaterialTheme.colorScheme
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(320.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + bottomInset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "room-summary", contentType = "summary", span = { GridItemSpan(maxLineSpan) }) {
            FlowRow(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                val range = if (start == end) start.toString() else "$start–$end"
                val period = stringResource(
                    if (start == end) Res.string.timetable_period_number else Res.string.rooms_period_range, range,
                )
                val count = stringResource(
                    if (results.size == 1) Res.string.rooms_count_one else Res.string.rooms_count, results.size,
                )
                Text(
                    "$period · $count",
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RoomSlot.entries.forEach { slot ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(slot.background(), MaterialTheme.shapes.extraSmall))
                            Text(
                                slot.label(), Modifier.padding(start = 4.dp),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        items(results, key = { it.schedule.room.label }, contentType = { "room" }) { result ->
            val room = result.schedule.room
            val availability = result.availability(start, end)
            val status = when {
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
                        Text(classroomText(room.label), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
                        Text(
                            status, style = MaterialTheme.typography.titleSmall,
                            color = if (availability.slot == RoomSlot.Free) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                    RoomPeriods(result.slots, start..end)
                }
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
internal fun RoomFilters(initial: RoomQuery, apply: (RoomQuery) -> Unit) {
    val campuses = campusLabels()
    val weekdays = stringArrayResource(Res.array.days_of_week)
    var campus by rememberSaveable { mutableStateOf(initial.campus) }
    var week by rememberSaveable { mutableIntStateOf(initial.week) }
    var day by rememberSaveable { mutableStateOf(initial.day) }
    var start by rememberSaveable { mutableIntStateOf(initial.start) }
    var end by rememberSaveable { mutableIntStateOf(initial.end) }
    var onlyFree by rememberSaveable { mutableStateOf(initial.onlyFree) }
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            CourseFilterOptions(stringResource(Res.string.campus), campuses, campus.ordinal, 2) {
                campus = Campus.entries[it]
            }
            val weeks = (1..MAX_ACADEMIC_WEEK).map { stringResource(Res.string.week_number, it.toString()) }
            FilterChoice(
                stringResource(Res.string.week),
                weeks.getOrNull(week - 1) ?: stringResource(Res.string.rooms_week),
                weeks,
            ) { week = it + 1 }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 276.dp * LocalDensity.current.fontScale) 7 else 4
                CourseFilterOptions(
                    stringResource(Res.string.weekday), stringArrayResource(Res.array.days_of_week_abbr),
                    day.ordinal, columns, descriptions = weekdays, round = true,
                ) { day = DayOfWeek.entries[it] }
            }
            val periods = sectionTimeRanges(campus).mapIndexed { index, time ->
                stringResource(Res.string.class_period, (index + 1).toString()) + "  ${time.first}–${time.second}"
            }
            FilterChoice(stringResource(Res.string.rooms_start), periods[start - 1], periods) {
                val length = if (start..end == allDay) 0 else end - start
                start = it + 1
                end = minOf(start + length, periods.size)
            }
            FilterChoice(stringResource(Res.string.rooms_end), periods[end - 1], periods.drop(start - 1)) {
                end = start + it
            }
            Row(
                Modifier.fillMaxWidth().toggleable(onlyFree, role = Role.Switch) { onlyFree = it },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.rooms_only), Modifier.weight(1f))
                Switch(checked = onlyFree, onCheckedChange = null)
            }
        }
        Button(
            onClick = { apply(RoomQuery(campus, week, day, start, end, onlyFree)) },
            enabled = week > 0,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        ) { Text(stringResource(Res.string.apply_filters)) }
    }
}

@Composable
internal fun RoomSource(state: EmptyRoomsState, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.rooms_estimate)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.rooms_guide))
                state.savedAt?.let {
                    val saved = Instant.fromEpochMilliseconds(it).toLocalDateTime(campusZone)
                    val label = if (state.imported) Res.string.rooms_import else Res.string.academic_cache_timestamp
                    Text(stringResource(label, "${saved.date} ${timeFormat.format(saved.time)}"))
                }
            }
        },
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
        RoomSlot.Free -> surfaceContainerHighest
        RoomSlot.Occupied -> primary
        RoomSlot.Unknown -> tertiaryContainer
    }
}

private val PeriodNumberSize = FitLabelSize(8.sp, 11.sp)

@Composable
private fun RoomPeriods(slots: List<RoomSlot>, range: IntRange) {
    val shape = MaterialTheme.shapes.extraSmall
    val indicator = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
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
            val background = slot.background()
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
                    color = contentColorFor(background), style = MaterialTheme.typography.labelSmall,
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
        title = { Text(classroomText(schedule.room.label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$weekLabel · ${weekdays[query.day.ordinal]}", color = colors.primary)
                val day = schedule.day(query.week, query.day)
                RoomPeriods(day.slots, query.start..query.end)
                day.statusRanges().forEach { range ->
                    val status = day.slots[range.first - 1]
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${times[range.first - 1].first}–${times[range.last - 1].second}")
                        Text(
                            status.label(),
                            color = if (status == RoomSlot.Free) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.close)) } },
    )
}
