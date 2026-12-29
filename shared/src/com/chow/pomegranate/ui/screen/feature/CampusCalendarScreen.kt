package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.academic_calendar_unavailable
import com.chow.pomegranate.calendar_date_label
import com.chow.pomegranate.calendar_days_ago
import com.chow.pomegranate.calendar_days_until
import com.chow.pomegranate.calendar_tomorrow
import com.chow.pomegranate.notice_filter_yesterday
import com.chow.pomegranate.calendar_short_title
import com.chow.pomegranate.calendar_week
import com.chow.pomegranate.calendar_month
import com.chow.pomegranate.calendar_new_year
import com.chow.pomegranate.calendar_spring
import com.chow.pomegranate.calendar_qingming
import com.chow.pomegranate.calendar_labour
import com.chow.pomegranate.calendar_dragon_boat
import com.chow.pomegranate.calendar_mid_autumn
import com.chow.pomegranate.calendar_national_day
import com.chow.pomegranate.campus_calendar
import com.chow.pomegranate.date_range
import com.chow.pomegranate.days_of_week_abbr
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.holiday_data_unavailable
import com.chow.pomegranate.holiday_marker
import com.chow.pomegranate.makeup_workday_marker
import com.chow.pomegranate.notice_filter_today
import com.chow.pomegranate.months_abbr
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.NationalHoliday
import com.chow.pomegranate.repository.NationalHolidayRepository
import com.chow.pomegranate.repository.NationalHolidayYear
import com.chow.pomegranate.repository.bundledNationalHoliday
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.repository.firstTeachingMonday
import com.chow.pomegranate.repository.holidayMarkers
import com.chow.pomegranate.repository.CampusCalendarRepository
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionExpiredException
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.academicAction
import com.chow.pomegranate.ui.component.AnimatedLazyColumn
import com.chow.pomegranate.ui.component.CachedAcademicTimestamp
import com.chow.pomegranate.ui.component.EmptyContent
import com.chow.pomegranate.ui.component.LoadingContent
import com.chow.pomegranate.ui.component.NotLoggedInContent
import com.chow.pomegranate.ui.component.PomPullToRefreshBox
import com.chow.pomegranate.ui.component.PomToolbarSurface
import com.chow.pomegranate.ui.component.scaleBetween
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.refresh_failed
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.utils.runSuspendCatching
import com.chow.pomegranate.week
import com.kizitonwose.calendar.core.daysOfWeek
import com.kizitonwose.calendar.core.plusDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Serializable
data object CampusCalendarRoute : NavKey

@Composable
internal fun CampusCalendarScreen() {
    val session = koinInject<SessionManager>()
    val backStack = LocalBackStack.current
    val snackbar = LocalSnackbarHostState.current
    val refreshFailed = stringResource(Res.string.refresh_failed)
    val calendars = koinInject<CampusCalendarRepository>()
    var accountResolved by remember { mutableStateOf(false) }
    val account by produceState<LocalAccount?>(null, session) {
        session.localAccount.collect {
            value = it
            accountResolved = true
        }
    }
    var selectedSemester by rememberSaveable { mutableStateOf(Semester.now().toString()) }
    var refresh by remember { mutableIntStateOf(0) }
    val semester = Semester.parse(selectedSemester)
    var updatingCachedAt by remember(semester, account) { mutableStateOf<Long?>(null) }
    var schoolRefreshing by remember(semester, account) { mutableStateOf(false) }
    var readLocal by remember(semester, account) { mutableStateOf(false) }
    var handledRefresh by remember(semester, account) { mutableIntStateOf(refresh) }
    val calendar by key(semester, account) {
        produceState<Result<ClosedRange<LocalDate>>?>(null, refresh) {
            val owner = account ?: return@produceState
            val manual = handledRefresh != refresh
            handledRefresh = refresh
            if (value?.isSuccess != true) {
                calendars.readSaved(owner, semester)?.let { value = Result.success(it) }
            }
            schoolRefreshing = manual
            val result = try {
                runSuspendCatching {
                    withContext(academicAction(manual)) {
                        calendars.get(semester, owner, refresh = manual) { updatingCachedAt = it }
                    }
                }
            } finally {
                updatingCachedAt = null
                readLocal = true
                schoolRefreshing = false
            }
            if (result.isSuccess || value?.isSuccess != true) value = result
            if (manual && result.isFailure) snackbar.showSnackbar(refreshFailed)
        }
    }
    // NavDisplay 在滑入结束后才恢复页面。只等首次进入，返回手势和切后台时保留网格。
    var entered by rememberSaveable { mutableStateOf(false) }
    if (!entered) LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { entered = true }
    val dates = calendar?.getOrNull()
    val today = currentLocalDate()
    var selectedDay by rememberSaveable(semester, account, today) { mutableStateOf<String?>(null) }
    val selection = selectedDay?.let { LocalDate.parse(it) }?.takeIf { dates != null && it in dates }
    var showToday by remember(semester, dates) { mutableStateOf(semester != Semester.now()) }
    var jumpToToday by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val layout = LocalDensity.current.calendarLayout(maxWidth, maxHeight)
        val inlineSemester = layout.short && maxWidth >= 380.dp * scale
        val compactActions = maxWidth < 280.dp * scale || (inlineSemester && maxWidth < 480.dp * scale)
        val title = if (maxWidth < 400.dp * scale || inlineSemester) {
            Res.string.calendar_short_title
        } else Res.string.campus_calendar
        AcademicQueryScaffold(title = stringResource(title), filters = {
            key(semester, account) { CachedAcademicTimestamp(updatingCachedAt, updating = updatingCachedAt != null) }
        }, actions = {
            if (inlineSemester) {
                AcademicSemesterChip(semester, manageCalendars = true) { selectedSemester = it.toString() }
            }
            if (showToday || selection != null) {
                val onToday = {
                    selectedDay = null
                    selectedSemester = Semester.now().toString()
                    jumpToToday = true
                }
                val todayLabel = stringResource(Res.string.notice_filter_today)
                if (compactActions) {
                    IconButton(onClick = onToday) { Icon(Icons.Rounded.Today, todayLabel) }
                } else {
                    TextButton(onClick = onToday) { Text(todayLabel) }
                }
            }
            AcademicRefreshAction { refresh++ }
        }, scrollBehindNavigationBar = dates != null, topBarShadowElevation = 0.dp) { bottomInset ->
            Column(Modifier.fillMaxSize()) {
                CampusCalendarHeader(semester, dates, layout, inlineSemester, today, selection) { selectedSemester = it.toString() }
                Box(
                    Modifier.align(Alignment.CenterHorizontally).widthIn(max = CalendarMaxWidth)
                        .fillMaxWidth().weight(1f),
                ) {
                    when {
                        !entered -> Unit
                        dates != null -> CampusCalendarGrid(
                            dates, layout, bottomInset, refresh, schoolRefreshing, jumpToToday,
                            today = today,
                            selection = selection,
                            onDaySelected = { date ->
                                selectedDay = if (date == selection || date == today) null else date.toString()
                            },
                            onTodayVisibilityChanged = { visible -> showToday = !visible },
                            onJumped = { jumpToToday = false },
                            onRefresh = { refresh++ },
                        )

                        !accountResolved || account != null && !readLocal -> LoadingContent()
                        account == null || calendar?.exceptionOrNull() is SessionExpiredException ->
                            NotLoggedInContent(onLogin = { backStack.add(LoginRoute) })
                        calendar == null -> LoadingContent()
                        else -> EmptyContent(message = stringResource(Res.string.academic_calendar_unavailable))
                    }
                }
            }
        }
    }
}

internal data class CalendarLayout(
    val inset: Dp,
    val weekWidth: Dp,
    val daySize: TextUnit,
    val rowHeight: Dp,
    val short: Boolean,
    val compactLabels: Boolean,
)

private val CalendarMaxWidth = 860.dp

internal fun Density.calendarLayout(width: Dp, height: Dp): CalendarLayout {
    val scale = fontScale.coerceAtLeast(1f)
    val inset = width.scaleBetween(340.dp, 660.dp, 8.dp, 24.dp)
    val weekWidth = width.scaleBetween(340.dp, 440.dp, 44.dp, 54.dp) * scale.coerceAtMost(1.45f)
    val cellWidth = (minOf(width, CalendarMaxWidth) - inset * 2 - weekWidth) / 7
    // 周行高按字号调整，避免宽窗口拉大纵向间距。短屏放大字体时仍保留节名的位置。
    val rowHeight = height.scaleBetween(480.dp, 560.dp, 48.dp * scale.coerceAtMost(1.35f), 48.dp * scale)
    return CalendarLayout(
        inset = inset,
        weekWidth = weekWidth,
        daySize = minOf(16.sp.toDp(), (cellWidth / 1.8f).coerceAtLeast(12.dp), rowHeight / 3).toSp(),
        rowHeight = rowHeight,
        short = height < 480.dp,
        compactLabels = width < 360.dp * scale,
    )
}

@Composable
private fun CampusCalendarHeader(
    semester: Semester,
    dates: ClosedRange<LocalDate>?,
    layout: CalendarLayout,
    inlineSemester: Boolean,
    today: LocalDate,
    selection: LocalDate?,
    onSemesterSelected: (Semester) -> Unit,
) {
    PomToolbarSurface(Modifier.zIndex(1f)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = CalendarMaxWidth).fillMaxWidth()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = layout.inset, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!inlineSemester) AcademicSemesterChip(semester, manageCalendars = true, onSelect = onSemesterSelected)
                    dates?.let {
                        Text(
                            if (selection == null) stringResource(Res.string.date_range, it.start, it.endInclusive)
                            else selectedDateLabel(today, selection),
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 12.sp),
                            color = if (selection == null) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary,
                            fontWeight = if (selection == null) FontWeight.Medium else FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                if (dates != null) {
                    CalendarWeekHeader(layout)
                }
            }
        }
    }
}

@Composable
private fun selectedDateLabel(today: LocalDate, date: LocalDate): String {
    val month = stringArrayResource(Res.array.months_abbr)[date.month.ordinal]
    val label = stringResource(Res.string.calendar_date_label, month, date.day)
    val distance = when (val days = today.daysUntil(date)) {
        -1 -> stringResource(Res.string.notice_filter_yesterday)
        0 -> stringResource(Res.string.notice_filter_today)
        1 -> stringResource(Res.string.calendar_tomorrow)
        in Int.MIN_VALUE..-2 -> stringResource(Res.string.calendar_days_ago, -days)
        else -> stringResource(Res.string.calendar_days_until, days)
    }
    return "$label · $distance"
}

@Composable
private fun CampusCalendarGrid(
    dates: ClosedRange<LocalDate>,
    layout: CalendarLayout,
    bottomInset: Dp,
    refresh: Int,
    schoolRefreshing: Boolean,
    jumpToToday: Boolean,
    today: LocalDate,
    selection: LocalDate?,
    onDaySelected: (LocalDate) -> Unit,
    onTodayVisibilityChanged: (Boolean) -> Unit,
    onJumped: () -> Unit,
    onRefresh: () -> Unit,
) {
    val startMonth = dates.start.toCalendarMonth()
    val endMonth = dates.endInclusive.toCalendarMonth()
    val holidays = rememberNationalHolidays(startMonth, endMonth, refresh)
    val marks = remember(holidays.years) { holidayMarkers(holidays.years.values) }
    val months = remember(dates, marks) { calendarWeeks(dates, marks).groupBy { it.month } }
    val missingYears = (startMonth.year..endMonth.year).filterNot(holidays.years::containsKey)
    val thisMonday = today.coerceIn(dates.start, dates.endInclusive).monday()
    // 每月标题占一个列表项，定位时给吸顶标题留出上一行的空间。
    val target = remember(months, thisMonday) {
        var index = 0
        for (weeks in months.values) {
            val position = weeks.indexOfFirst { it.monday == thisMonday }
            if (position >= 0) return@remember index + position
            index += weeks.size + 1
        }
        0
    }
    val state = key(dates.start, dates.endInclusive) { rememberLazyListState(initialFirstVisibleItemIndex = target) }
    val bottomInsetPx = with(LocalDensity.current) { bottomInset.roundToPx() }
    LaunchedEffect(state, target, today, bottomInsetPx) {
        if (today !in dates) return@LaunchedEffect
        snapshotFlow {
            val info = state.layoutInfo
            val items = info.visibleItemsInfo
            val header = items.firstOrNull { it.contentType == "month" && it.offset <= 0 }
            val top = header?.let { it.offset + it.size } ?: info.viewportStartOffset
            // target 是本周之前的列表项，排除被吸顶月份标题或底部系统栏遮住的日期。
            val week = items.firstOrNull { it.index == target + 1 }
            week != null && week.offset + week.size / 2 in top until (info.viewportEndOffset - bottomInsetPx)
        }.collect { onTodayVisibilityChanged(it) }
    }
    LaunchedEffect(jumpToToday, state, target) {
        if (jumpToToday) {
            state.animateScrollToItem(target)
            onJumped()
        }
    }
    PomPullToRefreshBox(schoolRefreshing || holidays.refreshing, onRefresh) {
        CalendarWeekList(state, months, missingYears, layout, bottomInset, today, selection, onDaySelected)
    }
}

@Composable
internal fun CalendarWeekList(
    state: LazyListState,
    months: Map<YearMonth, List<CalendarWeekRow>>,
    missingYears: List<Int>,
    layout: CalendarLayout,
    bottomInset: Dp,
    today: LocalDate,
    selection: LocalDate?,
    onDaySelected: (LocalDate) -> Unit,
) {
    AnimatedLazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = layout.inset, end = layout.inset, bottom = 16.dp + bottomInset),
    ) {
        for ((month, weeks) in months) {
            stickyHeader(key = month.toString(), contentType = "month") {
                CalendarMonthTitle(month, layout.short, weeks)
            }
            items(weeks, key = { it.number }, contentType = { "week" }) { week ->
                CalendarWeek(week, layout, today, selection, onDaySelected)
            }
        }
        if (missingYears.isNotEmpty()) {
            item(key = "missing", contentType = "message") {
                Text(
                    stringResource(Res.string.holiday_data_unavailable, missingYears.joinToString(", ")),
                    Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

internal data class CalendarWeekRow(
    val number: Int,
    val monday: LocalDate,
    val month: YearMonth,
    val dates: List<LocalDate?>,
    val holidays: List<NationalHoliday?>,
    val spans: List<IntRange>,
)

internal fun calendarWeeks(
    range: ClosedRange<LocalDate>,
    marks: Map<LocalDate, NationalHoliday>,
): List<CalendarWeekRow> {
    val first = range.start.monday()
    return List(first.daysUntil(range.endInclusive) / 7 + 1) { index ->
        val monday = first.plusDays(index * 7)
        val dates = List(7) { monday.plusDays(it).takeIf { date -> date in range } }
        val holidays = dates.map { it?.let(marks::get) }
        val spans = buildList {
            var start = 0
            while (start < 7) {
                val event = holidays[start]
                var end = start
                while (end < 6 && holidays[end + 1]?.name == event?.name &&
                    holidays[end + 1]?.isOffDay == event?.isOffDay
                ) end++
                add(start..end)
                start = end + 1
            }
        }
        CalendarWeekRow(
            checkNotNull(range.teachingWeek(monday)), monday, minOf(monday.plusDays(6), range.endInclusive).toCalendarMonth(),
            dates, holidays, spans,
        )
    }
}

@Composable
private fun CalendarWeek(
    week: CalendarWeekRow,
    layout: CalendarLayout,
    today: LocalDate,
    selection: LocalDate?,
    onDaySelected: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val current = today in week.dates
    val hasEvents = week.holidays.any { it != null }
    // 每周固定预留色带的空间，选中日期时不改变色带位置。
    val markerHeight = layout.rowHeight * 0.4f
    val overhang = layout.rowHeight * 0.21f
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = overhang + 2.dp).height(layout.rowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(layout.weekWidth), contentAlignment = Alignment.Center) {
            Text(
                stringResource(Res.string.calendar_week, week.number),
                modifier = if (current) {
                    Modifier.background(colors.primary, MaterialTheme.shapes.small)
                        .padding(horizontal = 5.dp, vertical = 3.dp)
                } else Modifier,
                color = if (current) colors.onPrimary else colors.onSurfaceVariant.copy(alpha = 0.78f),
                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                fontSize = layout.daySize * 0.7f,
                lineHeight = 1.3.em,
                maxLines = 1,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxSize()) {
                for ((index, date) in week.dates.withIndex()) {
                    val cell = Modifier.weight(1f).fillMaxHeight()
                    if (date == null) {
                        Spacer(cell)
                    } else {
                        CalendarDay(
                            date, week.holidays[index], date == today, date.month != week.month.month,
                            layout, date == selection, onDaySelected, cell,
                        )
                    }
                }
            }
            if (hasEvents) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(markerHeight)
                        .offset(y = overhang)
                ) {
                    for (span in week.spans) {
                        val event = week.holidays[span.first]
                        val count = span.last - span.first + 1
                        val segment = Modifier.weight(count.toFloat())
                        if (event == null) {
                            Spacer(segment)
                        } else {
                            val off = event.isOffDay
                            val marker = stringResource(if (off) Res.string.holiday_marker else Res.string.makeup_workday_marker)
                            val name = holidayName(event.name)
                            val label = when {
                                !off -> marker
                                count == 1 && LocalAppLanguage.current == AppLanguage.English -> marker
                                count == 1 -> name
                                else -> "$name · $marker"
                            }
                            Box(
                                segment.fillMaxHeight().padding(horizontal = 2.dp)
                                    .background(if (off) colors.primaryContainer else colors.tertiaryContainer, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    maxLines = 1,
                                    color = if (off) colors.onPrimaryContainer else colors.onTertiaryContainer,
                                    style = MaterialTheme.typography.labelMedium,
                                    lineHeight = 1.2.em,
                                    autoSize = CalendarTextSize,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDay(
    date: LocalDate,
    holiday: NationalHoliday?,
    isToday: Boolean,
    previous: Boolean,
    layout: CalendarLayout,
    selected: Boolean,
    onDaySelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val circle = if (!isToday && !selected) Modifier else Modifier.drawBehind {
        val radius = minOf(size.minDimension * 0.48f, layout.rowHeight.toPx() * 0.28f)
        if (isToday) drawCircle(colors.primary, radius)
        else drawCircle(colors.primary, radius - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
    }
    Box(
        modifier.selectable(
            selected = selected,
            interactionSource = null,
            indication = null,
            onClick = { onDaySelected(date) },
        ).then(circle),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            date.day.toString(),
            maxLines = 1,
            fontSize = layout.daySize.value.coerceAtMost(14f).sp,
            lineHeight = 1.2.em,
            color = when {
                isToday -> colors.onPrimary
                selected -> colors.primary
                previous || (date.dayOfWeek.isWeekend && holiday?.isOffDay != false) ->
                    colors.onSurfaceVariant.copy(alpha = 0.78f)
                else -> colors.onSurface
            },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
        )
        if (previous && date.dayOfWeek == DayOfWeek.MONDAY) {
            Text(
                stringArrayResource(Res.array.months_abbr)[date.month.ordinal],
                Modifier.align(Alignment.TopCenter),
                fontSize = layout.daySize * 0.58f,
                lineHeight = 1.em,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun holidayName(name: String): String {
    val resource = when (name) {
        "元旦" -> Res.string.calendar_new_year
        "春节" -> Res.string.calendar_spring
        "清明节" -> Res.string.calendar_qingming
        "劳动节" -> Res.string.calendar_labour
        "端午节" -> Res.string.calendar_dragon_boat
        "中秋节" -> Res.string.calendar_mid_autumn
        "国庆节" -> Res.string.calendar_national_day
        else -> return name
    }
    return stringResource(resource)
}

private data class HolidayCalendarState(
    val years: Map<Int, NationalHolidayYear>,
    val refreshing: Boolean
)

@Composable
private fun rememberNationalHolidays(
    start: YearMonth,
    end: YearMonth,
    refresh: Int
): HolidayCalendarState {
    val repository = koinInject<NationalHolidayRepository>()
    val demoMode = koinInject<DemoModeRepository>()
    val demoEnabled by demoMode.enabled.collectAsState()
    val years = holidayScheduleYears(start, end)
    val bundled = remember(years) {
        years.mapNotNull { year -> bundledNationalHoliday(year)?.let { year to it } }.toMap()
    }
    var handledRefresh by remember(years, demoEnabled) { mutableIntStateOf(refresh) }
    val state by produceState(HolidayCalendarState(bundled, false), years, refresh, demoEnabled) {
        val manual = handledRefresh != refresh
        handledRefresh = refresh
        try {
            value = HolidayCalendarState(bundled + value.years.filterKeys { it in years }, manual)
            val cached = withContext(Dispatchers.Default) {
                years.mapNotNull { year -> repository.cached(year)?.let { year to it } }.toMap()
            }
            value = value.copy(years = value.years + cached)
            if (demoEnabled == false) {
                val updated = years.map { year ->
                    async(Dispatchers.Default) { repository.refresh(year)?.let { year to it } }
                }.awaitAll()
                value = value.copy(years = value.years + updated.filterNotNull().toMap())
            }
        } finally {
            value = value.copy(refreshing = false)
        }
    }
    return state
}

private val CalendarTextSize = TextAutoSize.StepBased(minFontSize = 5.sp, maxFontSize = 13.sp)

private val CalendarHeaderSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 14.sp)

@Composable
private fun CalendarWeekHeader(layout: CalendarLayout) {
    val weekdays = stringArrayResource(Res.array.days_of_week_abbr)
    val abbreviate = LocalAppLanguage.current == AppLanguage.English && layout.compactLabels
    Row(Modifier.fillMaxWidth().padding(horizontal = layout.inset, vertical = if (layout.short) 4.dp else 10.dp)) {
        Box(Modifier.width(layout.weekWidth), contentAlignment = Alignment.Center) {
            Text(
                stringResource(Res.string.week),
                maxLines = 1,
                autoSize = CalendarHeaderSize,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        for (day in daysOfWeek(DayOfWeek.MONDAY)) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    if (abbreviate) weekdays[day.ordinal].take(2) else weekdays[day.ordinal],
                    modifier = Modifier.padding(horizontal = 2.dp),
                    maxLines = 1,
                    autoSize = CalendarHeaderSize,
                    color = if (day.isWeekend) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                    else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun CalendarMonthTitle(date: YearMonth, short: Boolean, weeks: List<CalendarWeekRow>) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(vertical = if (short) 3.dp else 5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.calendar_month, date.year, stringArrayResource(Res.array.months_abbr)[date.month.ordinal]),
            style = MaterialTheme.typography.titleMedium,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f))
        // 单日英文节名放在月标题旁，避免将长名称压进一个日期格。
        if (LocalAppLanguage.current == AppLanguage.English) {
            val names = remember(weeks) {
                weeks.flatMap { week ->
                    week.spans.filter { it.first == it.last }
                        .mapNotNull { week.holidays[it.first]?.takeIf { day -> day.isOffDay }?.name }
                }.distinct()
            }
            if (names.isNotEmpty()) {
                Text(
                    names.map { holidayName(it) }.joinToString(", "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.widthIn(max = 145.dp),
                )
            }
        }
    }
}

private val DayOfWeek.isWeekend get() = this == DayOfWeek.SATURDAY || this == DayOfWeek.SUNDAY

private fun LocalDate.toCalendarMonth() = YearMonth(year, month)

private fun LocalDate.monday() = minus(DatePeriod(days = dayOfWeek.ordinal))

internal fun holidayScheduleYears(start: YearMonth, end: YearMonth): IntRange =
    start.year..(end.year + if (end.month == Month.DECEMBER) 1 else 0)

internal fun ClosedRange<LocalDate>.teachingWeek(monday: LocalDate): Int? {
    if (monday < start.monday() || monday > endInclusive) return null
    return start.firstTeachingMonday().daysUntil(monday) / 7 + 1
}
