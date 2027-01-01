package com.chow.pomegranate.ui.screen.feature

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.twotone.FavoriteBorder
import androidx.compose.material.icons.twotone.Inbox
import androidx.compose.material.icons.twotone.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.ResultEffect
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.chow.pomegranate.Res
import com.chow.pomegranate.choice_full_label
import com.chow.pomegranate.choice_rank
import com.chow.pomegranate.choice_add
import com.chow.pomegranate.choice_auto
import com.chow.pomegranate.choice_edit
import com.chow.pomegranate.choice_empty
import com.chow.pomegranate.choice_new
import com.chow.pomegranate.choice_one
import com.chow.pomegranate.choice_ungrouped
import com.chow.pomegranate.course_result_line
import com.chow.pomegranate.i18n.academicError
import com.chow.pomegranate.quota_remaining
import com.chow.pomegranate.confirm_drop_course
import com.chow.pomegranate.confirm_drop_multiple_courses
import com.chow.pomegranate.course_count
import com.chow.pomegranate.drop_course_count
import com.chow.pomegranate.register_course_count
import com.chow.pomegranate.course_drop_history
import com.chow.pomegranate.registration_title
import com.chow.pomegranate.course_auto_login_failed
import com.chow.pomegranate.course_go_to_login
import com.chow.pomegranate.course_retry_login
import com.chow.pomegranate.course_selection_load_failed
import com.chow.pomegranate.course_search_failed
import com.chow.pomegranate.courses_load_failed
import com.chow.pomegranate.credits
import com.chow.pomegranate.cross_major_courses
import com.chow.pomegranate.cross_year_courses
import com.chow.pomegranate.date_range
import com.chow.pomegranate.drop_course
import com.chow.pomegranate.drop_courses_failed
import com.chow.pomegranate.drop_courses_warning
import com.chow.pomegranate.course_round_ended
import com.chow.pomegranate.drop_action_missing
import com.chow.pomegranate.days_of_week
import com.chow.pomegranate.days_of_week_abbr
import com.chow.pomegranate.selected_course_odd_weeks
import com.chow.pomegranate.selected_course_even_weeks
import com.chow.pomegranate.submit_preferences
import com.chow.pomegranate.selected_course_slot
import com.chow.pomegranate.selected_course_weeks
import com.chow.pomegranate.dropping_courses
import com.chow.pomegranate.elective_courses
import com.chow.pomegranate.favorite_register_all
import com.chow.pomegranate.favorite_drop_all
import com.chow.pomegranate.favorite_set_preferences
import com.chow.pomegranate.expand
import com.chow.pomegranate.collapse
import com.chow.pomegranate.choice_sections
import com.chow.pomegranate.favorite_filter_all
import com.chow.pomegranate.favorite_filter_register
import com.chow.pomegranate.favorite_filter_drop
import com.chow.pomegranate.select_multiple_courses
import com.chow.pomegranate.favorites
import com.chow.pomegranate.filter_courses
import com.chow.pomegranate.foundation_and_required_courses
import com.chow.pomegranate.general_education_courses
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.important_notes
import com.chow.pomegranate.keep_courses
import com.chow.pomegranate.load_again
import com.chow.pomegranate.lottery_round_hint
import com.chow.pomegranate.major_plan_courses
import com.chow.pomegranate.no_favorite_courses
import com.chow.pomegranate.no_matching_courses
import com.chow.pomegranate.no_matching_favorite_courses
import com.chow.pomegranate.no_matching_registered_courses
import com.chow.pomegranate.no_registered_courses
import com.chow.pomegranate.otp_deselect_all
import com.chow.pomegranate.otp_save_failed
import com.chow.pomegranate.otp_select_all
import com.chow.pomegranate.rank_course_preferences
import com.chow.pomegranate.refresh
import com.chow.pomegranate.register_selected_courses
import com.chow.pomegranate.registration_instructions
import com.chow.pomegranate.registration_open_time
import com.chow.pomegranate.registration_round
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.repository.credit
import com.chow.pomegranate.repository.fields
import com.chow.pomegranate.request_save_error
import com.chow.pomegranate.retry
import com.chow.pomegranate.course_search_hint
import com.chow.pomegranate.continue_course_search
import com.chow.pomegranate.course_search_progress
import com.chow.pomegranate.course_search_count
import com.chow.pomegranate.course_filters_required
import com.chow.pomegranate.no_course_matches_yet
import com.chow.pomegranate.quick_course_search
import com.chow.pomegranate.quick_course_search_short
import com.chow.pomegranate.local_course_search_short
import com.chow.pomegranate.server_course_query
import com.chow.pomegranate.ui.component.LocalCourseNameReplacements
import com.chow.pomegranate.clear_search
import com.chow.pomegranate.select_course
import com.chow.pomegranate.select_courses_to_drop
import com.chow.pomegranate.selected_course_count
import com.chow.pomegranate.selected_courses
import com.chow.pomegranate.semester
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.set_selected_course_preferences
import com.chow.pomegranate.course_time_conflict
import com.chow.pomegranate.submitting_courses_compact
import com.chow.pomegranate.timetable
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.login.LoginRoute
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Serializable
enum class CourseOperation { Select, Drop }

@Serializable
data class CourseOperationRoute(
    val operation: CourseOperation, val courseId: String, val courseName: String,
    val category: String = CourseSelectCategory.General.name, val summary: String = "",
    val items: List<CourseCartItem> = emptyList(), val ownerKey: String = ""
) : NavKey

@Serializable
data class CourseInstructionsRoute(val section: StudySection) : NavKey

internal enum class CourseSelectionTab(val label: StringResource) {
    Favorites(Res.string.favorites), Select(Res.string.select_course), Selected(Res.string.selected_courses),
    Timetable(Res.string.timetable), Credits(Res.string.credits), DropLogs(Res.string.course_drop_history)
}

internal val CourseSelectCategory.label: StringResource
    get() = when (this) {
        CourseSelectCategory.Basic -> Res.string.foundation_and_required_courses
        CourseSelectCategory.Optional -> Res.string.elective_courses
        CourseSelectCategory.General -> Res.string.general_education_courses
        CourseSelectCategory.Professional -> Res.string.major_plan_courses
        CourseSelectCategory.CrossGrade -> Res.string.cross_year_courses
        CourseSelectCategory.Interprofessional -> Res.string.cross_major_courses
    }

private val CourseSelectCategory.rawLabel: String
    get() = when (this) {
        CourseSelectCategory.Basic -> "基础与必修课"
        CourseSelectCategory.Optional -> "选修课"
        CourseSelectCategory.General -> "通识课"
        CourseSelectCategory.Professional -> "专业计划课"
        CourseSelectCategory.CrossGrade -> "跨年级"
        CourseSelectCategory.Interprofessional -> "跨专业"
    }

@Composable
internal fun CourseSelectionScreen(viewModel: CourseSelectionViewModel = koinViewModel()) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CourseSelectionContent(viewModel, maxWidth, maxHeight)
    }
}

@Composable
private fun CourseSelectionContent(viewModel: CourseSelectionViewModel, paneWidth: Dp, paneHeight: Dp) {
    val language = LocalAppLanguage.current
    val backStack = LocalBackStack.current
    val state by viewModel.uiState.collectAsState()
    val refreshing by viewModel.isRefreshing.collectAsState()
    val operationNotice by viewModel.operationNotice.collectAsState()
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val feedbackScope = LocalAppCoroutineScope.current ?: scope
    val workspace = viewModel.workspace
    val work by workspace.state.collectAsState()
    val pager =
        rememberPagerState(initialPage = CourseSelectionTab.Select.ordinal) { CourseSelectionTab.entries.size }
    var favoriteFilter by rememberSaveable(work.key) { mutableStateOf(FavoriteFilter.All) }
    var favoriteQuery by rememberSaveable { mutableStateOf("") }
    var selectedQuery by rememberSaveable { mutableStateOf("") }
    var logQuery by rememberSaveable { mutableStateOf("") }
    var isSelecting by rememberSaveable(work.key) { mutableStateOf(false) }
    val favoriteGridState = rememberLazyStaggeredGridState()
    var expandedGroups by rememberSaveable(work.key) { mutableStateOf(emptyList<String>()) }
    val tab = CourseSelectionTab.entries[pager.targetPage]
    val current = state as? CourseSelectionUiState.Success
    val searchable = tab != CourseSelectionTab.Timetable && tab != CourseSelectionTab.Credits
    var searchTabs by rememberSaveable(work.key) { mutableStateOf(emptyList<Int>()) }
    val searching = tab.ordinal in searchTabs
    val waiting = state as? CourseSelectionUiState.Waiting
    val categoryPager = rememberPagerState(
        initialPage = (current?.category ?: CourseSelectCategory.General).ordinal,
    ) { CourseSelectCategory.entries.size }
    // 分页会释放屏幕外的内容。列表位置跟随分类和有效查询，不能放在分页内容里。
    val categoryGrids = CourseSelectCategory.entries.map { category ->
        key(work.key, category, current?.queryFor(category), current?.filtersFor(category)) { rememberLazyStaggeredGridState() }
    }

    val searchGridState = categoryGrids[categoryPager.currentPage]
    val selectedGridState = rememberLazyStaggeredGridState()
    val infoState = rememberLazyGridState()
    val logState = rememberLazyGridState()
    val filterResults = remember(work, favoriteQuery) { work.favoriteResults(favoriteQuery) }
    val selectedSearch = remember(selectedQuery) { CourseKeyword(selectedQuery) }
    // 首次勾选后临时只展示同类操作，清空勾选时恢复用户之前的筛选。
    val pendingAction = if (isSelecting) work.pendingFavoriteAction else null
    val activeFilter = pendingAction ?: favoriteFilter
    val visibleFavorites = filterResults.getValue(activeFilter)
    val favoritesFiltered = favoriteQuery.isNotBlank() || activeFilter != FavoriteFilter.All
    val showEmptyGroups = !favoritesFiltered && work.groups.any { it.members.isEmpty() }
    val sections = remember(work, visibleFavorites) {
        visibleFavorites.groupBy { work.groupByClass[it.favorite.course.id]?.id }
    }
    val visibleGroups = remember(work.groups, sections, showEmptyGroups) {
        work.groups.filter { it.id in sections || showEmptyGroups && it.members.isEmpty() }
    }
    val edits = rememberGroupEdits(workspace, work.key)
    LaunchedEffect(edits.failed) {
        if (edits.failed) snackbar.showSnackbar(language.text(Res.string.request_save_error))
    }
    val showHistory = activeFilter == FavoriteFilter.All && work.archived.isNotEmpty()
    val batchDrop = if (tab == CourseSelectionTab.Selected) true else activeFilter.drop
        ?: visibleFavorites.mapNotNull { it.record.detail.action?.drop }.distinct().singleOrNull()
    val drop = batchDrop == true
    val narrowAppBar = with(LocalDensity.current) {
        val minWidth = if (language == AppLanguage.English) 380.dp else 310.dp
        paneWidth < minWidth * fontScale + if (searchable && !isSelecting) 48.dp else 0.dp
    }
    val minCardWidth = 332.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val scrollControls = paneHeight < 460.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val pending = if (drop) work.pendingDrop else work.pendingSelect
    val batchItems = if (work.expired) emptyList() else when (tab) {
        CourseSelectionTab.Favorites -> visibleFavorites.batchCourses(batchDrop)

        CourseSelectionTab.Selected -> current?.overview?.selectedCourses.orEmpty()
            .filter { selectedSearch.matches(it) }
            .mapNotNull {
                it.record().detail.let { detail ->
                    detail.copy(
                        action = detail.action?.copy(
                            ownerKey = work.key
                        )
                    ).cartItem()
                }
            }

        else -> emptyList()
    }
    fun toggleBatch(items: List<CourseCartItem>, forDrop: Boolean) {
        val selected = (if (forDrop) work.pendingDrop else work.pendingSelect).mapTo(hashSetOf()) { it.id }
        val remove = items.all { it.id in selected }
        for (item in items) {
            if (remove) workspace.removePending(item.id, forDrop)
            else if (item.id !in selected) workspace.togglePending(item, forDrop)
        }
    }
    val allSelected =
        batchItems.isNotEmpty() && batchItems.all { c -> pending.any { it.id == c.id } }

    fun finishSelection() {
        if (work.running) return
        workspace.clearPending(drop)
        isSelecting = false
    }

    fun beginSelection(items: List<CourseCartItem> = emptyList()) {
        if (work.running || work.expired) return
        if (backStack.lastOrNull().studyDetailRoute() != null) backStack.removeLastOrNull()
        workspace.clearPending(false)
        workspace.clearPending(true)
        val forDrop = items.firstOrNull()?.detail?.action?.drop
        isSelecting = true
        if (forDrop != null) items.forEach { workspace.togglePending(it, forDrop) }
    }
    fun submitBatch(items: List<CourseCartItem>, forDrop: Boolean, countLabel: String) {
        if (items.isEmpty() || work.running || work.expired || refreshing) return
        if (items.any { it.detail.action?.drop != forDrop }) return
        when {
            forDrop -> backStack.add(CourseOperationRoute(
                CourseOperation.Drop, "batch", countLabel, items = items, ownerKey = work.key,
            ))
            work.preferenceMode -> {
                if (!isSelecting) {
                    workspace.clearPending(false)
                    workspace.clearPending(true)
                    items.forEach { workspace.togglePending(it, false) }
                }
                backStack.add(CourseBasketRoute(false, work.key))
            }
            else -> submitCourseBasket(workspace, items, feedbackScope, snackbar, language)
        }
    }

    NavigationBackHandler(
        state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
        isBackEnabled = isSelecting && backStack.lastOrNull() == CourseSelectionRoute,
        onBackCompleted = ::finishSelection)
    var selectionPage by rememberSaveable { mutableIntStateOf(pager.settledPage) }
    var selectionOwner by rememberSaveable { mutableStateOf(work.key) }
    LaunchedEffect(pager.settledPage, work.key) {
        if (selectionPage != pager.settledPage || selectionOwner != work.key) {
            isSelecting = false
            workspace.clearPending(false)
            workspace.clearPending(true)
        }
        selectionPage = pager.settledPage
        selectionOwner = work.key
    }
    LaunchedEffect(work.report, work.running, work.expired) {
        if (isSelecting && !work.running && work.report != null && pending.isEmpty()) isSelecting = false
        if (work.expired) isSelecting = false
    }
    ResultEffect<CourseFilterSelection> { selection ->
        val previous = viewModel.uiState.value as? CourseSelectionUiState.Success
        if (previous?.category == selection.category) {
            if (previous.filters == selection.filters) return@ResultEffect
            viewModel.search(filters = selection.filters)
            if (backStack.lastOrNull().studyDetailRoute() != null) backStack.removeLastOrNull()
        }
    }
    LaunchedEffect(categoryPager.settledPage, current?.category, refreshing) {
        val category = CourseSelectCategory.entries[categoryPager.settledPage]
        if (current != null && !refreshing && category != current.category) {
            if (backStack.lastOrNull().studyDetailRoute() != null) backStack.removeLastOrNull()
            viewModel.search(category = category)
        }
    }
    LaunchedEffect(operationNotice, backStack.lastOrNull(), refreshing) {
        operationNotice?.let {
            if (backStack.lastOrNull() == CourseSelectionRoute && !refreshing) {
                viewModel.consumeOperationNotice()
                viewModel.refresh()

            }
        }
    }
    LaunchedEffect(work.key) {
        while (true) {
            workspace.refreshExpiry(); delay(60_000)
        }
    }
    LaunchedEffect(work.preferenceMode, work.key) {
        val value = viewModel.uiState.value as? CourseSelectionUiState.Success
        if (work.preferenceMode && value != null && value.filters.filterFull) viewModel.search(
            filters = value.filters.copy(filterFull = false)
        )
    }
    val currentPage by rememberUpdatedState(current)
    LaunchedEffect(
        pager.settledPage, pager.isScrollInProgress, searchGridState, categoryPager.isScrollInProgress,
        current?.category, refreshing,
    ) {
        if (refreshing || pager.isScrollInProgress || pager.settledPage != CourseSelectionTab.Select.ordinal)
            return@LaunchedEffect
        if (current == null || categoryPager.isScrollInProgress || categoryPager.currentPage != current.category.ordinal)
            return@LaunchedEffect
        // 不把结果数量或加载状态作为重启条件。向上滚动、回到顶部及重新布局都不触发追加。
        snapshotFlow {
            val layout = searchGridState.layoutInfo
            searchGridState.isScrollInProgress && searchGridState.lastScrolledForward &&
                searchGridState.canScrollBackward && layout.totalItemsCount > 0 &&
                (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 5
        }.collect { nearEnd ->
            val page = currentPage
            if (nearEnd && page != null && page.category == current.category) viewModel.continueSearch(page)
        }
    }
    var settledTab by rememberSaveable { mutableIntStateOf(pager.settledPage) }
    LaunchedEffect(pager.settledPage) {
        if (settledTab != pager.settledPage && backStack.lastOrNull()
                .studyDetailRoute() != null
        ) backStack.removeLastOrNull()
        settledTab = pager.settledPage
    }
    LaunchedEffect(
        pager.settledPage,
        current?.overview?.entrance?.id
    ) { if (pager.settledPage == CourseSelectionTab.DropLogs.ordinal) viewModel.loadLogs() }
    LaunchedEffect(pager.settledPage, current?.overview?.entrance?.id, current?.timetable == null) {
        if (pager.settledPage == CourseSelectionTab.Timetable.ordinal) viewModel.loadTimetable()
    }
    LaunchedEffect(current?.notice) {
        if (current?.notice != null) {
            viewModel.consumeNotice()
            feedbackScope.launch { snackbar.showSnackbar(language.text(Res.string.courses_load_failed)) }
        }
    }
    fun keywordFor(page: CourseSelectionTab) = when (page) {
        CourseSelectionTab.Favorites -> favoriteQuery
        CourseSelectionTab.Selected -> selectedQuery
        CourseSelectionTab.DropLogs -> logQuery
        CourseSelectionTab.Select -> current?.query.orEmpty()
        else -> ""
    }
    fun changeKeyword(value: String) {
        when (tab) {
            CourseSelectionTab.Favorites -> {
                favoriteQuery = value
                favoriteGridState.requestScrollToItem(0)
            }
            CourseSelectionTab.Selected -> {
                selectedQuery = value
                selectedGridState.requestScrollToItem(0)
            }
            CourseSelectionTab.DropLogs -> {
                logQuery = value
                logState.requestScrollToItem(0)
                val detail = backStack.lastOrNull().studyDetailRoute()
                if (detail?.id?.startsWith("course-drop:") == true) backStack.removeLastOrNull()
            }
            CourseSelectionTab.Select -> current?.let { viewModel.submitKeyword(it.category, value) }
            else -> Unit
        }
    }
    val favoriteControls: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth()) {
            FlowRow(
                modifier = Modifier.weight(1f).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
            ) {
                for (filter in FavoriteFilter.entries) {
                    val count = filterResults.getValue(filter).size
                    FilterChip(
                        selected = filter == activeFilter,
                        enabled = !work.running && (pendingAction == null || filter == pendingAction),
                        onClick = {
                            if (pendingAction == null) favoriteFilter = filter
                            favoriteGridState.requestScrollToItem(0)
                        },
                        label = { Text(stringResource(filter.label, count)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
            if (!work.expired) NewCourseGroupButton(enabled = !work.running && pendingAction == null) {
                backStack.add(CourseRequestOrderRoute(work.key))
            }
        }
    }
    Scaffold(
        topBar = {
            PomTopAppBar(
                title = {
                    Text(
                        when {
                            !isSelecting -> stringResource(Res.string.registration_title)
                            work.running -> stringResource(Res.string.submitting_courses_compact, work.completed, work.total)
                            else -> stringResource(
                                Res.string.selected_course_count,
                                if (drop) pending.size else work.registrationLimit(pending),
                            )
                        },
                        maxLines = 1,
                        overflow = if (narrowAppBar) TextOverflow.Clip else TextOverflow.Ellipsis,
                        autoSize = if (narrowAppBar) TextAutoSize.StepBased(9.sp, 16.sp) else null,
                        style = if (narrowAppBar) MaterialTheme.typography.titleMedium else LocalTextStyle.current,
                    )
                },
                navigationIcon = {
                    BackIconButton(onClick = {
                        if (isSelecting) finishSelection() else backStack.removeLastOrNull()
                    })
                },
                actions = {
                    if (isSelecting && batchDrop != null) {
                        val toggleLabel = stringResource(if (allSelected) Res.string.otp_deselect_all else Res.string.otp_select_all)
                        val canToggle = !work.running && !refreshing && batchItems.isNotEmpty()
                        val toggleAll = { toggleBatch(batchItems, drop) }
                        if (narrowAppBar) {
                            IconButton(enabled = canToggle, onClick = toggleAll) {
                                Icon(if (allSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll, toggleLabel)
                            }
                        } else TextButton(enabled = canToggle, onClick = toggleAll) { Text(toggleLabel) }
                        val pendingCount = stringResource(Res.string.course_count, pending.size)
                        val canSubmit = pending.isNotEmpty() && !work.running && !work.expired && !refreshing
                        if (drop) {
                            TextButton(
                                enabled = canSubmit,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                onClick = { submitBatch(pending, true, pendingCount) },
                            ) { Text(stringResource(Res.string.drop_course)) }
                        } else IconButton(
                            enabled = canSubmit,
                            onClick = { submitBatch(pending, false, pendingCount) },
                        ) {
                            Icon(
                                Icons.Rounded.Done,
                                stringResource(if (work.preferenceMode) Res.string.set_selected_course_preferences
                                    else Res.string.register_selected_courses),
                            )
                        }
                    } else if (!isSelecting) {
                        if (searchable && current != null) StudySearchButton(searching, keywordFor(tab)) {
                            searchTabs = if (searching) searchTabs - tab.ordinal else searchTabs + tab.ordinal
                        }
                        if (tab == CourseSelectionTab.Favorites) {
                            val canArrange = visibleGroups.size > 1 || visibleFavorites.size > 1 ||
                                visibleGroups.any { !it.automatic && it.members.isNotEmpty() }
                            IconButton(
                                enabled = !work.expired && !work.running && !refreshing && (batchItems.isNotEmpty() || canArrange),
                                onClick = { beginSelection() },
                            ) {
                                Icon(Icons.Rounded.Checklist, stringResource(Res.string.select_multiple_courses))
                            }
                        }
                        if (tab == CourseSelectionTab.Selected && !narrowAppBar) TextButton(
                            enabled = batchItems.isNotEmpty() && !work.running && !refreshing,
                            onClick = { beginSelection() },
                        ) { Text(stringResource(Res.string.select_courses_to_drop), maxLines = 1) }
                        else if (tab == CourseSelectionTab.Selected) IconButton(
                            enabled = batchItems.isNotEmpty() && !work.running && !refreshing,
                            onClick = { beginSelection() },
                        ) {
                            Icon(Icons.Rounded.Checklist, stringResource(Res.string.select_courses_to_drop))
                        }
                        if (current != null) {
                            val instructions = StudySection(
                                "", fields(
                                    stringResource(Res.string.registration_round) to current.overview.entrance.name,
                                    stringResource(Res.string.semester) to current.overview.entrance.semester.toString(),
                                    stringResource(Res.string.registration_open_time) to stringResource(
                                        Res.string.date_range,
                                        current.overview.entrance.startTime,
                                        current.overview.entrance.endTime
                                    ),
                                    stringResource(Res.string.important_notes) to current.overview.credits?.note
                                )
                            )
                            AcademicInfoActions(
                                compact = narrowAppBar,
                                info = stringResource(Res.string.registration_instructions),
                                onInfo = { backStack.add(CourseInstructionsRoute(instructions)) },
                                onRefresh = viewModel::refresh,
                            )
                        } else AcademicRefreshAction(viewModel::refresh)
                    }
                },
                footer = {
                    if (current != null) {
                        CourseSelectionTabs(
                            pager, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1100.dp),
                        )
                        AnimatedToolbarContent(tab) { page ->
                            val open = page.ordinal in searchTabs
                            if (page == CourseSelectionTab.Favorites || page == CourseSelectionTab.Selected ||
                                page == CourseSelectionTab.DropLogs
                            ) {
                                AnimatedStudySearch(
                                    visible = open,
                                    query = keywordFor(page),
                                    onQueryChange = { if (page == tab) changeKeyword(it) },
                                    hasFilters = page == CourseSelectionTab.Favorites,
                                    hint = Res.string.course_search_hint,
                                )
                            }
                            if (page == CourseSelectionTab.Select) {
                                Column {
                                    AnimatedSearchField(open, Modifier.padding(toolbarSearchPadding(hasFilters = true))) {
                                        // 滑动期间继续绑定已选分类，避免输入框随分页切换而失焦。
                                        CourseSearchField(
                                            query = current.query,
                                            enabled = !refreshing,
                                            onQueryChange = { if (page == tab && open) changeKeyword(it) },
                                            quickSearch = current.quickSearch,
                                            compact = paneWidth < 358.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
                                            onSearch = { viewModel.submitKeyword(current.category, current.query, retry = true) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        CourseTabStrip(
                                            count = CourseSelectCategory.entries.size,
                                            selected = categoryPager.currentPage,
                                            modifier = Modifier.weight(1f),
                                            spacing = 8.dp,
                                        ) { index, active ->
                                            FilterChip(
                                                selected = active,
                                                onClick = { scope.launch { categoryPager.animateScrollToPage(index) } },
                                                label = { Text(stringResource(CourseSelectCategory.entries[index].label)) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                                ),
                                            )
                                        }
                                        AnimatedVisibility(
                                            visible = current.category.supportsCourseFilters,
                                            enter = expandHorizontally(tween(180), expandFrom = Alignment.End) + fadeIn(tween(150)),
                                            exit = shrinkHorizontally(tween(180), shrinkTowards = Alignment.End) + fadeOut(tween(150)),
                                        ) {
                                            FilledTonalIconButton(
                                                modifier = Modifier.padding(end = 12.dp),
                                                enabled = !refreshing,
                                                onClick = {
                                                    // 拖动中或按钮退出时，不打开上一分类的筛选页。
                                                    if (!current.category.supportsCourseFilters || categoryPager.isScrollInProgress ||
                                                        categoryPager.currentPage != current.category.ordinal
                                                    ) return@FilledTonalIconButton
                                                    backStack.add(
                                                        CourseFiltersRoute(
                                                            current.category, current.filters, work.preferenceMode,
                                                        )
                                                    )
                                                },
                                            ) {
                                                Icon(Icons.Rounded.Tune, stringResource(Res.string.filter_courses))
                                            }
                                        }
                                    }
                                    val active = current.filters
                                    val submitted = current.serverFilters.serverQuery(LocalCourseNameReplacements.current)
                                    val summary = listOfNotNull(
                                        if (active.hasConditions) active.summary(current.category) else null,
                                        if (current.quickSearch && submitted != current.query.trim())
                                            stringResource(Res.string.server_course_query, submitted) else null,
                                    )
                                    if (summary.isNotEmpty()) Text(
                                        summary.joinToString(" · "),
                                        Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp),
                                        maxLines = if (scrollControls) 1 else 3,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (page == CourseSelectionTab.Favorites && !scrollControls) {
                                // 与课程卡片采用相同的列宽，分屏和桌面端保持左边缘对齐。
                                val width = with(LocalDensity.current) {
                                    val gap = 10.dp.roundToPx()
                                    val available = (minOf(paneWidth, 1100.dp) - 32.dp).roundToPx().coerceAtLeast(1)
                                    val columns = cardWidths(available, gap, minCardWidth.roundToPx())
                                    (columns.sum() + gap * (columns.size - 1)).toDp()
                                }
                                Column(Modifier.align(Alignment.CenterHorizontally).width(width)) {
                                    favoriteControls()
                                }
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            when (tab) {
                CourseSelectionTab.Favorites -> BackToTopButton(favoriteGridState)
                CourseSelectionTab.Select -> BackToTopButton(searchGridState)
                CourseSelectionTab.Selected -> BackToTopButton(selectedGridState)
                CourseSelectionTab.Credits -> BackToTopButton(infoState)
                CourseSelectionTab.DropLogs -> BackToTopButton(logState)
                CourseSelectionTab.Timetable -> Unit
            }
        }) { padding ->
        PomPullToRefreshBox(
            refreshing && (current != null || waiting != null && waiting.nextRound == null),
            viewModel::refresh,
            contentPadding = padding,
            enabled = waiting != null || current != null && tab != CourseSelectionTab.Timetable
        ) {
            when (val value = state) {
                CourseSelectionUiState.Loading -> LoadingContent(contentPadding = padding)
                CourseSelectionUiState.NotLoggedIn -> NotLoggedInContent(onLogin = {
                    backStack.add(
                        LoginRoute
                    )
                }, contentPadding = padding)

                is CourseSelectionUiState.LoginFailed -> ErrorContent(
                    message = stringResource(Res.string.course_auto_login_failed),
                    contentPadding = padding,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(value.reason), textAlign = TextAlign.Center)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(onClick = viewModel::refresh) { Text(stringResource(Res.string.course_retry_login)) }
                            Button(onClick = { backStack.add(LoginRoute) }) { Text(stringResource(Res.string.course_go_to_login)) }
                        }
                    }
                }

                is CourseSelectionUiState.Waiting -> CourseOpening(
                    value, backStack.lastOrNull() == CourseSelectionRoute, padding, viewModel::checkOpening,
                )

                is CourseSelectionUiState.Error -> ErrorContent(value.throwable, contentPadding = padding) {
                    FilledTonalButton(onClick = viewModel::refresh) { Text(stringResource(Res.string.retry)) }
                }

                is CourseSelectionUiState.Success -> HorizontalPager(
                    pager,
                    Modifier.fillMaxSize().padding(padding.withoutBottom()),
                    verticalAlignment = Alignment.Top
                ) { page ->
                    val tab = CourseSelectionTab.entries[page]
                    Column(Modifier.fillMaxSize()) {
                        if (tab == CourseSelectionTab.Timetable) {
                            CourseSelectionTimetableContent(
                                value,
                                work,
                                padding.calculateBottomPadding(),
                                viewModel::loadTimetable
                            )
                        } else if (tab == CourseSelectionTab.Credits) {
                            val credits = value.overview.credits
                            when {
                                credits != null -> CourseCreditsContent(credits, infoState, padding.calculateBottomPadding())
                                value.creditsFailed -> CoursePageError(onRetry = viewModel::loadCredits)
                                else -> LoadingContent()
                            }
                        } else if (tab == CourseSelectionTab.Selected && value.overview.selectedCourses == null) {
                            if (value.selectedFailed) CoursePageError(onRetry = viewModel::loadSelected)
                            else LoadingContent()
                        } else if (tab == CourseSelectionTab.DropLogs) {
                            CourseDropLogsContent(
                                value,
                                logState,
                                padding.calculateBottomPadding(),
                                query = logQuery,
                                onRetry = viewModel::loadLogs
                            )
                        } else {
                            val courseList: @Composable (CourseSelectionUiState.Success, LazyStaggeredGridState) -> Unit = { pageValue, gridState ->
                                val candidates = when (tab) {
                                    CourseSelectionTab.Select -> pageValue.searchResults.map {
                                        FavoriteCourse(it, pageValue.category.name)
                                    }
                                    else -> emptyList()
                                }
                                val selectedCourses = if (tab == CourseSelectionTab.Selected) {
                                    pageValue.overview.selectedCourses.orEmpty().filter {
                                        selectedSearch.matches(it) && (!isSelecting || !work.expired && it.id.isNotBlank())
                                    }
                                } else null
                                val records = when {
                                    selectedCourses != null -> selectedCourses.map { it.record().inWorkspace(work) }
                                    tab == CourseSelectionTab.Favorites -> visibleFavorites.map { it.record }
                                    else -> candidates.map { it.record(work) }
                                }
                                val expansions = if (tab == CourseSelectionTab.Favorites) {
                                    visibleGroups.associate { group ->
                                        group.id to key(group.id) {
                                            updateTransition(group.id in expandedGroups, label = "Favorite group")
                                        }
                                    }
                                } else emptyMap()
                                val drag = if (tab == CourseSelectionTab.Favorites && isSelecting && !work.expired) {
                                    remember(work, visibleGroups, sections) {
                                        FavoriteGroupDrag(work, visibleGroups, sections) { edits.busy }
                                    }
                                } else null
                                val gestures = if (drag != null && !edits.busy && !refreshing && !work.running && !work.expired) {
                                    drag.gestures(gridState, edits::move)
                                } else Modifier
                                Box(Modifier.fillMaxSize().then(gestures), contentAlignment = Alignment.TopCenter) {
                                    if (tab == CourseSelectionTab.Select && records.isEmpty() && pageValue.isSearching) LoadingContent()
                                    else if (tab == CourseSelectionTab.Select && records.isEmpty() && pageValue.appendError) {
                                        CoursePageError(stringResource(Res.string.course_search_failed)) {
                                            viewModel.continueSearch(pageValue, retry = true)
                                        }
                                    }
                                    else if (tab == CourseSelectionTab.Select && records.isEmpty() &&
                                        (pageValue.needsFilters || pageValue.hasMore)
                                    ) {
                                        EmptyContent(
                                            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
                                            message = stringResource(
                                                if (pageValue.needsFilters) Res.string.course_filters_required else Res.string.no_course_matches_yet
                                            ),
                                        ) {
                                            if (pageValue.needsFilters) FilledTonalButton(onClick = {
                                                backStack.add(CourseFiltersRoute(pageValue.category, pageValue.filters, work.preferenceMode))
                                            }) { Text(stringResource(Res.string.filter_courses)) }
                                            else {
                                                CourseSearchProgressText(pageValue)
                                                FilledTonalButton(onClick = { viewModel.continueSearch(pageValue) }) {
                                                    Text(stringResource(Res.string.continue_course_search))
                                                }
                                            }
                                        }
                                    }
                                    else if (records.isEmpty() && !(tab == CourseSelectionTab.Favorites && (showHistory || showEmptyGroups || scrollControls))) {
                                        val selected = tab == CourseSelectionTab.Selected
                                        val favorites = tab == CourseSelectionTab.Favorites
                                        val filtered = when {
                                            selected -> selectedQuery.isNotBlank()
                                            favorites -> favoritesFiltered
                                            else -> true
                                        }
                                        val label = when {
                                            selected -> if (filtered) Res.string.no_matching_registered_courses else Res.string.no_registered_courses
                                            favorites -> if (filtered) Res.string.no_matching_favorite_courses else Res.string.no_favorite_courses
                                            else -> Res.string.no_matching_courses
                                        }
                                        EmptyContent(
                                            message = stringResource(label),
                                            icon = when {
                                                filtered -> Icons.TwoTone.SearchOff
                                                favorites -> Icons.TwoTone.FavoriteBorder
                                                else -> Icons.TwoTone.Inbox
                                            },
                                            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
                                        )
                                    }
                                    else AnimatedStaggeredCardGrid(
                                        minWidth = minCardWidth,
                                        modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize(),
                                        state = gridState,
                                        contentPadding = PaddingValues(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = when {
                                                tab != CourseSelectionTab.Favorites -> ToolbarContentSpacing
                                                scrollControls || records.isNotEmpty() -> 0.dp
                                                else -> ToolbarContentSpacing
                                            },
                                            bottom = 16.dp + padding.calculateBottomPadding()
                                        ),
                                        verticalItemSpacing = 8.dp,
                                        gap = 10.dp,
                                        expansions = expansions.values,
                                    ) {
                                        if (tab == CourseSelectionTab.Favorites && scrollControls) {
                                            item(key = "favorite-controls", span = StaggeredGridItemSpan.FullLine) {
                                                favoriteControls()
                                            }
                                            if (records.isEmpty() && !showHistory && !showEmptyGroups) item(span = StaggeredGridItemSpan.FullLine) {
                                                EmptyMessage(
                                                    message = stringResource(
                                                        if (favoritesFiltered) Res.string.no_matching_favorite_courses else Res.string.no_favorite_courses
                                                    ),
                                                    icon = if (favoritesFiltered) Icons.TwoTone.SearchOff else Icons.TwoTone.FavoriteBorder,
                                                )
                                            }
                                        }
                                        if (!selectedCourses.isNullOrEmpty() && (work.expired || selectedCourses.all { it.id.isBlank() })) {
                                            item(span = StaggeredGridItemSpan.FullLine) {
                                                Text(
                                                    stringResource(if (work.expired) Res.string.course_round_ended else Res.string.drop_action_missing),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        if (tab == CourseSelectionTab.Favorites && records.isNotEmpty()) {
                                            item(span = StaggeredGridItemSpan.FullLine) {
                                                FavoriteListHeader(
                                                    work, activeFilter, visibleFavorites, selecting = isSelecting,
                                                    enabled = !refreshing && !pager.isScrollInProgress,
                                                    onSubmit = ::submitBatch,
                                                )
                                            }
                                        }
                                        val card: @Composable (FavoriteCourse?, SelectedCourse?, StudyRecord) -> Unit = { source, selected, record ->
                                            SelectionCourseCard(
                                                record,
                                                work,
                                                enabled = !refreshing && !work.running,
                                                source = source,
                                                drag = drag,
                                                group = if (tab == CourseSelectionTab.Favorites) work.groupByClass[source?.course?.id] else null,
                                                selectedCourse = selected,
                                                selecting = isSelecting && tab != CourseSelectionTab.Select,
                                                canSelect = tab != CourseSelectionTab.Select && record.detail.action?.let {
                                                    !isSelecting || batchDrop == null || it.drop == batchDrop
                                                } == true,
                                                onStartSelection = {
                                                    record.detail.cartItem()?.let { beginSelection(listOf(it)) }
                                                },
                                                onToggleSelection = {
                                                    record.detail.cartItem()
                                                        ?.let { workspace.togglePending(it, record.detail.action?.drop == true) }
                                                },
                                                onDetail = {
                                                    val favorite = source ?: work.favorites.singleOrNull {
                                                        it.course.id == selected?.id
                                                    }
                                                    val target = favorite?.takeUnless { work.expired }?.let {
                                                        CourseFavoriteTarget(
                                                            work.key, it.course, CourseSelectCategory.valueOf(it.category)
                                                        )
                                                    }
                                                    backStack.openAdaptiveStudyDetail(record.detail, favoriteTarget = target)
                                                },
                                                onAction = {
                                                    performCourseAction(
                                                        record.detail,
                                                        workspace,
                                                        backStack,
                                                        feedbackScope,
                                                        snackbar,
                                                        language,
                                                    )
                                                })
                                        }
                                        if (tab == CourseSelectionTab.Favorites && work.groups.isNotEmpty()) {
                                            for (group in drag?.groups ?: visibleGroups) {
                                                val rows = sections[group.id].orEmpty()
                                                val expanded = group.id in expandedGroups
                                                item(key = group.id, span = StaggeredGridItemSpan.FullLine) {
                                                    FavoriteGroupHeader(
                                                        group, rows, work, enabled = !refreshing && !work.running,
                                                        drag = drag,
                                                        selecting = isSelecting, expanded = expanded,
                                                        onExpand = {
                                                            expandedGroups = if (expanded) expandedGroups - group.id
                                                                else expandedGroups + group.id
                                                        },
                                                        onAdd = {
                                                            if (!edits.busy) backStack.add(CourseGroupPickerRoute(work.key, group.id))
                                                        },
                                                        onEdit = {
                                                            if (!edits.busy) backStack.add(CourseRequestOrderRoute(work.key, group.id))
                                                        },
                                                        onToggle = { items ->
                                                            if (!edits.busy) {
                                                                if (isSelecting) toggleBatch(items, false) else beginSelection(items)
                                                            }
                                                        },
                                                    )
                                                }
                                                favoriteGroupMembers(group.id, expansions.getValue(group.id), rows, drag) {
                                                    card(it.favorite, null, it.record)
                                                }
                                            }
                                            val ungrouped = drag?.rows(null) ?: sections[null].orEmpty()
                                            val canRemove = drag != null && visibleGroups.any {
                                                !it.automatic && it.id in expandedGroups && it.members.isNotEmpty()
                                            }
                                            if (ungrouped.isNotEmpty() || canRemove) {
                                                item(key = "ungrouped", span = StaggeredGridItemSpan.FullLine) {
                                                    if (drag != null) drag.UngroupedHeader() else Text(
                                                        stringResource(Res.string.choice_ungrouped),
                                                        Modifier.padding(vertical = 8.dp),
                                                        style = MaterialTheme.typography.titleMedium,
                                                    )
                                                }
                                                items(ungrouped, key = { it.favorite.key }) { card(it.favorite, null, it.record) }
                                            }
                                        } else if (tab == CourseSelectionTab.Favorites) {
                                            items(drag?.rows(null) ?: visibleFavorites, key = { it.favorite.key }) {
                                                card(it.favorite, null, it.record)
                                            }
                                        } else {
                                            itemsIndexed(records, key = { index, record ->
                                                if (selectedCourses?.get(index)?.id?.isBlank() == true) "$index:${record.id}"
                                                else record.id
                                            }) { index, record ->
                                                card(candidates.getOrNull(index), selectedCourses?.get(index), record)
                                            }
                                        }
                                        if (tab == CourseSelectionTab.Favorites && showHistory) {
                                            item(span = StaggeredGridItemSpan.FullLine) {
                                                FavoriteHistoryHeader(workspace, work)
                                            }
                                            items(
                                                work.archived,
                                                key = { "${it.scope.key}:${it.favorite.key}" }) {
                                                ArchivedFavoriteCard(
                                                    it
                                                )
                                            }
                                        }
                                        if (tab == CourseSelectionTab.Select && pageValue.hasMore) item(span = StaggeredGridItemSpan.FullLine) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(top = 8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                            ) {
                                                CourseSearchProgressText(pageValue)
                                                if (pageValue.isSearching) {
                                                    Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                                                        PomLoadingIndicator(size = InlineLoadingIndicatorSize)
                                                    }
                                                } else {
                                                    TextButton(
                                                        onClick = { viewModel.continueSearch(pageValue, retry = pageValue.appendError) },
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) {
                                                        Text(stringResource(if (pageValue.appendError) Res.string.load_again else Res.string.continue_course_search))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    drag?.Preview(gridState, padding.calculateBottomPadding())
                                }
                            }
                            if (tab == CourseSelectionTab.Select) {
                                HorizontalPager(
                                    state = categoryPager,
                                    modifier = Modifier.fillMaxSize(),
                                    key = { CourseSelectCategory.entries[it].name },
                                    verticalAlignment = Alignment.Top,
                                ) { index ->
                                    val category = CourseSelectCategory.entries[index]
                                    val pageValue = viewModel.categoryPage(value, category)
                                    courseList(pageValue, categoryGrids[index])
                                }
                            } else {
                                courseList(value, if (tab == CourseSelectionTab.Selected) selectedGridState else favoriteGridState)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseSearchProgressText(page: CourseSelectionUiState.Success) {
    val (searched, total) = page.searchProgress
    if (searched == 0) return
    Text(
        text = if (total == null) stringResource(Res.string.course_search_count, searched)
        else stringResource(Res.string.course_search_progress, searched, total),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun CoursePageError(
    message: String = stringResource(Res.string.course_selection_load_failed),
    onRetry: () -> Unit,
) {
    ErrorContent(message) {
        FilledTonalButton(onClick = onRetry) { Text(stringResource(Res.string.retry)) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CourseSelectionTabs(pager: PagerState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    val motion = MaterialTheme.motionScheme
    Box(modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.BottomStart) {
        CourseTabStrip(CourseSelectionTab.entries.size, pager.targetPage, state = state) { index, active ->
            Tab(
                selected = active,
                onClick = { scope.launch { pager.animateScrollToPage(index, animationSpec = motion.fastSpatialSpec()) } },
                modifier = Modifier.widthIn(min = 90.dp),
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = {
                    Text(
                        stringResource(CourseSelectionTab.entries[index].label),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                    )
                },
            )
        }
        // 一个指示条跟随分页偏移。标签宽度按实际布局计算，横向滚动时也能对齐。
        TabRowDefaults.PrimaryIndicator(
            width = 24.dp,
            modifier = Modifier.offset {
                val layout = state.layoutInfo
                val items = layout.visibleItemsInfo
                fun center(index: Int): Float {
                    val item = items.firstOrNull { it.index == index }
                        ?: return if (index < state.firstVisibleItemIndex) -24.dp.toPx()
                        else layout.viewportSize.width + 24.dp.toPx()
                    return item.offset - layout.viewportStartOffset + item.size / 2f
                }
                val page = pager.currentPage
                val fraction = pager.currentPageOffsetFraction
                val from = center(page)
                val to = center(if (fraction < 0) page - 1 else page + 1)
                val x = from + (to - from) * abs(fraction) - 12.dp.toPx()
                IntOffset(x.roundToInt(), 0)
            },
        )
    }
}

/** 标签栏只补齐被裁掉的部分。自动居中的滚动动画会拦截连续点击的第二次按下。 */
@Composable
private fun CourseTabStrip(
    count: Int,
    selected: Int,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    state: LazyListState = rememberLazyListState(),
    content: @Composable (Int, Boolean) -> Unit,
) {
    val width by remember { derivedStateOf { state.layoutInfo.viewportSize.width } }
    LaunchedEffect(selected, width) {
        if (width == 0) return@LaunchedEffect
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == selected }
        if (item == null) {
            state.scrollToItem(selected)
        } else {
            val start = item.offset - layout.viewportStartOffset
            val end = item.offset + item.size - layout.viewportEndOffset
            if (start < 0) state.scrollBy(start.toFloat())
            else if (end > 0) state.scrollBy(end.toFloat())
        }
    }
    AnimatedLazyRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
    ) {
        items(count) { index -> content(index, selected == index) }
    }
}

@Composable
internal fun CourseInstructionsSheet(route: CourseInstructionsRoute) {
    val language = LocalAppLanguage.current
    val backStack = LocalBackStack.current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(Res.string.registration_instructions),
            style = MaterialTheme.typography.titleLarge
        )
        val workspace = org.koin.compose.koinInject<CourseSelectionWorkspace>()
        val work by workspace.state.collectAsState()
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(Res.string.rank_course_preferences),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        stringResource(Res.string.lottery_round_hint, stringResource(Res.string.select_course)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
                Switch(work.preferenceMode, { checked ->
                    scope.launch {
                        try {
                            workspace.setPreferenceMode(checked)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            workspace.showError(
                                language.academicError(failure, Res.string.otp_save_failed)
                            )
                        }
                    }
                }, enabled = !work.running && work.key.isNotEmpty())
            }
        }
        work.error?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        StudySectionContent(route.section)
    }
}

@Composable
internal fun courseStatusText(status: String): String =
    if (status.startsWith("余 ")) stringResource(Res.string.quota_remaining, status.removePrefix("余 "))
    else studyLabel(status)

@Composable
internal fun SelectionCourseCard(
    record: StudyRecord,
    work: CourseWorkspaceState,
    enabled: Boolean,
    source: FavoriteCourse?,
    drag: FavoriteGroupDrag?,
    group: CourseGroup?,
    selectedCourse: SelectedCourse?,
    selecting: Boolean,
    canSelect: Boolean,
    onStartSelection: () -> Unit,
    onToggleSelection: () -> Unit,
    onDetail: () -> Unit,
    onAction: () -> Unit
) {
    val course = source?.course
    val action = record.detail.action
    val row = if (drag != null && source != null) drag.course(source) else null
    val draggable = row?.takeIf { it.canDrag }
    val rank = course?.let { if (drag != null) drag.rank(it.id) else group?.rank(it.id) }
    val showCheckbox = selecting && canSelect
    val selected = isStudyTwoPane() &&
        LocalBackStack.current.lastOrNull().studyDetailRoute()?.id == record.id
    val item = record.detail.cartItem()
    val queued =
        item?.let { c ->
            if (action?.drop == true) work.pendingDrop.any { it.id == c.id }
            else work.pendingSelect.any { it.id == c.id && it.category == c.category }
        } == true
    FavoriteDragCard(drag, row) { destination, floating ->
        ExpressiveActionCard(
            onClick = {
                if (selecting) {
                    if (canSelect && enabled) onToggleSelection()
                } else onDetail()
            },
            onLongClick = if (drag == null && canSelect && enabled) {
                { if (selecting) onToggleSelection() else onStartSelection() }
            } else null,
            modifier = destination.semantics { if (showCheckbox) this.selected = queued },
            selected = if (selecting) showCheckbox && queued && source == null else selected
        ) { _ ->
            val palette = MaterialTheme.colorScheme
            val favorite = work.favorites.any {
                if (source != null) it.key == source.key else it.course.id == selectedCourse?.id
            }
            val status = record.value.takeIf { it.isNotBlank() }?.let { courseStatusText(it) }
            val credits = course?.credits ?: selectedCourse?.credits
            val actionResource = when {
                selecting || drag != null -> null
                selectedCourse != null || action?.drop == true -> Res.string.drop_course
                action == null || group != null -> null
                else -> Res.string.select_course
            }
            val actionLabel = actionResource?.let { stringResource(it) }
            val actions: @Composable () -> Unit = {
                if (showCheckbox) Checkbox(
                    checked = queued,
                    onCheckedChange = { onToggleSelection() },
                    enabled = enabled,
                )
                if (actionLabel != null) FilledTonalButton(
                    onClick = onAction,
                    enabled = enabled && action != null,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    colors = if (action?.drop == true) ButtonDefaults.filledTonalButtonColors(
                        containerColor = palette.errorContainer,
                        contentColor = palette.onErrorContainer,
                    ) else ButtonDefaults.filledTonalButtonColors(),
                ) {
                    val description = if (work.preferenceMode && actionResource == Res.string.select_course) {
                        stringResource(Res.string.submit_preferences)
                    } else actionLabel
                    Text(actionLabel, Modifier.clearAndSetSemantics { contentDescription = description })
                }
            }
            val badges: @Composable () -> Unit = {
                if (credits != null) CourseCreditBadge(credit(credits))
                if (status != null) Text(
                    status, style = MaterialTheme.typography.labelMedium,
                    color = when {
                        action?.drop == true -> palette.tertiary
                        action != null -> palette.primary
                        else -> palette.onSurfaceVariant
                    },
                )
            }
            val title = record.title
            val titleStyle = MaterialTheme.typography.titleMedium
            val measurer = rememberTextMeasurer(cacheSize = 2)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val density = LocalDensity.current
                val scale = density.fontScale.coerceAtLeast(1f)
                // 标题在按钮旁放不下时让它使用整行，底部让学分和操作并排。
                val inset = when {
                    draggable != null -> 50.dp
                    favorite -> 23.dp
                    else -> 14.dp
                }
                val buttonStyle = MaterialTheme.typography.labelLarge
                val wrapActions = actionLabel != null && with(density) {
                    val labelWidth = measurer.measure(actionLabel, buttonStyle, softWrap = false).size.width.toDp()
                    val buttonWidth = maxOf(ButtonDefaults.MinWidth, labelWidth + 24.dp)
                    val available = maxWidth - inset - 14.dp - buttonWidth
                    available < 176.dp * scale ||
                        measurer.measure(title, titleStyle, softWrap = false).size.width > available.roundToPx()
                }
                if (drag != null && draggable != null) {
                    Box(Modifier.align(Alignment.CenterStart)) { drag.Handle(draggable, floating) }
                } else if (favorite) Icon(
                    Icons.Rounded.Star, stringResource(Res.string.favorites),
                    Modifier.align(Alignment.TopStart)
                        .background(palette.tertiary, RoundedCornerShape(bottomEnd = 10.dp))
                        .padding(start = 5.dp, top = 4.dp, end = 3.dp, bottom = 2.dp)
                        .size(12.dp),
                    tint = palette.onTertiary,
                )
                Column(Modifier.padding(start = inset, end = 10.dp, top = 6.dp, bottom = 6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (course != null && rank != null) {
                                    val label = if (course.id in work.filledChoiceIds && action == null) {
                                        stringResource(Res.string.choice_full_label)
                                    } else stringResource(Res.string.choice_rank, rank + 1)
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.primary,
                                    )
                                }
                                Text(title, style = titleStyle)
                                if (!wrapActions) badges()
                            }
                            CourseCardMetadata(
                                teacher = selectedCourse?.teacher ?: course?.teacher.orEmpty(),
                                schedule = record.supporting,
                                classroom = selectedCourse?.classroom ?: course?.classroom,
                                schedules = course?.schedules,
                            )
                        }
                        if (!wrapActions) actions()
                    }
                    record.courseConflict?.let {
                        Text(courseConflictText(it), style = MaterialTheme.typography.bodySmall, color = palette.error)
                    }
                    if (wrapActions) Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FlowRow(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) { badges() }
                        actions()
                    }
                }
            }
        }
    }
}

private val simpleScheduleLine = Regex(
    """(\d+(?:[-–]\d+)?)\s*([单双]?)周\s*星期([一二三四五六日天])\s*(\d+(?:[-–]\d+)?)节""",
)

private val courseLineBreak = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

internal fun String.courseLines() = replace(courseLineBreak, "\n").replace("&nbsp;", " ").trim()

@Composable
internal fun courseConflictText(value: String): String =
    if (value == COURSE_TIME_CONFLICT) stringResource(Res.string.course_time_conflict) else value

/** 只翻译可识别的周、星期和节次单位，不重排、合并课次或改写教务备注。 */
@Composable
internal fun courseTimeText(value: String): String {
    val text = remember(value) { value.courseLines() }
    if (LocalAppLanguage.current == AppLanguage.SimplifiedChinese) return text
    return text.lines().map { line ->
        val match = simpleScheduleLine.matchEntire(line.trim()) ?: return@map line
        val (weeks, parity, day, periods) = match.destructured
        courseTimeSlot(weeks, parity, "一二三四五六日".indexOf(day.replace('天', '日')), periods)
    }.joinToString("\n")
}

@Composable
private fun courseTimeSlot(weeks: String, parity: String, dayIndex: Int, periods: String): String {
    val weekdays = if (LocalAppLanguage.current == AppLanguage.English) Res.array.days_of_week_abbr else Res.array.days_of_week
    val day = stringArrayResource(weekdays).getOrNull(dayIndex).orEmpty()
    val weekLabel = when (parity) {
        "单" -> Res.string.selected_course_odd_weeks
        "双" -> Res.string.selected_course_even_weeks
        else -> Res.string.selected_course_weeks
    }
    val weekText = if (weeks.lastOrNull()?.isDigit() == true) stringResource(weekLabel, weeks) else weeks
    return stringResource(Res.string.selected_course_slot, weekText, day, periods).trim()
}

/** 卡片和详情保留教务原文的周次、分段和顺序。仅在缺少原文时使用结构化课次。 */
@Composable
internal fun courseCardLines(
    teacher: String,
    schedule: String,
    classroom: String?,
    schedules: List<SelectableCourse.ClassSchedule>? = null,
): List<String> {
    val separator = if (LocalAppLanguage.current == AppLanguage.English) ", " else "、"
    val raw = remember(schedule) { schedule.courseLines().lines().map(String::trim).filter(String::isNotBlank) }
    val fallback = schedules.orEmpty().takeIf { raw.isEmpty() }.orEmpty()
    val times = if (fallback.isEmpty()) raw.map { courseTimeText(it) } else fallback.map { item ->
        val week = item.weekRange.trim().removeSuffix("周")
        val parity = week.takeLast(1).takeIf { it == "单" || it == "双" }.orEmpty()
        courseTimeSlot(week.removeSuffix(parity), parity, item.dayOfWeek - 1, item.sections.trim().removeSuffix("节"))
    }
    val rooms = remember(classroom, fallback) {
        classroom.orEmpty().courseLines().selectionRooms().ifEmpty {
            fallback.map { it.classroom.trim() }.filter { it.isNotBlank() && it != "&nbsp;" }
        }
    }
    val locations = rooms.distinct()
    val paired = rooms.size == times.size && (times.size == 1 || locations.size > 1) &&
        raw.all { it.isSingleMeetingLine() }
    return buildList {
        if (teacher.isNotBlank()) add(teacher)
        times.forEachIndexed { index, time -> add(if (paired) "$time · ${rooms[index]}" else time) }
        if (!paired && locations.isNotEmpty()) add(locations.joinToString(separator))
    }
}

@Composable
internal fun CourseCardMetadata(
    teacher: String,
    schedule: String,
    classroom: String?,
    schedules: List<SelectableCourse.ClassSchedule>? = null,
) {
    val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
    for (line in courseCardLines(teacher, schedule, classroom, schedules)) {
        Text(line, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun StudyRecord.inWorkspace(work: CourseWorkspaceState): StudyRecord =
    copy(detail = detail.copy(action = if (work.expired) null else detail.action?.copy(ownerKey = work.key)))

internal enum class FavoriteFilter(val label: StringResource, val drop: Boolean?) {
    All(Res.string.favorite_filter_all, null),
    Register(Res.string.favorite_filter_register, false),
    Drop(Res.string.favorite_filter_drop, true),
}

internal val CourseWorkspaceState.pendingFavoriteAction: FavoriteFilter?
    get() = when {
        pendingDrop.isNotEmpty() -> FavoriteFilter.Drop
        pendingSelect.isNotEmpty() -> FavoriteFilter.Register
        else -> null
    }

internal val StudyRecord.courseConflict: String?
    get() = detail.sections.firstNotNullOfOrNull { section ->
        section.fields.firstOrNull { it.label == "冲突说明" }?.value
    }?.takeIf(String::isNotBlank)

internal data class FavoriteRow(val favorite: FavoriteCourse, val record: StudyRecord)

internal fun CourseWorkspaceState.favoriteResults(query: String): Map<FavoriteFilter, List<FavoriteRow>> {
    val keyword = CourseKeyword(query)
    val conflicts = selectedCourses?.let(::FavoriteConflicts)
    val matched = favorites.filter {
        keyword.matches(it.course) || keyword.matches(listOfNotNull(groupByClass[it.course.id]?.name))
    }
    val byClass = matched.groupBy { it.course.id }
    val ordered = groups.flatMap { group -> group.members.flatMap { byClass[it].orEmpty() } } +
        matched.filterNot { it.course.id in groupByClass }
    val rows = ordered.map { favorite ->
        val course = conflicts?.resolve(favorite.course) ?: favorite.course
        val displayed = favorite.copy(course = course)
        FavoriteRow(favorite, displayed.record(this))
    }
    return mapOf(
        FavoriteFilter.All to rows,
        FavoriteFilter.Register to rows.filter { it.record.detail.action?.drop == false },
        FavoriteFilter.Drop to rows.filter { it.record.detail.action?.drop == true },
    )
}

internal fun List<FavoriteRow>.batchCourses(drop: Boolean? = null) =
    filter { drop == null || it.record.detail.action?.drop == drop }
        .mapNotNull { it.record.detail.cartItem() }
        .distinctBy { it.id }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewCourseGroupButton(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(Res.string.choice_new)
    PomTooltipBox(tooltip = { PlainTooltip { Text(label) } }) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(Icons.Rounded.CreateNewFolder, label)
        }
    }
}

// 共用分组的过渡，收起后再移除各个网格项，保留每张卡片的拖动落点。
internal fun AnimatedStaggeredScope.favoriteGroupMembers(
    groupId: String,
    expansion: Transition<Boolean>,
    rows: List<FavoriteRow>,
    drag: FavoriteGroupDrag?,
    card: @Composable (FavoriteRow) -> Unit,
) {
    if (!expansion.currentState && !expansion.targetState && !expansion.isRunning) return
    items(drag?.rows(groupId) ?: rows, key = { it.favorite.key }, expansion = expansion, content = card)
    // 拖出时给原组保留一个卡位，避免少一行后未分组区域上移，改变指针下的落点。
    drag?.vacancyHeight(groupId)?.let { height ->
        item(key = "vacancy:$groupId") { Spacer(Modifier.height(height)) }
    }
}

@Composable
internal fun FavoriteGroupHeader(
    group: CourseGroup,
    rows: List<FavoriteRow>,
    work: CourseWorkspaceState,
    enabled: Boolean,
    selecting: Boolean,
    expanded: Boolean,
    onExpand: () -> Unit,
    onAdd: () -> Unit,
    onEdit: () -> Unit,
    onToggle: (List<CourseCartItem>) -> Unit,
    drag: FavoriteGroupDrag? = null,
) {
    val items = rows.batchCourses(drop = false)
    val filled = group.members.any { it in work.filledChoiceIds }
    val canEdit = enabled && (!selecting || work.pendingFavoriteAction == null)
    val showCheckbox = items.isNotEmpty() && !work.expired && (!selecting || work.pendingDrop.isEmpty())
    val checked = if (selecting) items.count { item -> work.pendingSelect.any { it.id == item.id } } else 0
    val state = when (checked) {
        0 -> ToggleableState.Off
        items.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    val header = drag?.header(group)
    val targeted = drag?.target == group
    if (targeted && !expanded && rows.isNotEmpty()) {
        val expand by rememberUpdatedState(onExpand)
        LaunchedEffect(drag, group.id) {
            delay(500)
            if (drag.target == group) expand()
        }
    }
    val palette = MaterialTheme.colorScheme
    FavoriteDragCard(drag, header) { destination, floating ->
        OutlinedCard(
            modifier = destination.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.outlinedCardColors(containerColor = if (targeted) palette.primaryContainer else palette.surface),
            border = if (targeted) BorderStroke(2.dp, palette.primary) else CardDefaults.outlinedCardBorder(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (drag != null && header?.canDrag == true) drag.Handle(header, floating)
                Row(
                    Modifier.weight(1f).clickable(enabled = rows.isNotEmpty(), onClick = onExpand)
                        .heightIn(min = 68.dp).padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (rows.isNotEmpty()) {
                        ExpansionArrow(
                            expanded,
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentDescription = stringResource(if (expanded) Res.string.collapse else Res.string.expand),
                        )
                    } else Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val count = rows.distinctBy { it.favorite.course.id }.size
                        val subtitle = when {
                            group.members.isEmpty() -> stringResource(Res.string.choice_empty)
                            filled -> stringResource(Res.string.choice_full_label)
                            group.automatic -> stringResource(Res.string.choice_sections, count) + " · " + stringResource(Res.string.choice_auto)
                            else -> stringResource(Res.string.course_count, count) + " · " + stringResource(Res.string.choice_one)
                        }
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!work.expired) {
                    if (group.members.isEmpty()) {
                        TextButton(onClick = onAdd, enabled = canEdit) { Text(stringResource(Res.string.choice_add)) }
                    }
                    IconButton(onClick = onEdit, enabled = canEdit) {
                        Icon(Icons.Rounded.Edit, stringResource(Res.string.choice_edit), Modifier.size(20.dp))
                    }
                }
                if (showCheckbox) TriStateCheckbox(
                    state = state,
                    onClick = { onToggle(items) },
                    enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = group.name },
                )
            }
        }
    }
}

@Composable
internal fun FavoriteListHeader(
    work: CourseWorkspaceState,
    filter: FavoriteFilter,
    rows: List<FavoriteRow>,
    enabled: Boolean,
    selecting: Boolean = false,
    onSubmit: (List<CourseCartItem>, Boolean, String) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        FavoriteScopeHeader(work)
        Spacer(Modifier.weight(1f))
        if (!work.expired) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
                for (drop in listOf(false, true)) {
                    if (filter.drop != null && filter.drop != drop) continue
                    val items = when {
                        !selecting -> rows.batchCourses(drop)
                        drop -> work.pendingDrop
                        else -> work.pendingSelect
                    }
                    if (items.isEmpty() && (!selecting || rows.none { it.record.detail.action?.drop == drop })) continue
                    val countLabel = stringResource(Res.string.course_count, items.size)
                    val limit = if (drop || work.preferenceMode) items.size else work.registrationLimit(items)
                    val label = when {
                        selecting && drop -> Res.string.drop_course_count
                        drop -> Res.string.favorite_drop_all
                        work.preferenceMode -> Res.string.favorite_set_preferences
                        selecting -> Res.string.register_course_count
                        else -> Res.string.favorite_register_all
                    }
                    TextButton(
                        enabled = enabled && !work.running && items.isNotEmpty(),
                        onClick = { onSubmit(items, drop, countLabel) },
                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 8.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = if (drop) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Text(stringResource(label, limit))
                    }
                }
            }
        }
    }
}

internal fun FavoriteCourse.record(work: CourseWorkspaceState): StudyRecord {
    val selected = work.isSelected(course)
    val record = course.copy(isSelected = selected)
        .record(CourseSelectCategory.valueOf(category), work.preferenceMode)
        .inWorkspace(work)
    return if (!selected && course.id in work.filledChoiceIds) {
        record.copy(detail = record.detail.copy(action = null))
    } else record
}

internal fun SelectableCourse.record(
    category: CourseSelectCategory,
    preferenceMode: Boolean = false,
): StudyRecord {
    val key = "select:${category.name}:$id"
    val status = when {
        isSelected -> if (preferenceMode) "已提交志愿" else "已选"
        isDeleted -> "暂未开放"
        else -> "余 $remaining / $capacity"
    }
    return StudyRecord(
        key, name, "$teacher · ${credit(credits)} 学分", schedule,
        value = if (isSelected && !preferenceMode) "" else status,
        detail = StudyDetailRoute(
            key, name, "$teacher · ${credit(credits)} 学分",
            listOf(
                StudySection(
                    "上课安排", fields(
                        "上课时间" to schedule, "教室" to classroom?.takeUnless { it == "&nbsp;" },
                        "校区" to when (campus) {
                            Campus.Canton -> "广州校区"
                            Campus.Foshan -> "佛山校区"
                            null -> campusId
                        }, "选课状态" to status,
                        "冲突说明" to conflictDescription
                    )
                ), StudySection(
                    "课程信息", fields(
                        "教师" to teacher, "学分" to credit(credits),
                        "课程编号" to courseId,
                        "课程分类" to category.rawLabel,
                        "开课学院" to department,
                        "总学时" to totalHours?.toString(),
                        "备注" to note
                    )
                )
            ),
            // sfkfxk 的含义随轮次可能不同。它和余量都不作为提交条件，最终以教务系统响应为准。
            action = if (isSelected || !isDeleted) StudyAction(
                id,
                name,
                category.name,
                drop = isSelected,
                courseCode = courseId,
                credits = credits,
                teacher = teacher
            ) else null
        )
    )
}

internal fun SelectedCourse.record(): StudyRecord {
    val key = if (id.isBlank()) "readonly:$courseId:$teacher:$timeString" else "selected:$id"
    return StudyRecord(
        key,
        name,
        "$teacher · ${credit(credits)} 学分",
        timeString.orEmpty(),
        detail = StudyDetailRoute(
            key, name, "$teacher · ${credit(credits)} 学分",
            listOf(
                StudySection(
                    "已选课程",
                    fields(
                        "教师" to teacher, "学分" to credit(credits),
                        "课程编号" to courseId,
                        "上课时间" to timeString,
                        "教室" to classroom?.takeUnless { it == "&nbsp;" },
                        "课程属性" to attribute
                    )
                )
            ),
            action = if (id.isBlank()) null else StudyAction(
                id,
                name,
                CourseSelectCategory.General.name,
                drop = true,
                courseCode = courseId,
                credits = credits,
                teacher = teacher
            )
        )
    )
}

@Composable
internal fun CourseOperationDialog(route: CourseOperationRoute) {
    val language = LocalAppLanguage.current
    val restoredStack = LocalBackStack.current
    // 旧版本保存的选课确认页或缺少账号作用域的操作不能作为退课执行。
    if (route.operation != CourseOperation.Drop || route.ownerKey.isEmpty()) {
        LaunchedEffect(route) { if (restoredStack.lastOrNull() == route) restoredStack.finishCourseOperation() }
        return
    }
    val workspace = org.koin.compose.koinInject<CourseSelectionWorkspace>()
    val work by workspace.state.collectAsState()
    val backStack = LocalBackStack.current
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    var error by remember { mutableStateOf<String?>(null) }
    val items = route.items.ifEmpty {
        listOf(
            CourseCartItem(
                route.courseId, route.courseId, route.courseName, "", 0.0, route.category,
                StudyDetailRoute(route.courseId, route.courseName, route.summary)
            )
        )
    }
    CourseRemovalDialog(
        title = if (items.size > 1) stringResource(Res.string.confirm_drop_multiple_courses, items.size)
            else stringResource(Res.string.confirm_drop_course),
        message = stringResource(Res.string.drop_courses_warning),
        confirmLabel = if (work.running) stringResource(Res.string.dropping_courses, work.completed, work.total)
            else stringResource(Res.string.confirm_drop_course),
        dismissLabel = stringResource(Res.string.keep_courses),
        busy = work.running,
        enabled = work.key.isNotEmpty(),
        error = error,
        onDismiss = { if (backStack.lastOrNull() == route) backStack.removeLastOrNull() },
        onConfirm = {
            error = null
            scope.launch {
                try {
                    val report =
                        workspace.submit(items, true, route.ownerKey.ifEmpty { work.key })
                            ?: return@launch
                    if (report.successCount > 0) {
                        backStack.finishCourseOperation()
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(report.summaryText(language))
                    } else {
                        error = report.results.map {
                            language.text(Res.string.course_result_line, it.item.name, it.resultText(language))
                        }.joinToString("\n")
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = language.academicError(failure, Res.string.drop_courses_failed)
                }
            }
        },
    ) {
        items.forEach { item ->
            val fields = item.detail.sections.flatMap { it.fields }
            val room = fields.firstOrNull { it.label == "教室" }?.value?.takeUnless { it == "&nbsp;" }
            CourseRemovalCard(
                name = item.name,
                schedule = fields.firstOrNull { it.label == "上课时间" }?.value,
                teacher = if (item.detail.action == null) item.detail.summary else item.teacher,
                room = room,
                credits = item.detail.action?.let { credit(item.credits) },
            )
        }
    }
}

@Composable
private fun CourseSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    quickSearch: Boolean,
    compact: Boolean,
    enabled: Boolean,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    PomTextField(
        query, onQueryChange, modifier, enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = {
            onSearch()
            focus.clearFocus()
        },
        placeholder = stringResource(
            when {
                compact && quickSearch -> Res.string.quick_course_search_short
                compact -> Res.string.local_course_search_short
                quickSearch -> Res.string.quick_course_search
                else -> Res.string.course_search_hint
            },
        ),
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) {
                Icon(Icons.Rounded.Close, stringResource(Res.string.clear_search))
            }
        },
    )
}
