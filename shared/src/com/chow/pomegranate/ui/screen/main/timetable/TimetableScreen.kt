package com.chow.pomegranate.ui.screen.main.timetable

import androidx.compose.material.icons.twotone.CalendarMonth
import com.chow.pomegranate.ui.screen.main.LocalSideNavigation
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.twotone.EventSeat
import androidx.compose.material3.*
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.auto_generate_selection_timetable
import com.chow.pomegranate.personal_timetable_invalid_response
import com.chow.pomegranate.service.academic.affairs.internal.parser.TimetableFormatException
import com.chow.pomegranate.back_to_current_week
import com.chow.pomegranate.back_to_today
import com.chow.pomegranate.classroom
import com.chow.pomegranate.LocalOpenToday
import com.chow.pomegranate.LocalTodayNavigation
import com.chow.pomegranate.today_window
import com.chow.pomegranate.export_timetable_image
import com.chow.pomegranate.instructor
import com.chow.pomegranate.next_day
import com.chow.pomegranate.next_week
import com.chow.pomegranate.no_courses_today
import com.chow.pomegranate.no_offline_timetables
import com.chow.pomegranate.notice_filter_this_week
import com.chow.pomegranate.notice_filter_today
import com.chow.pomegranate.days_of_week_abbr
import com.chow.pomegranate.months_abbr
import com.chow.pomegranate.outside_week
import com.chow.pomegranate.previous_day
import com.chow.pomegranate.previous_week
import com.chow.pomegranate.refresh
import com.chow.pomegranate.refresh_timetable
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.retry
import com.chow.pomegranate.select_date
import com.chow.pomegranate.select_week
import com.chow.pomegranate.selection_generated
import com.chow.pomegranate.selection_timetable_refresh_hint
import com.chow.pomegranate.switch_semester
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.timetable_show_exams
import com.chow.pomegranate.ui.screen.exam.ExamDetailRoute
import com.chow.pomegranate.ui.screen.exam.examTimeNow
import com.chow.pomegranate.utils.timeFormat
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.show_audit_badge
import com.chow.pomegranate.show_courses_outside_week
import com.chow.pomegranate.show_selection_badge
import com.chow.pomegranate.timetable
import com.chow.pomegranate.timetable_card_style
import com.chow.pomegranate.timetable_day_view
import com.chow.pomegranate.timetable_notes
import com.chow.pomegranate.timetable_options
import com.chow.pomegranate.timetable_period_number
import com.chow.pomegranate.timetable_week_view
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.theme.ExamColors
import com.chow.pomegranate.ui.screen.campusmap.campusInLocation
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.main.modules.Module
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.week_number
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.datetime.*
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object TimetableRoute : NavKey

/** 手机和桌面共用课表；保存视图模式，浏览日期只保留在当前会话。 */
@Composable
fun TimetableScreen(
    toolbarExpanded: Boolean, onToolbarExpandedChange: (Boolean) -> Unit,
    viewModel: TimetableViewModel = koinViewModel()
) {
    val visibleBadges by viewModel.visibleBadges.collectAsState()
    CompositionLocalProvider(LocalVisibleCourseBadges provides visibleBadges) {
        TimetableContent(toolbarExpanded, onToolbarExpandedChange, viewModel)
    }
}

@Composable
private fun TimetableContent(
    toolbarExpanded: Boolean,
    onToolbarExpandedChange: (Boolean) -> Unit,
    viewModel: TimetableViewModel,
) {
    val backStack = LocalBackStack.current
    AcademicRefreshFeedback(viewModel.refreshFailures)
    val refreshing by viewModel.isRefreshing.collectAsState()
    val cachedAtMillis by viewModel.cachedAtMillis.collectAsState()
    val updating by viewModel.isUpdating.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val week by viewModel.week.collectAsState()
    val semester by viewModel.semester.collectAsState()
    val historical = semester != Semester.now()
    val day by viewModel.selectedDay.collectAsState()
    val campus by viewModel.campus.collectAsState()
    val currentWeek by viewModel.currentWeek.collectAsState()
    val showOtherWeeks by viewModel.showOtherWeeks.collectAsState()
    val showExams by viewModel.showExams.collectAsState()
    val examAnchor by viewModel.examAnchor.collectAsState()
    val autoGenerateTimetable by viewModel.autoGenerateTimetable.collectAsState()
    var showSelectionHint by remember(autoGenerateTimetable != null) { mutableStateOf(false) }
    if (showSelectionHint && autoGenerateTimetable == true) {
        val snackbar = LocalSnackbarHostState.current
        val message = stringResource(
            Res.string.selection_timetable_refresh_hint,
            stringResource(Module.CourseSelection.label),
            stringResource(Res.string.refresh),
        )
        LaunchedEffect(snackbar, message) {
            snackbar.showSnackbar(message)
            showSelectionHint = false
        }
    }
    val visibleBadges = LocalVisibleCourseBadges.current
    val savedDayView by viewModel.dayView.collectAsState()
    val weekCardStyle by viewModel.weekCardStyle.collectAsState()
    val dayCardStyle by viewModel.dayCardStyle.collectAsState()
    val customizations by viewModel.customizations.collectAsState()
    val today = rememberCurrentDate()
    LaunchedEffect(today) { viewModel.updateDate(today) }
    var viewingSelectedDay by rememberSaveable { mutableStateOf(false) }
    val todayRequest = LocalTodayNavigation.current
    LaunchedEffect(todayRequest?.pending) {
        if (todayRequest?.pending == true) {
            viewModel.updateDate(today)
            if (historical) viewModel.selectSemester(Semester.now())
            viewModel.returnToToday()
            viewingSelectedDay = false
            todayRequest.pending = false
        }
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val useDayView = viewingSelectedDay || (savedDayView ?: (density.fontScale > 1.5f))
    val cardStyle = if (useDayView) {
        dayCardStyle ?: TimetableCardStyle.Neutral
    } else {
        weekCardStyle ?: TimetableCardStyle.Classic
    }
    val success = state as? TimetableUiState.Success
    val exams = if (showExams) success?.exams.orEmpty() else emptyList()
    val examTime = if (exams.isNotEmpty()) examTimeNow() else null
    val timetableOwner = success?.timetable?.ownerKey()
    fun openExam(exam: CourseExam) {
        if (backStack.lastOrNull() is TimetableCourseRoute) backStack.removeLastOrNull()
        backStack.add(ExamDetailRoute(exam, fromTimetable = true))
    }
    // 历史学期没有校历时仅展示实际日期，不借用本学期的周次。
    val examsByWeek = remember(exams, today, currentWeek, historical, examAnchor) {
        exams.groupBy { exam ->
            val date = exam.startTime.date
            if (historical) examAnchor?.elapsedWeek(date)
            else dayIndexForDate(date, currentWeek, today).let { if (it < 0) null else it / 7 }
        }
    }
    // Use the resolved week for the first visible page when a timetable loads.
    val weekPager = remember(timetableOwner) {
        PagerState(currentPage = success?.week ?: week) { TIMETABLE_MAX_WEEK }
    }
    val dayPager = remember(timetableOwner) {
        val initialDay = (success?.week ?: week) * 7 + (success?.day ?: day)
        PagerState(currentPage = initialDay) { TIMETABLE_MAX_WEEK * 7 }
    }
    val pager = if (useDayView) dayPager else weekPager
    val displayedWeek = if (useDayView) pager.currentPage / 7 else pager.currentPage
    val displayedDay = if (useDayView) pager.currentPage % 7 else day
    val timetableCourses = success?.timetable?.courses.orEmpty()
    val colors = MaterialTheme.colorScheme
    val courseColors = remember(cardStyle, timetableCourses, colors, exams) {
        cardStyle.courseColors(timetableCourses, colors, exams)
    }
    var showCardStyleDialog by rememberSaveable { mutableStateOf(false) }
    var previousMode by remember { mutableStateOf<Boolean?>(null) }
    var navigationTarget by remember { mutableStateOf<Int?>(null) }

    fun dateAt(index: Int) = timetableDateForDay(index, currentWeek, today)
    fun selectDate(date: LocalDate) {
        val index =
            dayIndexForDate(date, currentWeek, today).coerceIn(0, TIMETABLE_MAX_WEEK * 7 - 1)
        viewModel.selectDate(dateAt(index))
        viewModel.setWeek(index / 7)
    }

    fun selectWeek(target: Int) {
        val selectedWeek = target.coerceIn(0, TIMETABLE_MAX_WEEK - 1)
        selectDate(weekDates(selectedWeek, today, currentWeek)[displayedDay])
    }
    ResultEffect<PersonalTimetableSemesterSelected> { result ->
        if (backStack.lastOrNull() is TimetableCourseRoute) backStack.removeLastOrNull()
        viewModel.selectSemester(result.semester)
    }
    ResultEffect<PersonalTimetableSemesterDeleted> { viewModel.onOfflineTimetableDeleted(it.semester) }
    ResultEffect<TimetableWeekSelection> { selectWeek(it.week) }
    ResultEffect<TimetableDateSelection> { selectDate(it.date) }

    LaunchedEffect(pager, week, day, useDayView, currentWeek, today, success != null) {
        if (success == null) return@LaunchedEffect
        val targetWeek = viewModel.week.value
        val target = if (useDayView) targetWeek * 7 + viewModel.selectedDay.value else targetWeek
        navigationTarget = target
        try {
            if (previousMode != useDayView) pager.scrollToPage(target)
            else if (pager.currentPage != target) pager.animateScrollToPage(target)
            previousMode = useDayView
        } finally {
            navigationTarget = null
        }
    }
    LaunchedEffect(pager, useDayView, currentWeek, today, success != null) {
        if (success == null) return@LaunchedEffect
        snapshotFlow { pager.settledPage }.drop(1).distinctUntilChanged().collect { page ->
            if (navigationTarget != null && page != navigationTarget) return@collect
            val settledWeek = if (useDayView) page / 7 else page
            if (useDayView) viewModel.selectDate(dateAt(page))
            if (settledWeek != viewModel.week.value) viewModel.setWeek(settledWeek)
            val detail = backStack.lastOrNull() as? TimetableCourseRoute
            if (detail != null && detail.week != settledWeek) backStack[backStack.lastIndex] =
                detail.copy(week = settledWeek)
        }
    }
    fun open(display: TimetableDisplay, courses: List<TimetableCourse>, row: Int, column: Int, page: Int) {
        val timetable = success?.timetable ?: return
        val route = timetableCourseRoute(timetable, courses, page, row, column, display.sources)
        val previous = backStack.lastOrNull() as? TimetableCourseRoute
        if (previous != null) {
            backStack.removeLastOrNull()
            if (previous.lessons.map { it.key } == route.lessons.map { it.key }) return
        }
        backStack.add(route)
    }

    fun pickDate() {
        backStack.add(
            TimetableDateRoute(
                weekDates(displayedWeek, today, currentWeek)[displayedDay].utcMillis(),
                weekDates(0, today, currentWeek).first().utcMillis(),
                weekDates(TIMETABLE_MAX_WEEK - 1, today, currentWeek).last().utcMillis()
            )
        )
    }
    if (showCardStyleDialog) {
        TimetableCardStyleDialog(
            dayView = useDayView,
            selected = cardStyle,
            onSelect = {
                viewModel.setCardStyle(useDayView, it)
                showCardStyleDialog = false
            },
            onDismiss = { showCardStyleDialog = false },
        )
    }
    var headerHeight by remember { mutableIntStateOf(0) }
    var timestampHeightPx by remember { mutableIntStateOf(0) }
    val systemBars = WindowInsets.systemBars
    Scaffold(topBar = {
        TimetableHeader(
            displayedWeek.takeIf { success != null },
            success?.takeUnless { it.examOnly }?.timetable,
            useDayView,
            showOtherWeeks,
            showExams,
            autoGenerateTimetable,
            timestamp = {
                val unplaced = examsByWeek.filterKeys { it == null || it !in 0 until TIMETABLE_MAX_WEEK }
                    .values.flatten()
                ExamStrip(unplaced, examTime, ::openExam)
                Box(Modifier.onSizeChanged { timestampHeightPx = it.height }) {
                    key(semester) {
                        CachedAcademicTimestamp(
                            cachedAtMillis, updating = updating, manualRefresh = refreshing,
                            consumeTimestamp = viewModel::consumeTimestamp,
                        )
                    }
                }
            },
            canGoPrevious = success != null && pager.currentPage > 0,
            canGoNext = success != null && pager.currentPage < pager.pageCount - 1,
            onPrevious = {
                if (useDayView) selectDate(dateAt(dayPager.currentPage - 1)) else selectWeek(
                    displayedWeek - 1
                )
            },
            onNext = {
                if (useDayView) selectDate(dateAt(dayPager.currentPage + 1)) else selectWeek(
                    displayedWeek + 1
                )
            },
            archivedSemester = semester.takeIf { historical },
            showReturn = success != null && !historical && if (useDayView) dateAt(dayPager.currentPage) != today else displayedWeek != currentWeek,
            onPickSemester = { backStack.add(PersonalTimetableSemestersRoute(semester)) },
            onReturnToday = viewModel::returnToToday,
            onDayView = {
                viewModel.setDayView(it)
                viewingSelectedDay = false
            },
            onPickWeek = { backStack.add(TimetableWeekRoute(displayedWeek)) },
            onShowOtherWeeks = viewModel::setShowOtherWeeks,
            onShowExams = viewModel::setShowExams,
            onAutoGenerateTimetable = { enabled ->
                showSelectionHint = enabled
                viewModel.setAutoGenerateTimetable(enabled)
            },
            modifier = Modifier.onSizeChanged { headerHeight = it.height },
            onBadgeVisibilityChange = viewModel::setBadgeVisible,
            onExport = {
                success?.let {
                    backStack.add(
                        TimetableImageRoute(
                            it.timetable.copy(userId = "", note = null), campus,
                            customizations.mapValues { (_, value) -> value.copy(note = "") },
                            weekCardStyle ?: TimetableCardStyle.Classic, visibleBadges,
                            displayedWeek,
                            topInset = headerHeight.coerceAtLeast(systemBars.getTop(density)),
                            bottomInset = systemBars.getBottom(density),
                        )
                    )
                }
            },
            onPickCardStyle = { showCardStyleDialog = true },
            onNotes = { success?.let { backStack.add(TimetableNotesRoute(it.timetable.note.orEmpty())) } },
            onRefresh = viewModel::refresh
        )
    }) { padding ->
        val horizontal = PaddingValues(
            start = padding.calculateStartPadding(layoutDirection),
            end = padding.calculateEndPadding(layoutDirection)
        )
        val contentModifier =
            Modifier.fillMaxSize().padding(horizontal).padding(top = padding.calculateTopPadding())
        val canRefresh = state is TimetableUiState.Success || state is TimetableUiState.Error ||
                state == TimetableUiState.NotSaved
        PomPullToRefreshBox(
            isRefreshing = refreshing && canRefresh,
            onRefresh = viewModel::refresh,
            contentPadding = padding,
            enabled = canRefresh,
        ) {
            when (val value = state) {
                TimetableUiState.Loading -> {
                    // 本地课表通常很快返回。只有持续加载时才在标题下方显示进度。
                    val showProgress by produceState(false) {
                        delay(500)
                        this.value = true
                    }
                    if (showProgress) LinearProgressIndicator(Modifier.padding(padding).fillMaxWidth())
                }
                TimetableUiState.NotLoggedIn -> NotLoggedInContent(
                    onLogin = { backStack.add(LoginRoute) },
                    contentPadding = padding
                )

                TimetableUiState.NotSaved -> EmptyContent(
                    contentPadding = padding,
                    message = stringResource(Res.string.no_offline_timetables),
                ) {
                    TextButton(onClick = viewModel::refresh) { Text(stringResource(Res.string.refresh_timetable)) }
                }

                is TimetableUiState.Error -> Column(
                    contentModifier,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ErrorContent(
                        value.throwable,
                        Modifier.weight(1f),
                        message = if (value.throwable is TimetableFormatException) {
                            stringResource(Res.string.personal_timetable_invalid_response)
                        } else null,
                    )
                    TextButton(onClick = viewModel::refresh) { Text(stringResource(Res.string.retry)) }
                }

                is TimetableUiState.Success -> BoxWithConstraints(contentModifier) {
                    val sidePadding = maxWidth.timetableSpacing(8.dp, 16.dp)
                    val toolbarSpace = if (LocalSideNavigation.current != null) 16.dp else with(FloatingToolbarDefaults) { ContainerSize + ScreenOffset }
                    val bottom = padding.calculateBottomPadding() + maxWidth.timetableSpacing(toolbarSpace, 16.dp)
                    if (useDayView) Column(Modifier.fillMaxSize()) {
                        TimetableDayDates(
                            dayPager.currentPage,
                            currentWeek,
                            today,
                            Modifier.padding(horizontal = sidePadding),
                            onPickDate = if (historical) null else ::pickDate,
                            onSelect = { selectDate(dateAt(it)) })
                        HorizontalPager(
                            dayPager,
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) { page ->
                            val pageWeek = page / 7
                            val pageDay = page % 7
                            val display = remember(
                                value.timetable,
                                pageWeek,
                                showOtherWeeks, customizations,
                            ) { TimetableDisplay.of(value.timetable.courses, pageWeek, showOtherWeeks, customizations) }
                            val courses = remember(display, pageDay, pageWeek) {
                                display.courses.values.flatMap { it[DayOfWeek.entries[pageDay]].orEmpty() }
                                    .distinct()
                                    .sortedWith(compareBy<TimetableCourse> { !it.isInWeek(pageWeek) }.thenBy {
                                        it.sections.minOrNull() ?: 0
                                    })
                            }
                            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                                TimetableDay(
                                    courses,
                                    examsByWeek[pageWeek].orEmpty().filter { it.startTime.dayOfWeek.ordinal == pageDay },
                                    ::openExam,
                                    examTime,
                                    value.timetable,
                                    remember(display, customizations) { display.displayCustomizations(customizations) },
                                    courseColors,
                                    pageWeek,
                                    campus,
                                    bottom,
                                    toolbarExpanded,
                                    onToolbarExpandedChange
                                ) {
                                    open(
                                        display, listOf(it),
                                        ((it.sections.minOrNull() ?: 1) - 1) / 2,
                                        pageDay,
                                        pageWeek
                                    )
                                }
                            }
                        }
                    } else HorizontalPager(
                        weekPager,
                        Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.Top
                    ) { page ->
                        val display = remember(
                            value.timetable,
                            page,
                            showOtherWeeks, customizations,
                        ) { TimetableDisplay.of(value.timetable.courses, page, showOtherWeeks, customizations) }
                        TimetableWeekPage(
                            display, value.timetable, customizations, courseColors,
                            page, campus, currentWeek, today,
                            onPickDate = if (historical) null else ::pickDate,
                            onSelect = { index ->
                                selectDate(weekDates(page, today, currentWeek)[index])
                                viewingSelectedDay = true
                            },
                            bottom = bottom,
                            timestampHeight = { with(density) { timestampHeightPx.toDp() } },
                            toolbarExpanded = toolbarExpanded,
                            onToolbarExpandedChange = onToolbarExpandedChange,
                            exams = examsByWeek[page].orEmpty(),
                            onExam = ::openExam,
                            examTime = examTime,
                            onClick = { courses, row, column -> open(display, courses, row, column, page) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimetableHeader(
    week: Int?,
    timetable: Timetable?,
    dayView: Boolean,
    showOtherWeeks: Boolean,
    showExams: Boolean,
    autoGenerateTimetable: Boolean?,
    timestamp: @Composable () -> Unit,
    canGoPrevious: Boolean,
    canGoNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    archivedSemester: Semester?,
    showReturn: Boolean,
    onPickSemester: () -> Unit,
    onReturnToday: () -> Unit,
    onDayView: (Boolean) -> Unit,
    onPickWeek: () -> Unit,
    onShowOtherWeeks: (Boolean) -> Unit,
    onShowExams: (Boolean) -> Unit,
    onAutoGenerateTimetable: (Boolean) -> Unit,
    onBadgeVisibilityChange: (CourseBadge, Boolean) -> Unit,
    modifier: Modifier,
    onExport: () -> Unit,
    onPickCardStyle: () -> Unit,
    onNotes: () -> Unit,
    onRefresh: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val width = with(density) { window.width.toDp() }
    val height = with(density) { window.height.toDp() }
    val compact = density.fontScale <= 1.3f || height < 480.dp && width >= 600.dp
    val narrow = width < 360.dp
    val compactActionSize = width.scaleBetween(340.dp, 400.dp, 32.dp, 36.dp)
    val weekLabel = if (week == null) stringResource(Res.string.timetable) else stringResource(Res.string.week_number, week)
    val generated = timetable?.courses?.firstOrNull()?.isFromSelection == true
    val semesterLabel = if (generated) {
        "${timetable.semester} · ${stringResource(Res.string.selection_generated)}"
    } else archivedSemester?.toString()
    val options: @Composable () -> Unit = {
        Box {
            IconButton(
                onClick = { menu = true },
                modifier = if (compact) Modifier.size(compactActionSize) else Modifier
            ) {
                Icon(Icons.Rounded.MoreVert, stringResource(Res.string.timetable_options))
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.refresh_timetable)) },
                    leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                    onClick = { menu = false; onRefresh() })
                LocalOpenToday.current?.let { open ->
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.today_window)) },
                        leadingIcon = { Icon(Icons.Rounded.Today, null) },
                        onClick = { menu = false; open() },
                    )
                }
                if (showReturn) DropdownMenuItem(
                    text = {
                        Text(
                            if (dayView) stringResource(Res.string.back_to_today) else stringResource(
                                Res.string.back_to_current_week
                            )
                        )
                    },
                    leadingIcon = { Icon(Icons.Rounded.Today, null) },
                    onClick = { menu = false; onReturnToday() })
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.switch_semester)) },
                    leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null) },
                    onClick = { menu = false; onPickSemester() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.export_timetable_image)) },
                    leadingIcon = { Icon(Icons.Rounded.Image, null) },
                    enabled = !timetable?.courses.isNullOrEmpty(),
                    onClick = { menu = false; onExport() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.timetable_card_style)) },
                    leadingIcon = { Icon(Icons.Rounded.Palette, null) },
                    onClick = { menu = false; onPickCardStyle() },
                )
                TimetableCheckboxItem(
                    stringResource(Res.string.show_courses_outside_week),
                    Icons.Rounded.Visibility,
                    showOtherWeeks,
                    onShowOtherWeeks,
                )
                TimetableCheckboxItem(
                    stringResource(Res.string.timetable_show_exams),
                    Module.ExamSchedule.icon,
                    showExams,
                    onShowExams,
                )
                val visibleBadges = LocalVisibleCourseBadges.current
                TimetableCheckboxItem(
                    stringResource(Res.string.show_selection_badge),
                    Module.CourseSelection.icon,
                    CourseBadge.Selection in visibleBadges,
                ) { onBadgeVisibilityChange(CourseBadge.Selection, it) }
                TimetableCheckboxItem(
                    stringResource(Res.string.show_audit_badge),
                    Icons.TwoTone.EventSeat,
                    CourseBadge.Audit in visibleBadges,
                ) { onBadgeVisibilityChange(CourseBadge.Audit, it) }
                if (autoGenerateTimetable != null) {
                    TimetableCheckboxItem(
                        stringResource(Res.string.auto_generate_selection_timetable),
                        Icons.Rounded.EventRepeat,
                        autoGenerateTimetable,
                    ) { enabled ->
                        if (enabled) menu = false
                        onAutoGenerateTimetable(enabled)
                    }
                }
            }
        }
    }
    if (compact) {
        PomToolbarSurface(modifier) {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = if (height < 480.dp) 48.dp else 56.dp)
                        .padding(horizontal = if (narrow) 2.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 1.dp else 2.dp)
                ) {
                    val arrowSize = compactActionSize
                    IconButton(
                        onClick = onPrevious,
                        enabled = canGoPrevious,
                        modifier = Modifier.size(arrowSize)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            if (dayView) stringResource(Res.string.previous_day) else stringResource(Res.string.previous_week)
                        )
                    }
                    Row(
                        Modifier.height(48.dp).clip(MaterialTheme.shapes.small)
                            .clickable(enabled = week != null, onClick = onPickWeek)
                            .padding(horizontal = if (narrow) 2.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            weekLabel,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                        )
                        if (week != null) Icon(
                            Icons.Rounded.ExpandMore,
                            stringResource(Res.string.select_week),
                            Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = onNext,
                        enabled = canGoNext,
                        modifier = Modifier.size(arrowSize)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            if (dayView) stringResource(Res.string.next_day) else stringResource(Res.string.next_week)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    ViewModeToggle(dayView, onDayView, narrow, compact)
                    IconButton(
                        onClick = onNotes,
                        enabled = timetable != null,
                        modifier = Modifier.size(compactActionSize)
                    ) { Icon(Icons.Outlined.Info, stringResource(Res.string.timetable_notes)) }
                    options()
                }
                semesterLabel?.let { label ->
                    Text(
                        label,
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                timestamp()
            }
        }
    } else {
        PomTopAppBar(modifier = modifier, title = {
            TextButton(onClick = onPickWeek, enabled = week != null, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(
                    weekLabel,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                )
                if (week != null) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.ExpandMore, null)
                }
            }
        }, actions = {
            if (showReturn) TextButton(onClick = onReturnToday) {
                Text(
                    if (dayView) stringResource(
                        Res.string.notice_filter_today
                    ) else stringResource(Res.string.notice_filter_this_week)
                )
            }
            IconButton(onClick = onNotes, enabled = timetable != null) {
                Icon(
                    Icons.Outlined.Info,
                    stringResource(Res.string.timetable_notes)
                )
            }
            options()
        }, footer = {
            semesterLabel?.let { label ->
                Text(
                    label,
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onPrevious, enabled = canGoPrevious) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        if (dayView) stringResource(Res.string.previous_day) else stringResource(Res.string.previous_week)
                    )
                }
                IconButton(onClick = onNext, enabled = canGoNext) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        if (dayView) stringResource(Res.string.next_day) else stringResource(Res.string.next_week)
                    )
                }
                Spacer(Modifier.weight(1f))
                ViewModeToggle(dayView, onDayView, narrow, compact)
            }
            timestamp()
        })
    }
}

@Composable
private fun TimetableCheckboxItem(
    label: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        trailingIcon = { Checkbox(checked, onCheckedChange = null) },
        modifier = Modifier.semantics {
            role = Role.Checkbox
            toggleableState = ToggleableState(checked)
        },
        onClick = { onCheckedChange(!checked) },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ViewModeToggle(
    dayView: Boolean,
    onChange: (Boolean) -> Unit,
    narrow: Boolean,
    compact: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val shape = ButtonDefaults.shape
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelLarge
    val style = if (narrow) MaterialTheme.typography.labelMedium else labelStyle
    val height =
        (with(density) { labelStyle.lineHeight.toDp() } + 8.dp).coerceAtLeast(if (compact) 28.dp else 36.dp)
    val minWidth = if (compact) 40.dp else 52.dp
    val contentPadding = PaddingValues(horizontal = if (narrow) 6.dp else 8.dp)
    val progress by animateFloatAsState(
        if (dayView) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "Timetable mode",
    )

    Surface(shape = shape, color = colors.surfaceContainerHigh) {
        Layout(
            modifier = Modifier.padding(horizontal = 2.dp).selectableGroup(),
            content = {
                Spacer(Modifier.background(colors.primary, shape))
                repeat(2) { index ->
                    val value = index == 1
                    val selected = dayView == value
                    val contentColor by animateColorAsState(
                        if (selected) colors.onPrimary else colors.onSurfaceVariant,
                        MaterialTheme.motionScheme.defaultEffectsSpec(),
                        label = "Timetable mode label",
                    )
                    Box(
                        Modifier.sizeIn(minWidth = minWidth, minHeight = height).clip(shape)
                            .selectable(selected, role = Role.RadioButton, onClick = { onChange(value) })
                            .padding(contentPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        val label = if (value) Res.string.timetable_day_view else Res.string.timetable_week_view
                        Text(stringResource(label), style = style, color = { contentColor }, maxLines = 1)
                    }
                }
            },
        ) { children, constraints ->
            // 当帧按两个按钮的实际宽度放置指示器，首次显示时无需从零宽度补动画。
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val week = children[1].measure(loose)
            val day = children[2].measure(loose.copy(maxWidth = loose.maxWidth - week.width))
            val barHeight = constraints.constrainHeight(maxOf(week.height, day.height))
            val position = progress.coerceIn(0f, 1f)
            val width = week.width + ((day.width - week.width) * position).roundToInt()
            val indicator = children[0].measure(Constraints.fixed(width, barHeight))
            layout(constraints.constrainWidth(week.width + day.width), barHeight) {
                indicator.placeRelative((week.width * position).roundToInt(), 0)
                week.placeRelative(0, 0)
                day.placeRelative(week.width, 0)
            }
        }
    }
}

@Composable
private fun TimetableDayDates(
    selectedIndex: Int, currentWeek: Int, today: LocalDate, modifier: Modifier = Modifier,
    onPickDate: (() -> Unit)?, onSelect: (Int) -> Unit
) {
    val date = timetableDateForDay(selectedIndex, currentWeek, today)
    val density = LocalDensity.current
    val shortWindow =
        with(density) { LocalWindowInfo.current.containerSize.height.toDp() < 480.dp } && density.fontScale <= 1.3f
    Row(
        modifier.fillMaxWidth().padding(vertical = if (shortWindow) 2.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onPickDate != null) MonthButton(date.month.number, shortWindow, onPickDate)
        BoxWithConstraints(Modifier.weight(1f)) {
            val cellWidth =
                ((maxWidth - 24.dp) / 7).coerceAtLeast(40.dp * density.fontScale.coerceAtLeast(1f))
            val visibleCount =
                ((maxWidth.value + 4f) / (cellWidth.value + 4f)).roundToInt().coerceAtLeast(1)
            val firstVisible = (selectedIndex - visibleCount / 2).coerceIn(
                0,
                TIMETABLE_MAX_WEEK * 7 - visibleCount
            )
            val list = rememberLazyListState(initialFirstVisibleItemIndex = firstVisible)
            LaunchedEffect(firstVisible) { list.animateScrollToItem(firstVisible) }
            AnimatedLazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(
                    TIMETABLE_MAX_WEEK * 7,
                    key = { timetableDateForDay(it, currentWeek, today).toString() }) { index ->
                    Box(Modifier.width(cellWidth), contentAlignment = Alignment.Center) {
                        TimetableDateChip(
                            timetableDateForDay(index, currentWeek, today),
                            index == selectedIndex,
                            today,
                            shortWindow,
                            Modifier.width(40.dp * density.fontScale.coerceAtLeast(1f)),
                            showTodayWhenUnselected = true,
                            showDate = onPickDate != null
                        ) { onSelect(index) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekdayHeader(
    week: Int,
    currentWeek: Int,
    today: LocalDate?,
    periodGutter: Dp,
    columnSpacing: Dp,
    onPickDate: (() -> Unit)?,
    shortWindow: Boolean,
    onSelect: (Int) -> Unit
) {
    val dates = remember(week, currentWeek, today) { today?.let { weekDates(week, it, currentWeek) } }
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (shortWindow) 2.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(columnSpacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(periodGutter), contentAlignment = Alignment.Center) {
            if (dates != null && onPickDate != null) MonthButton(dates.first().month.number, shortWindow, onPickDate)
        }
        val weekdays = stringArrayResource(Res.array.days_of_week_abbr)
        weekdays.forEachIndexed { index, label ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (dates == null || today == null) {
                    Text(
                        label, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val date = dates[index]
                    TimetableDateChip(
                        date, onPickDate != null && date == today, today, shortWindow,
                        Modifier.width(40.dp), showDate = onPickDate != null
                    ) { onSelect(index) }
                }
            }
        }
    }
}

@Composable
private fun MonthButton(month: Int, compact: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = if (compact) 36.dp else 44.dp).clip(MaterialTheme.shapes.small)
            .clickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = stringResource(Res.string.select_date),
                onClick = onClick
            )
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            stringArrayResource(Res.array.months_abbr)[month - 1],
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun TimetableDateChip(
    date: LocalDate, selected: Boolean, today: LocalDate, compact: Boolean,
    modifier: Modifier = Modifier, showTodayWhenUnselected: Boolean = false, showDate: Boolean = true,
    onClick: () -> Unit
) {
    val isToday = showDate && date == today
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelMedium
    val dateStyle =
        if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    val height =
        with(LocalDensity.current) { labelStyle.lineHeight.toDp() + dateStyle.lineHeight.toDp() } + if (compact) 4.dp else 8.dp
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(height),
        shape = MaterialTheme.shapes.medium,
        color = when {
            selected && isToday -> colors.primary; selected -> colors.primaryContainer; else -> Color.Transparent
        },
        contentColor = when {
            selected && isToday -> colors.onPrimary; selected -> colors.onPrimaryContainer; else -> colors.onSurfaceVariant
        },
        border = if (isToday && !selected) BorderStroke(1.dp, colors.primary) else null
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val label =
                if (showTodayWhenUnselected && isToday && !selected) stringResource(Res.string.notice_filter_today) else stringArrayResource(
                    Res.array.days_of_week_abbr
                )[date.dayOfWeek.ordinal]
            Text(label, style = labelStyle, maxLines = 1)
            if (showDate) Text(date.day.toString(), style = dateStyle, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TimetableWeekPage(
    display: TimetableDisplay,
    timetable: Timetable,
    customizations: Map<String, TimetableCourseCustomization>,
    courseColors: Map<String, CourseCardColors>,
    week: Int,
    campus: Campus,
    currentWeek: Int = week,
    today: LocalDate? = null,
    onPickDate: (() -> Unit)? = null,
    onSelect: (Int) -> Unit = {},
    bottom: Dp = 0.dp,
    timestampHeight: () -> Dp = { 0.dp },
    toolbarExpanded: Boolean = false,
    onToolbarExpandedChange: (Boolean) -> Unit = {},
    exams: List<CourseExam> = emptyList(),
    examTime: LocalDateTime? = null,
    onExam: (CourseExam) -> Unit = {},
    onClick: ((List<TimetableCourse>, Int, Int) -> Unit)? = null,
) {
    val displayedValues = remember(display, customizations) { display.displayCustomizations(customizations) }
    val exporting = onClick == null
    val blocks = remember(display, week) { DayOfWeek.entries.map { display.layersFor(it, week) } }
    val byDay = remember(exams, campus) {
        exams.groupBy { it.startTime.dayOfWeek.ordinal }.mapValues { examBlocks(it.value, campus) }
    }
    val selection = if (exporting) emptySet() else
        (LocalBackStack.current.lastOrNull() as? TimetableCourseRoute)?.lessons.orEmpty()
            .map { it.key }.toSet()
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val owner = timetable.ownerKey()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 700.dp
        val periodGutter = maxWidth.timetableSpacing(36.dp, 44.dp) * fontScale
        val columnSpacing = maxWidth.timetableSpacing(2.dp, 4.dp)
        // 更新时间只缩小滚动视口，星期栏和课程行仍按提示收起时的高度布局。
        val pageHeight = maxHeight + timestampHeight()
        Column(Modifier.fillMaxSize().padding(horizontal = maxWidth.timetableSpacing(4.dp, 16.dp))) {
            WeekdayHeader(
                week, currentWeek, today, periodGutter, columnSpacing, onPickDate,
                shortWindow = pageHeight < 480.dp && fontScale <= 1.3f, onSelect = onSelect,
            )
            ExamStrip(exams.filter { it.gridSections(campus) == null }, examTime, onExam)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                // 导出画布只扣除实际星期栏和行间距，页面还要为底部工具栏留出空间。
                val rowHeight = if (exporting) {
                    (maxHeight - 12.dp - timetableRowGap * (TIMETABLE_ROW_COUNT - 1)) / TIMETABLE_ROW_COUNT
                } else {
                    ((pageHeight - 64.dp - bottom - 48.dp) / TIMETABLE_ROW_COUNT).coerceAtLeast(80.dp * fontScale)
                }
                val gridModifier = if (exporting) Modifier.fillMaxWidth().padding(vertical = 6.dp) else {
                    Modifier.fillMaxSize().floatingToolbarVerticalNestedScroll(
                        toolbarExpanded,
                        onExpand = { onToolbarExpandedChange(true) },
                        onCollapse = { onToolbarExpandedChange(false) },
                    ).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = bottom + 16.dp)
                }
                TimetableWeekGrid(
                    blocks, rowHeight, wide, periodGutter, columnSpacing, campus, gridModifier,
                    byDay, examTime, courseColors, onSelect, onExam,
                ) { slot, row, day, modifier, contentPadding ->
                    val first = slot.courses.first()
                    val key = first.lesson(owner).key
                    CourseCell(
                        first, slot.courses.size, modifier, contentPadding, slot.first == slot.last, wide,
                        LocalTimetableDetailPane.current && key in selection,
                        !first.isInWeek(week), displayedValues[key], courseColors[first.name],
                    ) { onClick?.invoke(slot.courses, row, day) }
                }
            }
        }
    }
}

private val timetableRowGap = 8.dp

@Composable
private fun TimetableWeekGrid(
    blocks: List<List<TimetableLayer>>,
    rowHeight: Dp,
    wide: Boolean,
    periodGutter: Dp,
    columnSpacing: Dp,
    campus: Campus,
    modifier: Modifier,
    examDays: Map<Int, List<ExamBlock>>,
    examTime: LocalDateTime?,
    courseColors: Map<String, CourseCardColors>,
    onSelect: (Int) -> Unit,
    onExam: (CourseExam) -> Unit,
    cell: @Composable (TimetableBlock, Int, Int, Modifier, PaddingValues) -> Unit,
) {
    val showSeparatePeriods = campus == Campus.Canton
    val rowTimes = remember(campus) { sectionTimeRanges(campus).chunked(2) }
    val typography = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val compactLabel = typography.labelSmall.copy(letterSpacing = 0.sp, fontFeatureSettings = "tnum")
    val timeLabel = if (wide) compactLabel else compactLabel.copy(fontSize = 10.sp, lineHeight = 14.sp)
    val periodStyle = if (wide) typography.labelMedium else timeLabel
    val timeStyle = if (showSeparatePeriods) timeLabel.copy(lineHeight = 13.sp) else timeLabel
    val timeColor = colors.onSurfaceVariant.copy(alpha = .82f)
    val timelineColor = colors.outlineVariant
    // 一行两节。跨行连堂只画一张卡，分隔线从卡片下方穿过。
    val rowGap = timetableRowGap
    val stride = rowHeight + rowGap
    val totalHeight = stride * TIMETABLE_ROW_COUNT - rowGap
    val half = (rowHeight - 2.dp) / 2
    Row(
        modifier.height(totalHeight).drawBehind {
            for (row in 1 until TIMETABLE_ROW_COUNT) {
                val y = (stride * row - rowGap / 2).toPx()
                drawLine(timelineColor.copy(alpha = .45f), Offset(0f, y), Offset(size.width, y), .5.dp.toPx())
            }
        },
        horizontalArrangement = Arrangement.spacedBy(columnSpacing),
    ) {
        Column(Modifier.width(periodGutter), verticalArrangement = Arrangement.spacedBy(rowGap)) {
            repeat(TIMETABLE_ROW_COUNT) { row ->
                val times = rowTimes[row]
                val displayedTimes = if (showSeparatePeriods) times else listOf(times.first().first to times.last().second)
                Column(
                    Modifier.fillMaxWidth().height(rowHeight),
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "${row * 2 + 1}–${row * 2 + 2}",
                        style = periodStyle,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        displayedTimes.forEach { (start, end) ->
                            Column(
                                Modifier.fillMaxWidth().drawBehind {
                                    val inset = 1.dp.toPx()
                                    val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset
                                    drawLine(
                                        timelineColor,
                                        Offset(x, size.height * .15f),
                                        Offset(x, size.height * .85f),
                                        strokeWidth = 1.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(start, style = timeStyle, color = timeColor, maxLines = 1)
                                Text(end, style = timeStyle, color = timeColor, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        fun sectionTop(section: Int) =
            stride * ((section - 1) / 2) + if (section % 2 == 0) half + 2.dp else 0.dp
        fun sectionEnd(section: Int) =
            stride * ((section - 1) / 2) + if (section % 2 == 0) rowHeight else half
        blocks.forEachIndexed { day, layers ->
            Box(Modifier.weight(1f).fillMaxHeight()) {
                layers.forEach { layer ->
                    val slot = layer.visible
                    val top = sectionTop(layer.first)
                    val end = sectionEnd(layer.last)
                    cell(
                        slot, (slot.first - 1) / 2, day,
                        Modifier.fillMaxWidth().offset(y = top).height(end - top),
                        PaddingValues(top = sectionTop(slot.first) - top, bottom = end - sectionEnd(slot.last)),
                    )
                }
                for (block in examDays[day].orEmpty()) {
                    val now = checkNotNull(examTime)
                    val exam = block.exams.firstOrNull { it.endTime > now } ?: block.exams.last()
                    val top = sectionTop(block.sections.first)
                    val end = sectionEnd(block.sections.last)
                    val covered = layers.filter { it.first <= block.sections.last && block.sections.first <= it.last }
                        .flatMap { it.visible.courses }.distinct()
                    val count = block.exams.size + covered.size
                    WeekExamCard(
                        exam, count, exam.endTime <= now, wide, courseColors[exam.courseName],
                        Modifier.fillMaxWidth().offset(y = top).height(end - top),
                    ) {
                        if (count > 1) onSelect(day) else onExam(exam)
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseCell(
    course: TimetableCourse,
    count: Int,
    modifier: Modifier,
    contentPadding: PaddingValues,
    singlePeriod: Boolean,
    wide: Boolean,
    selected: Boolean,
    otherWeek: Boolean,
    customization: TimetableCourseCustomization?,
    courseColor: CourseCardColors?,
    onClick: () -> Unit
) {
    TimetableCourseCard(
        course.name,
        course.classroom,
        modifier,
        teacher = course.teacher,
        colorKey = course.name,
        wide = wide,
        selected = selected,
        otherWeek = otherWeek,
        count = count,
        contentPadding = contentPadding,
        compactMetadata = singlePeriod,
        compactWeek = !wide,
        nameOverride = customization?.name,
        classroomOverride = customization?.classroom,
        colorOverride = courseColor,
        badge = course.badge,
        onClick = onClick
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TimetableDay(
    courses: List<TimetableCourse>,
    exams: List<CourseExam>,
    onExam: (CourseExam) -> Unit,
    examTime: LocalDateTime?,
    timetable: Timetable,
    customizations: Map<String, TimetableCourseCustomization>,
    courseColors: Map<String, CourseCardColors>,
    week: Int,
    campus: Campus,
    bottom: Dp,
    toolbarExpanded: Boolean,
    onToolbarExpandedChange: (Boolean) -> Unit,
    onClick: (TimetableCourse) -> Unit
) {
    if (courses.isEmpty() && exams.isEmpty()) {
        EmptyContent(
            message = stringResource(Res.string.no_courses_today),
            icon = Icons.TwoTone.CalendarMonth,
            contentPadding = PaddingValues(bottom = bottom),
        )
        return
    }
    AnimatedLazyColumn(
        Modifier.fillMaxSize().floatingToolbarVerticalNestedScroll(
            toolbarExpanded,
            onExpand = { onToolbarExpandedChange(true) },
            onCollapse = { onToolbarExpandedChange(false) }),
        contentPadding = PaddingValues(top = 16.dp, bottom = bottom + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val byPosition = exams.groupBy { exam ->
            val time = timeFormat.format(exam.startTime.time)
            courses.indexOfFirst { !it.isInWeek(week) || it.startLabel(campus) >= time }
                .takeIf { it >= 0 } ?: courses.size
        }
        for (index in 0..courses.size) {
            items(byPosition[index].orEmpty()) { exam ->
                DayExamCard(
                    exam, checkNotNull(examTime), exam.conflictsWith(exams, courses, week, campus),
                    courseColors[exam.courseName],
                ) { onExam(exam) }
            }
            val course = courses.getOrNull(index) ?: break
            val key = course.lesson(timetable.ownerKey()).key
            item(key = key) {
                TimetableDayCourseCard(
                    course, customizations[key], campus,
                    otherWeek = !course.isInWeek(week),
                    courseColor = courseColors[course.name],
                    onClick = { onClick(course) },
                )
            }
        }
    }
}

@Composable
private fun TimetableDayCourseCard(
    course: TimetableCourse,
    customization: TimetableCourseCustomization?,
    campus: Campus,
    otherWeek: Boolean,
    courseColor: CourseCardColors?,
    onClick: () -> Unit,
) {
    val sections = course.sections.sorted()
    val lessonCampus = if (course.isAudited) course.classroom?.let(::campusInLocation) ?: campus else campus
    val continuousTime = timetableTimeFor(sections, lessonCampus)
    val time = continuousTime ?: sections.mapNotNull { timetableTimeFor(listOf(it), lessonCampus) }.joinToString(" · ")
    val sectionLabel = if (continuousTime != null && sections.size > 1) {
        "${sections.first()}–${sections.last()}"
    } else sections.joinToString("、")
    val room = classroomText(course.classroom.orEmpty(), customization?.classroom).takeIf { it.isNotBlank() }
    val teacher = course.teacher?.takeIf { it.isNotBlank() }
    TimetableDayCard(
        time = time,
        label = if (sectionLabel.isEmpty()) "" else stringResource(Res.string.timetable_period_number, sectionLabel),
        title = courseNameText(course.name, customization?.name),
        room = room,
        palette = courseColor.takeUnless { otherWeek },
        badge = course.badge,
        muted = !otherWeek && course.badge == CourseBadge.Audit,
        onClick = onClick,
    ) { metadataColor ->
        teacher?.let { TimetableDayMetadata(Icons.Outlined.PersonOutline, stringResource(Res.string.instructor), it, metadataColor) }
        if (otherWeek) Text(
            stringResource(Res.string.outside_week),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun TimetableDayCard(
    time: String,
    label: String,
    title: String,
    room: String?,
    palette: CourseCardColors?,
    badge: CourseBadge? = null,
    muted: Boolean = false,
    examColors: ExamColors? = null,
    onClick: () -> Unit,
    metadata: @Composable (Color) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val metadataColor = examColors?.content ?: palette?.content ?: colors.onSurfaceVariant
    ExpressiveActionCard(
        onClick = onClick,
        border = palette?.border,
        containerColor = examColors?.container ?: if (muted) {
            mutedTimetableCardColor(palette?.container ?: colors.surfaceContainerLow, colors.surface)
        } else palette?.container ?: Color.Unspecified,
    ) { _ ->
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (time.isNotEmpty() || label.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (time.isNotEmpty()) Text(
                            time,
                            modifier = Modifier.weight(1f),
                            style = typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = examColors?.content ?: colors.primary
                        )
                        if (label.isNotEmpty()) Surface(
                            color = examColors?.badge ?: colors.surfaceContainerHighest,
                            contentColor = examColors?.onBadge ?: colors.onSurfaceVariant,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                label,
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = typography.labelMedium
                            )
                        }
                    }
                }
                Text(
                    title,
                    color = examColors?.content ?: palette?.content ?: Color.Unspecified,
                    style = typography.titleMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    room?.let { TimetableDayMetadata(Icons.Outlined.LocationOn, stringResource(Res.string.classroom), it, metadataColor) }
                    metadata(metadataColor)
                }
            }
            badge?.let { TimetableCourseBadge(it, Modifier.align(Alignment.TopEnd)) }
        }
    }
}

@Composable
private fun TimetableDayMetadata(icon: ImageVector, description: String, value: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, description, Modifier.size(16.dp), tint = color)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

/** 第 0 周以本周为基准，每加一周顺延七天。 */
internal fun weekDates(
    week: Int,
    today: LocalDate = Clock.System.now().toLocalDateTime(campusZone).date,
    currentWeek: Int = 0
): List<LocalDate> {
    val monday = today.minus(DatePeriod(days = today.dayOfWeek.isoDayNumber - 1))
        .plus(DatePeriod(days = (week - currentWeek) * 7))
    return (0..6).map { monday.plus(DatePeriod(days = it)) }
}
