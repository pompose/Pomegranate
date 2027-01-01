package com.chow.pomegranate.ui.screen.feature

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.twotone.Inbox
import androidx.compose.material.icons.twotone.SearchOff
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.audit_batch_operations
import com.chow.pomegranate.academic_plan
import com.chow.pomegranate.academic_progress
import com.chow.pomegranate.all_instructors_shown
import com.chow.pomegranate.all_semesters
import com.chow.pomegranate.class_group
import com.chow.pomegranate.class_session_index
import com.chow.pomegranate.classroom
import com.chow.pomegranate.days_of_week_abbr
import com.chow.pomegranate.course_timetable
import com.chow.pomegranate.details
import com.chow.pomegranate.events
import com.chow.pomegranate.extracurricular
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.instructor
import com.chow.pomegranate.load_failed_retry
import com.chow.pomegranate.manage_local_timetables
import com.chow.pomegranate.no_offline_timetables
import com.chow.pomegranate.school_import
import com.chow.pomegranate.school_offline_hint
import com.chow.pomegranate.login
import com.chow.pomegranate.module_short_academic_progress
import com.chow.pomegranate.my_events
import com.chow.pomegranate.no_matching_records
import com.chow.pomegranate.no_matching_sessions
import com.chow.pomegranate.no_records
import com.chow.pomegranate.progress_calculation_title
import com.chow.pomegranate.progress_search_hint
import com.chow.pomegranate.progress_by_semester
import com.chow.pomegranate.records
import com.chow.pomegranate.refresh
import com.chow.pomegranate.refresh_failed
import com.chow.pomegranate.timetable_more_actions
import com.chow.pomegranate.repository.AcademicFeature
import com.chow.pomegranate.repository.LocalAcademicLoad
import com.chow.pomegranate.repository.SchoolTimetableText
import com.chow.pomegranate.repository.toStudyCatalog
import com.chow.pomegranate.retry
import com.chow.pomegranate.score
import com.chow.pomegranate.search
import com.chow.pomegranate.search_course_or_code
import com.chow.pomegranate.search_instructor_name
import com.chow.pomegranate.search_teaching_plan
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.switch_semester
import com.chow.pomegranate.teachers
import com.chow.pomegranate.time
import com.chow.pomegranate.timetable_session_count
import com.chow.pomegranate.weekday_and_period
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.DialogListDetailSceneStrategy
import com.chow.pomegranate.ui.navigation.FullWidthOverviewSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.login.SecondClassLoginRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object CourseSelectionRoute : NavKey

@Serializable
data object ExtracurricularRoute : NavKey

@Serializable
data object TeachersRoute : NavKey

@Serializable
data class TeacherSearchRoute(val query: String) : NavKey

@Serializable
data object CourseTimetableRoute : NavKey

@Serializable
data object AcademicPlanRoute : NavKey

@Serializable
data object AcademicProgressRoute : NavKey

@Serializable
internal data object ProgressCalculationRoute : NavKey

@Serializable
data class FeatureDetailRoute(val title: String, val details: Map<String, String>) : NavKey

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
fun EntryProviderScope<NavKey>.academicFeatureEntries() {
    val listMetadata =
        ListDetailSceneStrategy.listPane(detailPlaceholder = { StudyDetailPlaceholder() })
    entry<CourseSelectionRoute>(metadata = listMetadata + FullWidthOverviewSceneStrategy.metadata()) { CourseSelectionScreen() }
    entry<AuditBatchRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { AuditBatchDialog(it) }
    entry<CourseOperationRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        CourseOperationDialog(
            it
        )
    }
    entry<SchoolTimetableFiltersRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        SchoolTimetableFiltersSheet(
            it
        )
    }
    entry<SchoolSemesterRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        SchoolSemesterSheet(
            it
        )
    }
    entry<SchoolTimetableDataRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { SchoolTimetableDataSheet() }
    entry<SchoolTimetableDeleteRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        SchoolTimetableDeleteDialog(
            it
        )
    }
    entry<CourseBasketRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        CourseBasketSheet(
            it
        )
    }
    entry<CourseRequestOrderRoute>(metadata = BottomSheetSceneStrategy.bottomSheet(scrollBottomInset = true)) {
        CourseRequestOrderSheet(it)
    }
    entry<CourseGroupPickerRoute>(metadata = BottomSheetSceneStrategy.sheetPage()) {
        CourseGroupPickerSheet(it)
    }
    entry<CourseGroupRemoveRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        CourseGroupRemoveDialog(it)
    }
    entry<CourseGroupExcludeRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        CourseGroupExcludeDialog(it)
    }
    entry<CourseFiltersRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        CourseFiltersSheet(
            it
        )
    }
    entry<CourseInstructionsRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        CourseInstructionsSheet(
            it
        )
    }
    entry<ExtracurricularRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.extracurricular),
            AcademicFeature.Extracurricular
        )
    }
    entry<MyEventsRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.extracurricular),
            AcademicFeature.Extracurricular,
            initialTab = MY_EVENTS_TAB
        )
    }
    entry<TeacherSearchRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.teachers),
            AcademicFeature.Teachers,
            initialQuery = it.query
        )
    }
    entry<TeachersRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.teachers),
            AcademicFeature.Teachers
        )
    }
    entry<CourseTimetableRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.course_timetable),
            AcademicFeature.CourseTimetable
        )
    }
    entry<AcademicPlanRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.academic_plan),
            AcademicFeature.AcademicPlan
        )
    }
    entry<CampusCalendarRoute> { CampusCalendarScreen() }
    entry<AcademicAlertRoute> { AcademicAlertScreen() }
    entry<GraduationAuditRoute> { GraduationAuditScreen() }
    entry<GraduationReportRoute> { GraduationReportScreen(it) }
    entry<ExemptionRoute> { ExemptionScreen() }
    entry<ExemptionDeleteRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        ExemptionDeleteDialog(it)
    }
    entry<ProgressCalculationRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        val stack = LocalBackStack.current
        ProgressCalculationDialog { if (stack.lastOrNull() == ProgressCalculationRoute) stack.removeLastOrNull() }
    }
    entry<AcademicProgressRoute>(metadata = listMetadata) {
        StudyCatalogScreen(
            stringResource(Res.string.academic_progress),
            AcademicFeature.AcademicProgress
        )
    }
    entry<AdaptiveStudyDetailRoute>(metadata = { route ->
        when {
            route.detail.eventId != null -> BottomSheetSceneStrategy.bottomSheet()
            route.detail.isSelectionCourse -> ListDetailSceneStrategy.detailPane() + BottomSheetSceneStrategy.adaptiveDetail()
            else -> ListDetailSceneStrategy.detailPane() + DialogListDetailSceneStrategy.metadata()
        }
    }) { route ->
        if (route.detail.isSelectionCourse) CourseSelectionDetail(route)
        else AdaptiveStudyDetailScreen(route)
    }
    entry<StudyDetailRoute>(metadata = { route ->
        if (route.schoolTimetable != null) ListDetailSceneStrategy.detailPane() + BottomSheetSceneStrategy.adaptiveDetail()
        else ListDetailSceneStrategy.detailPane()
    }) { route ->
        if (route.schoolTimetable != null) SchoolTimetableDetail(route, route.schoolTimetable)
        else StudyDetailScreen(route)
    }
    entry<FeatureDetailRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
        StudyDetailScreen(
            StudyDetailRoute(
                "legacy:${it.title}", it.title,
                sections = listOf(
                    StudySection(
                        stringResource(Res.string.details),
                        it.details.map { (label, value) -> StudyField(label, value) })
                )
            )
        )
    }
}

private const val MY_EVENTS_TAB = 3

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StudyCatalogScreen(
    title: String, feature: AcademicFeature, viewModel: StudyCatalogViewModel = koinViewModel(),
    initialQuery: String = "", initialTab: Int = 0,
) {
    val backStack = LocalBackStack.current
    val state by viewModel.state.collectAsState()
    val tabStates by viewModel.tabStates.collectAsState()
    val schoolFilters by viewModel.schoolTimetableFilters.collectAsState()
    var query by rememberSaveable { mutableStateOf(if (feature == AcademicFeature.CourseTimetable) state.query else initialQuery) }
    var initialTermSelected by rememberSaveable { mutableStateOf(false) }
    val remoteSearch = feature == AcademicFeature.Teachers
    LaunchedEffect(query) {
        if (remoteSearch) {
            delay(400)
            if (query.trim() != viewModel.state.value.query) viewModel.load(
                feature,
                query = query.trim()
            )
        }
    }
    val classroomRules = LocalClassroomReplacements.current
    val courseNames = LocalCourseNameReplacements.current
    val schoolText = if (feature == AcademicFeature.CourseTimetable) SchoolTimetableText(
        instructor = stringResource(Res.string.instructor),
        time = stringResource(Res.string.time),
        classroom = stringResource(Res.string.classroom),
        classGroup = stringResource(Res.string.class_group),
        session = stringResource(Res.string.class_session_index),
        count = stringResource(Res.string.timetable_session_count),
        weekdayAndPeriod = stringResource(Res.string.weekday_and_period),
        weekdays = stringArrayResource(Res.array.days_of_week_abbr),
        separator = if (LocalAppLanguage.current == AppLanguage.English) ", " else "、",
    ) else null
    val session = koinInject<SessionManager>()
    val account by remember(session) { session.localAccount }.collectAsState(
        initial = if (feature == AcademicFeature.Extracurricular) viewModel.sessionAccount() else viewModel.progressOwner,
    )
    val auditSelection = remember(account, state.catalog?.schoolTimetable) {
        val owner = account
        val source = state.catalog?.schoolTimetable
        if (owner != null && source != null) viewModel.auditSelectionFor(owner, source) else null
    }
    var auditedOnly by rememberSaveable(account, state.semester) { mutableStateOf(false) }
    val auditCourses = if (auditedOnly) auditSelection?.savedAudits.orEmpty() else auditSelection?.extraAudits.orEmpty()
    val schoolCatalog = remember(state.catalog, query, schoolFilters, classroomRules, courseNames, schoolText, auditedOnly, auditCourses) {
        val source = state.catalog?.schoolTimetable
        if (source != null && schoolText != null) {
            val courses = when {
                auditedOnly -> auditCourses
                auditCourses.isEmpty() -> source.courses
                else -> source.courses + auditCourses
            }
            source.toStudyCatalog(
                courses.filterSchoolTimetable(query, schoolFilters, classroomRules, courseNames),
                text = schoolText,
            )
        } else null
    }
    val groups = (schoolCatalog ?: state.catalog)?.groups.orEmpty()
    val hasAllPlanSemesters = feature == AcademicFeature.AcademicPlan && groups.size > 1
    val academicProgress = feature == AcademicFeature.AcademicProgress
    val progressYear = if (academicProgress) admissionYear(account?.userId, account?.isDemo == true) else null
    val progressGroups = state.progressGroups
    val labels = if (academicProgress && groups.isNotEmpty()) {
        progressGroups.map { studyLabel(it.title) } + stringResource(Res.string.progress_by_semester)
    } else if (feature == AcademicFeature.Extracurricular) listOf(
        stringResource(Res.string.score),
        stringResource(Res.string.events),
        stringResource(Res.string.records),
        stringResource(Res.string.my_events)
    ) else if (hasAllPlanSemesters) listOf(stringResource(Res.string.all_semesters)) + groups.map { it.title }
    else groups.map { it.title }
    val pager = rememberPagerState(initialPage = initialTab) { labels.size.coerceAtLeast(1) }
    val secondClassroom = feature == AcademicFeature.Extracurricular
    val loginState by (if (secondClassroom) session.secondClassroomState else session.state).collectAsState()
    val settledPage = if (secondClassroom) pager.settledPage else 0
    var myEventsFilter by rememberSaveable { mutableIntStateOf(0) }
    val selectedEvents = myEventsState(myEventsFilter)
    LaunchedEffect(feature, account, loginState, settledPage, selectedEvents) {
        val tab = if (settledPage == MY_EVENTS_TAB) viewModel.state.value.tab else settledPage
        viewModel.ensureLoaded(feature, initialQuery, tab, account)
        if (settledPage == MY_EVENTS_TAB) viewModel.myEvents.load(selectedEvents)
    }
    val isMyEventsPage = secondClassroom && pager.currentPage == MY_EVENTS_TAB
    val myEventsPage = if (secondClassroom) {
        val snackbar = LocalSnackbarHostState.current
        val language = LocalAppLanguage.current
        LaunchedEffect(viewModel, snackbar, language) {
            viewModel.myEvents.refreshFailures.collect { error ->
                snackbar.showSnackbar(language.text(error.loginMessageResource ?: Res.string.refresh_failed))
            }
        }
        val pages by viewModel.myEvents.results.collectAsState()
        when {
            account == null -> MyEventsPage(LocalAcademicLoad.NotLoggedIn)
            account != viewModel.myEvents.owner -> MyEventsPage()
            else -> pages[selectedEvents] ?: MyEventsPage()
        }
    } else null
    val refreshMyEvents: () -> Unit = { viewModel.myEvents.load(selectedEvents, manual = true) }
    // Map 仅供回顶按钮引用当前页面；实际位置交给各页的 rememberLazyGridState 保存。
    val gridStates = remember { mutableStateMapOf<Int, LazyGridState>() }
    val gridState = if (academicProgress) null else gridStates[pager.currentPage]
    val semesterList = if (academicProgress) rememberLazyStaggeredGridState() else null
    val semesterPage = progressGroups.size
    var semesterFiltersPinned by remember { mutableStateOf(true) }
    var searching by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    fun updateProgressQuery(value: String) {
        if (query == value) return
        query = value
        gridStates.values.forEach { it.requestScrollToItem(0) }
        semesterList?.requestScrollToItem(0)
    }
    fun finishAuditSelection() {
        auditSelection?.finish(gridState?.courseAnchor())
    }
    if (feature == AcademicFeature.CourseTimetable) ResultEffect<AuditBatchResult> { result ->
        val selection = auditSelection ?: return@ResultEffect
        if (result.account != selection.account || result.semester != selection.source.semester) return@ResultEffect
        selection.replace(result.visible, result.chosen)
        if (result.saved && selection.selected.isEmpty()) finishAuditSelection()
    }
    if (feature == AcademicFeature.CourseTimetable) ResultEffect<SchoolTimetableFilterResult> { result ->
        if (schoolFilters != result.filters) {
            viewModel.setSchoolTimetableFilters(result.filters)
            gridStates[0]?.requestScrollToItem(0)
        }
    }
    fun selectSchoolSemester(result: SchoolSemesterSelection) {
        if (result.imported || result.semester != state.semester.toString()) {
            if (result.imported) {
                query = ""
                auditedOnly = false
                viewModel.setSchoolTimetableFilters(SchoolTimetableFilters())
            }
            if (backStack.lastOrNull()
                    .studyDetailRoute()?.id?.startsWith("timetable:") == true
            ) backStack.removeLastOrNull()
            gridStates[0]?.requestScrollToItem(0)
            viewModel.load(
                feature,
                semester = com.chow.pomegranate.service.foundation.Semester.parse(result.semester),
                query = query,
                account = account,
                imported = result.imported,
            )
        }
    }
    if (feature == AcademicFeature.CourseTimetable) {
        ResultEffect<SchoolSemesterSelection> { selectSchoolSemester(it) }
    }
    if (secondClassroom) {
        var previousExtracurricularPage by rememberSaveable { mutableIntStateOf(settledPage) }
        LaunchedEffect(settledPage) {
            if (previousExtracurricularPage != settledPage &&
                backStack.lastOrNull()
                    .studyDetailRoute()?.id?.startsWith("extracurricular:") == true
            ) {
                backStack.removeLastOrNull()
            }
            previousExtracurricularPage = settledPage
        }
    }
    LaunchedEffect(
        gridState,
        remoteSearch,
        state.catalog,
        state.loading,
        state.refreshing,
        state.loadingMore,
        state.error
    ) {
        if (gridState == null || !remoteSearch || state.loading || state.refreshing || state.loadingMore || state.error != null || state.catalog?.hasMore != true) return@LaunchedEffect
        snapshotFlow {
            gridState.layoutInfo.let {
                (it.visibleItemsInfo.lastOrNull()?.index ?: -1) to it.totalItemsCount
            }
        }
            .collect { (last, total) -> if (total > 0 && last >= total - 5) viewModel.loadMore() }
    }
    LaunchedEffect(groups.map { it.title }) {
        if (feature == AcademicFeature.AcademicPlan && !initialTermSelected && groups.isNotEmpty()) {
            val currentTermPage = labels.indexOf(state.semester.toString()).coerceAtLeast(0)
            pager.scrollToPage(currentTermPage)
            initialTermSelected = true
        }
    }
    val icon = when (feature) {
        AcademicFeature.Teachers -> Icons.Rounded.Badge
        AcademicFeature.CourseTimetable -> Icons.Rounded.CalendarMonth
        AcademicFeature.AcademicPlan -> Icons.Rounded.RocketLaunch
        AcademicFeature.AcademicProgress -> Icons.AutoMirrored.Rounded.TrendingUp
        else -> Icons.Rounded.Groups
    }
    val showSearch = !academicProgress && (!secondClassroom || pager.currentPage == 1 || isMyEventsPage)
    var personalQuery by rememberSaveable { mutableStateOf("") }
    var personalSearching by rememberSaveable { mutableStateOf(false) }
    val searchOpen = if (isMyEventsPage) personalSearching else searching
    val keyword = if (isMyEventsPage) personalQuery else query
    fun changeQuery(value: String) {
        if (isMyEventsPage) personalQuery = value else query = value
        if (feature == AcademicFeature.CourseTimetable) {
            viewModel.setLocalQuery(value)
            if (backStack.lastOrNull().studyDetailRoute()?.schoolTimetable != null) backStack.removeLastOrNull()
        }
        gridState?.requestScrollToItem(0)
    }
    Scaffold(topBar = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = if (academicProgress || feature == AcademicFeature.CourseTimetable) {
                val measurer = rememberTextMeasurer()
                val style = MaterialTheme.typography.titleLarge
                val size = remember(title, style, measurer) {
                    measurer.measure(title, style, maxLines = 1).size
                }
                // 学业进度有三个操作按钮，全校课表最多有五个。
                val controls = if (academicProgress) 224.dp else 320.dp
                maxWidth < controls + with(LocalDensity.current) { size.width.toDp() }
            } else false
            val pinnedSemester = academicProgress && pager.currentPage == semesterPage &&
                labels.isNotEmpty() && semesterFiltersPinned
            PomTopAppBar(
                shadowElevation = if (pinnedSemester) 0.dp else ToolbarShadowElevation,
                title = {
                    if (academicProgress) {
                        ProgressToolbarTitle(title)
                    } else if (feature == AcademicFeature.CourseTimetable) Text(
                        if (auditSelection?.active == true) stringResource(Res.string.audit_batch_operations) else title,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    else Text(title)
                },
                navigationIcon = {
                    BackIconButton(onClick = {
                        if (auditSelection?.active == true) finishAuditSelection()
                        else backStack.removeLastOrNull()
                    })
                },
                actions = actions@{
                    if (academicProgress) {
                        ProgressActions(
                            compact = compact,
                            searching = searching,
                            query = query,
                            onSearch = { searching = !searching },
                            onInfo = {
                                if (backStack.lastOrNull() != ProgressCalculationRoute) backStack.add(ProgressCalculationRoute)
                            },
                            onRefresh = viewModel::refresh,
                        )
                        return@actions
                    }
                    if (showSearch && auditSelection?.active != true) StudySearchButton(searchOpen, keyword) {
                        if (isMyEventsPage) personalSearching = !searchOpen else searching = !searchOpen
                    }
                    if (auditSelection != null) SchoolAuditToolbar(auditSelection, auditedOnly, ::finishAuditSelection)
                    if (feature == AcademicFeature.CourseTimetable) {
                        if (auditSelection?.active != true) {
                            SchoolTimetableActions(
                                compact = compact,
                                onSemester = {
                                    backStack.add(SchoolSemesterRoute(state.semester.toString(), manageTimetables = true))
                                },
                                onManage = { backStack.add(SchoolTimetableDataRoute) },
                                onRefresh = viewModel::refresh,
                            )
                        }
                    } else AcademicRefreshAction(if (isMyEventsPage) refreshMyEvents else viewModel::refresh)
                },
                footer = {
                    if (labels.size > 1) {
                        StudyCatalogTabs(
                            labels, pager,
                            scrollable = feature == AcademicFeature.AcademicPlan || secondClassroom,
                        )
                    }
                    if (feature == AcademicFeature.CourseTimetable) {
                        SchoolTimetableSearch(
                            query = query,
                            filters = schoolFilters,
                            searching = searchOpen,
                            canAudit = account != null,
                            auditedOnly = auditedOnly,
                            onToggleAudited = {
                                auditedOnly = !auditedOnly
                                gridStates[0]?.requestScrollToItem(0)
                                if (backStack.lastOrNull().studyDetailRoute()?.schoolTimetable != null) backStack.removeLastOrNull()
                            },
                            source = state.catalog?.schoolTimetable,
                            onQuery = ::changeQuery,
                            onClearFilters = {
                                viewModel.setSchoolTimetableFilters(SchoolTimetableFilters())
                                gridStates[0]?.requestScrollToItem(0)
                                if (backStack.lastOrNull().studyDetailRoute()?.schoolTimetable != null) backStack.removeLastOrNull()
                            },
                        )
                        if (auditSelection != null) {
                            val motion = MaterialTheme.motionScheme
                            AnimatedVisibility(
                                visibleState = auditSelection.summaryVisibility,
                                enter = expandVertically(motion.fastSpatialSpec(), expandFrom = Alignment.Top) +
                                    fadeIn(motion.fastEffectsSpec()),
                                exit = shrinkVertically(motion.fastSpatialSpec(), shrinkTowards = Alignment.Top) +
                                    fadeOut(motion.fastEffectsSpec()),
                            ) {
                                SchoolAuditSummary(auditSelection, groups.firstOrNull()?.records.orEmpty())
                            }
                        }
                    } else if (academicProgress) {
                        val bySemester = pager.currentPage == semesterPage
                        AnimatedStudySearch(
                            visible = searching,
                            query = query,
                            onQueryChange = ::updateProgressQuery,
                            hasFilters = bySemester,
                            hint = if (bySemester) Res.string.search_course_or_code else Res.string.progress_search_hint,
                        )
                    } else {
                        AnimatedStudySearch(
                            visible = showSearch && searchOpen,
                            query = keyword,
                            onQueryChange = ::changeQuery,
                            hasFilters = isMyEventsPage,
                            hint = when (feature) {
                                AcademicFeature.Extracurricular -> Res.string.search
                                AcademicFeature.Teachers -> Res.string.search_instructor_name
                                else -> Res.string.search_teaching_plan
                            },
                        )
                    }
                    key(account) {
                        if (myEventsPage != null) {
                            SecondClassroomFilters(
                                pager.currentPage, tabStates, myEventsFilter, myEventsPage.status,
                            ) { index ->
                                gridStates[MY_EVENTS_TAB]?.requestScrollToItem(0)
                                myEventsFilter = index
                                if (backStack.lastOrNull().studyDetailRoute()?.eventId != null) {
                                    backStack.removeLastOrNull()
                                }
                            }
                        } else {
                            CachedAcademicTimestamp(
                                state.cachedAtMillis,
                                updating = state.updating,
                                manualRefresh = state.refreshing,
                                consumeTimestamp = { !academicProgress || viewModel.consumeProgressTimestamp(it) },
                            )
                        }
                    }
                },
            )
        }
    }, floatingActionButton = {
        if (semesterList != null && pager.currentPage == semesterPage) {
            BackToTopButton(semesterList)
        } else gridStates[pager.currentPage]?.let { BackToTopButton(it) }
    }) { padding ->
        PomPullToRefreshBox(
            state.refreshing && !isMyEventsPage,
            viewModel::refresh,
            contentPadding = padding,
            enabled = state.catalog != null && !isMyEventsPage
        ) {
            Column(Modifier.fillMaxSize().padding(padding.withoutBottom())) {
                StudyCatalogPager(pager, academicProgress, Modifier.weight(1f).fillMaxWidth()) { page ->
                    val pageState = if (feature == AcademicFeature.Extracurricular) tabStates[page]
                        ?: StudyCatalogState(tab = page) else state
                    val pageGroups = when (feature) {
                        AcademicFeature.AcademicProgress -> progressGroups
                        AcademicFeature.CourseTimetable -> schoolCatalog?.groups.orEmpty()
                        else -> pageState.catalog?.groups.orEmpty()
                    }
                    val pageGridState = rememberLazyGridState()
                    DisposableEffect(page, pageGridState) {
                        gridStates[page] = pageGridState
                        onDispose { if (gridStates[page] === pageGridState) gridStates.remove(page) }
                    }
                    if (myEventsPage != null && page == MY_EVENTS_TAB) {
                        MyEventsContent(
                            myEventsFilter,
                            pageGridState,
                            myEventsPage,
                            personalQuery,
                            refreshMyEvents,
                            padding.calculateBottomPadding(),
                        )
                        return@StudyCatalogPager
                    }
                    when {
                        pageState.notLoggedIn && feature == AcademicFeature.CourseTimetable -> EmptyContent(
                            message = stringResource(Res.string.no_offline_timetables),
                            description = stringResource(Res.string.school_offline_hint),
                        ) {
                            SchoolTimetableImportButton(
                                label = stringResource(Res.string.school_import),
                                onImported = ::selectSchoolSemester,
                            )
                            TextButton(onClick = { backStack.add(LoginRoute) }) { Text(stringResource(Res.string.login)) }
                        }
                        pageState.notLoggedIn -> NotLoggedInContent(onLogin = { backStack.add(if (feature == AcademicFeature.Extracurricular) SecondClassLoginRoute else LoginRoute) })
                        pageState.loading -> LoadingContent()
                        pageState.catalog == null && pageState.error != null -> Column(Modifier.fillMaxSize()) {
                            ErrorContent(pageState.error, modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = { viewModel.load(feature, tab = page) },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) { Text(stringResource(Res.string.retry)) }
                        }

                        semesterList != null && page == semesterPage && groups.isNotEmpty() -> {
                            AcademicProgressSemesterPage(
                                groups, progressYear, semesterList, padding.calculateBottomPadding(), state.semester, query,
                                onFiltersPinned = { semesterFiltersPinned = it },
                            )
                        }
                        else -> {
                            val records = remember(pageGroups, page, feature, query, classroomRules, courseNames) {
                                val pageRecords = when (feature) {
                                    AcademicFeature.AcademicPlan -> pageGroups.academicPlanRecords(page)
                                    AcademicFeature.Extracurricular -> pageGroups.firstOrNull()?.records.orEmpty()
                                    else -> pageGroups.getOrNull(page)?.records.orEmpty()
                                }
                                val keyword = if (secondClassroom && page != 1) "" else query.trim()
                                if (remoteSearch || feature == AcademicFeature.CourseTimetable || keyword.isEmpty()) pageRecords
                                else if (academicProgress) pageRecords.filter { it.matchesProgressKeyword(keyword) }
                                else pageRecords.filter { record ->
                                    record.matchesStudyKeyword(keyword, classroomRules) ||
                                        feature == AcademicFeature.AcademicPlan && courseNames.matches(record.title, keyword)
                                }
                            }
                            if (auditSelection != null) {
                                KeepCoursePosition(auditSelection, pageGridState, records)
                            }
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                val moreEvents = secondClassroom && page == 1 && pageState.catalog?.hasMore == true
                                if (records.isEmpty() && pageState.error == null && !moreEvents) {
                                    val filtered = query.isNotBlank() || feature == AcademicFeature.CourseTimetable &&
                                        (auditedOnly || schoolFilters.isActive)
                                    EmptyContent(
                                        icon = if (filtered) Icons.TwoTone.SearchOff else Icons.TwoTone.Inbox,
                                        message = stringResource(when {
                                            !filtered -> Res.string.no_records
                                            feature == AcademicFeature.CourseTimetable -> Res.string.no_matching_sessions
                                            else -> Res.string.no_matching_records
                                        }),
                                    )
                                } else AnimatedCardGrid(
                                    minWidth = 300.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
                                    modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize(),
                                    state = pageGridState,
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = ToolbarContentSpacing,
                                        bottom = 16.dp + padding.calculateBottomPadding()
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(if (feature == AcademicFeature.CourseTimetable) 8.dp else 10.dp),
                                    gap = 10.dp
                                ) {
                                    itemsIndexed(
                                        records,
                                        key = { _, record -> record.id }) { index, record ->
                                        if (schoolText != null) {
                                            SchoolTimetableRow(
                                                record, schoolText.separator, auditSelection,
                                                captureAnchor = { pageGridState.courseAnchor(record.id) },
                                            ) {
                                                backStack.openStudyDetail(record.detail)
                                            }
                                            return@itemsIndexed
                                        }
                                        val categoryIcon = if (feature == AcademicFeature.Extracurricular) {
                                            record.secondClassroomCategoryIcon()
                                        } else null
                                        val recordIcon = categoryIcon ?: if (record.achievement != null) when {
                                            "思想" in record.title || "道德" in record.title -> Icons.Rounded.Verified
                                            "创新" in record.title -> Icons.Rounded.Lightbulb
                                            "志愿" in record.title || "社会" in record.title -> Icons.Rounded.VolunteerActivism
                                            "协作" in record.title || "交流" in record.title -> Icons.Rounded.Forum
                                            "艺术" in record.title || "文化" in record.title -> Icons.Rounded.Palette
                                            "健康" in record.title || "体育" in record.title -> Icons.Rounded.FitnessCenter
                                            "职业" in record.title -> Icons.Rounded.Work
                                            else -> icon
                                        } else icon
                                        StudyRecordCard(
                                            record, recordIcon, index,
                                            interactive = feature != AcademicFeature.Extracurricular || page != 0
                                        ) {
                                            if (feature == AcademicFeature.AcademicPlan || feature == AcademicFeature.Extracurricular) backStack.openAdaptiveStudyDetail(
                                                record.detail
                                            )
                                            else if (academicProgress) backStack.openStudyDetail(record.detail.withSuggestedSemesters(progressYear))
                                            else backStack.openStudyDetail(record.detail)
                                        }
                                    }
                                    if (pageState.error != null) item(span = {
                                        GridItemSpan(
                                            maxLineSpan
                                        )
                                    }) {
                                        TextButton(
                                            onClick = { if (pageState.catalog?.hasMore == true) viewModel.loadMore() else viewModel.refresh() },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(stringResource(Res.string.load_failed_retry))
                                        }
                                    } else if (moreEvents) item(span = { GridItemSpan(maxLineSpan) }) {
                                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                            PomLoadingIndicator(size = InlineLoadingIndicatorSize)
                                        }
                                        if (settledPage == page && state.tab == page && !pageState.loadingMore && !pageState.refreshing) {
                                            LaunchedEffect(pageState.page, query) {
                                                if (query.isNotBlank()) delay(350)
                                                viewModel.loadMore()
                                            }
                                        }
                                    } else if (remoteSearch) item(span = { GridItemSpan(maxLineSpan) }) {
                                        Box(
                                            Modifier.fillMaxWidth().padding(16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (pageState.loadingMore) PomLoadingIndicator(size = InlineLoadingIndicatorSize)
                                            else if (pageState.catalog?.hasMore == false && records.isNotEmpty()) Text(
                                                stringResource(
                                                    Res.string.all_instructors_shown,
                                                    records.size
                                                ),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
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
}

@Composable
internal fun SecondClassroomFilters(
    page: Int,
    tabStates: Map<Int, StudyCatalogState>,
    selected: Int,
    status: QueryCacheStatus,
    onSelect: (Int) -> Unit,
) {
    val timestamps = remember { AcademicTimestampHistory() }
    AnimatedToolbarContent(page) { tab ->
        if (tab == MY_EVENTS_TAB) {
            MyEventsFilters(selected) { if (page == tab) onSelect(it) }
            key(selected) {
                CachedAcademicTimestamp(
                    status.timestamp, status.updating,
                    consumeTimestamp = { timestamps.consume(tab, it) },
                )
            }
        } else {
            val state = tabStates[tab]
            CachedAcademicTimestamp(
                state?.cachedAtMillis,
                updating = state?.updating == true,
                manualRefresh = state?.refreshing == true,
                consumeTimestamp = { timestamps.consume(tab, it) },
            )
        }
    }
}

@Composable
internal fun StudyCatalogTabs(labels: List<String>, pager: PagerState, scrollable: Boolean = false) {
    val scope = rememberCoroutineScope()
    StudyTabs(labels, pager.currentPage, scrollable = scrollable) { index ->
        scope.launch { pager.animateScrollToPage(index) }
    }
}

@Composable
internal fun StudyCatalogPager(
    pager: PagerState,
    academicProgress: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    // NavDisplay 进场结束后再保留相邻的模块和类别，避免在转场中排版第二页。
    val preload = academicProgress && pager.pageCount > 1
    var prepared by remember(pager, preload) { mutableStateOf(false) }
    if (preload && !prepared) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(pager, lifecycle) {
            val _ = lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            prepared = snapshotFlow { !pager.isScrollInProgress }.first { it }
        }
    }
    HorizontalPager(
        state = pager, modifier = modifier,
        beyondViewportPageCount = if (prepared) 1 else 0,
        verticalAlignment = Alignment.Top,
    ) { page ->
        if (academicProgress) {
            // 类别的另一侧是按学期。只在用户点选或开始滑向它时才建立课程列表。
            if (page == pager.pageCount - 1 && page > 0) {
                val requested by produceState(pager.currentPage == page, pager, page) {
                    if (!value) {
                        value = snapshotFlow {
                            pager.targetPage == page || pager.getOffsetDistanceInPages(page) < 1f
                        }.first { it }
                    }
                }
                if (!requested) return@HorizontalPager
            }
            CompositionLocalProvider(LocalProgressWavesEnabled provides (page == pager.settledPage)) { content(page) }
        } else content(page)
    }
}

@Composable
internal fun ProgressToolbarTitle(title: String) {
    BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val type = MaterialTheme.typography
        val style = if (measurer.measure(title, type.titleLarge, maxLines = 1).size.width <= constraints.maxWidth) {
            type.titleLarge
        } else type.titleMedium
        val fits = measurer.measure(title, style, maxLines = 1).size.width <= constraints.maxWidth
        Text(
            if (fits) title else stringResource(Res.string.module_short_academic_progress),
            style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ProgressActions(
    compact: Boolean,
    searching: Boolean,
    query: String,
    onSearch: () -> Unit,
    onInfo: () -> Unit,
    onRefresh: () -> Unit,
) {
    StudySearchButton(searching, query, onSearch)
    AcademicInfoActions(compact, stringResource(Res.string.progress_calculation_title), onInfo, onRefresh)
}

@Composable
internal fun AcademicInfoActions(
    compact: Boolean,
    info: String,
    onInfo: () -> Unit,
    onRefresh: () -> Unit,
) {
    if (!compact) {
        IconButton(onClick = onInfo) { Icon(Icons.Outlined.Info, info) }
        AcademicRefreshAction(onRefresh)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, stringResource(Res.string.timetable_more_actions))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(info) },
                leadingIcon = { Icon(Icons.Outlined.Info, null) },
                onClick = {
                    expanded = false
                    onInfo()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.refresh)) },
                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                onClick = {
                    expanded = false
                    onRefresh()
                },
            )
        }
    }
}

@Composable
private fun SchoolTimetableActions(
    compact: Boolean,
    onSemester: () -> Unit,
    onManage: () -> Unit,
    onRefresh: () -> Unit,
) {
    val semester = stringResource(Res.string.switch_semester)
    val manage = stringResource(Res.string.manage_local_timetables)
    if (!compact) {
        IconButton(onClick = onSemester) { Icon(Icons.Rounded.CalendarMonth, semester) }
        IconButton(onClick = onManage) { Icon(Icons.Rounded.Storage, manage) }
        AcademicRefreshAction(onRefresh)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, stringResource(Res.string.timetable_more_actions))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(semester) },
                leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null) },
                onClick = { expanded = false; onSemester() },
            )
            DropdownMenuItem(
                text = { Text(manage) },
                leadingIcon = { Icon(Icons.Rounded.Storage, null) },
                onClick = { expanded = false; onManage() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.refresh)) },
                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                onClick = { expanded = false; onRefresh() },
            )
        }
    }
}
