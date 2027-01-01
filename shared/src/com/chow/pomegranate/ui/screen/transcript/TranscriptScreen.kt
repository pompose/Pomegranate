package com.chow.pomegranate.ui.screen.transcript

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.twotone.School
import androidx.compose.material.icons.twotone.SearchOff
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.all_semesters
import com.chow.pomegranate.course_overview
import com.chow.pomegranate.course_transcript
import com.chow.pomegranate.credit_count
import com.chow.pomegranate.level_transcript
import com.chow.pomegranate.no_course_transcript
import com.chow.pomegranate.no_level_transcript
import com.chow.pomegranate.no_matching_course_grades
import com.chow.pomegranate.no_matching_exam_results
import com.chow.pomegranate.not_passed
import com.chow.pomegranate.refresh
import com.chow.pomegranate.repository.credit
import com.chow.pomegranate.retry
import com.chow.pomegranate.score
import com.chow.pomegranate.search_course_or_course_code
import com.chow.pomegranate.search_exam_name
import com.chow.pomegranate.service.academic.affairs.model.LevelGrade
import com.chow.pomegranate.transcript_failed_latest
import com.chow.pomegranate.transcript_failed_term
import com.chow.pomegranate.transcript_gpa_unfiltered
import com.chow.pomegranate.transcript_later_grade
import com.chow.pomegranate.transcript_point_value
import com.chow.pomegranate.transcript_switch_to_compact_layout
import com.chow.pomegranate.transcript_switch_to_full_layout
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.feature.AcademicInfoActions
import com.chow.pomegranate.ui.screen.login.LoginRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object TranscriptRoute : NavKey

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
fun EntryProviderScope<NavKey>.transcriptEntry() {
    entry<TranscriptRoute>(
        metadata = ListDetailSceneStrategy.listPane(
            sceneKey = "transcript",
            detailPlaceholder = { StudyDetailPlaceholder() })
    ) { TranscriptScreen() }
    entry<TranscriptGpaRoute> { TranscriptGpaScreen(it) }
    transcriptDetailEntries()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranscriptScreen(viewModel: TranscriptViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsState()
    AcademicRefreshFeedback(viewModel.refreshFailures)
    val refreshing by viewModel.isRefreshing.collectAsState()
    val filters by viewModel.filters.collectAsState()
    val backStack = LocalBackStack.current
    val selectedDetailId = if (isStudyTwoPane()) {
        (backStack.lastOrNull() as? TranscriptDetailRoute)?.detail?.id
    } else null
    val timestamps = remember(viewModel) { AcademicTimestampHistory() }
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    var termMenu by remember { mutableStateOf(false) }
    val compactCourseGrades by viewModel.compactCourseGrades.collectAsState()
    val courseGrid = rememberLazyGridState()
    val levelGrid = rememberLazyGridState()
    val grid = if (pager.currentPage == 0) courseGrid else levelGrid
    val content = state as? TranscriptUiState.Content
    val visibleResult = if (pager.currentPage == 0) content?.course else content?.level
    val overview = content?.course?.getOrNull()?.overview
    val courseItems = content?.course?.getOrNull()?.items.orEmpty()
    fun dismissDetail() {
        if (backStack.lastOrNull() is TranscriptDetailRoute) backStack.removeLastOrNull()
    }

    var settledTab by rememberSaveable { mutableIntStateOf(pager.settledPage) }
    LaunchedEffect(pager.settledPage) {
        if (settledTab != pager.settledPage) dismissDetail()
        settledTab = pager.settledPage
    }
    var courseSearching by rememberSaveable { mutableStateOf(filters.courseKeyword.isNotEmpty()) }
    var levelSearching by rememberSaveable { mutableStateOf(filters.levelKeyword.isNotEmpty()) }
    val coursePage = pager.currentPage == 0
    val searching = if (coursePage) courseSearching else levelSearching
    val keyword = if (coursePage) filters.courseKeyword else filters.levelKeyword
    fun changeKeyword(value: String) {
        if (coursePage) viewModel.submitCourseKeyword(value) else viewModel.submitLevelKeyword(value)
        grid.requestScrollToItem(0)
        dismissDetail()
    }
    Scaffold(topBar = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 272.dp + 112.dp * LocalDensity.current.fontScale
            PomTopAppBar(
                title = { Text(stringResource(Res.string.score)) },
                navigationIcon = { BackIconButton(onClick = { dismissDetail(); backStack.removeLastOrNull() }) },
                actions = {
                    if (visibleResult?.isSuccess == true) StudySearchButton(searching, keyword) {
                        if (coursePage) courseSearching = !searching else levelSearching = !searching
                    }
                    if (pager.currentPage == 0 && visibleResult?.isSuccess == true) {
                        val label = stringResource(
                            if (compactCourseGrades == true) Res.string.transcript_switch_to_full_layout
                            else Res.string.transcript_switch_to_compact_layout
                        )
                        PomTooltipBox(tooltip = { PlainTooltip { Text(label) } }) {
                            IconButton(onClick = viewModel::toggleCourseGradeLayout, enabled = compactCourseGrades != null) {
                                Icon(
                                    if (compactCourseGrades == true) Icons.Rounded.ViewAgenda else Icons.Rounded.DensitySmall,
                                    contentDescription = label,
                                )
                            }
                        }
                    }
                    if (coursePage && overview != null) AcademicInfoActions(
                        compact, stringResource(Res.string.course_overview),
                        onInfo = { backStack.add(TranscriptOverviewRoute(overview)) },
                        onRefresh = viewModel::refresh,
                    ) else IconButton(onClick = viewModel::refresh) {
                        Icon(
                            Icons.Rounded.Refresh,
                            stringResource(Res.string.refresh)
                        )
                    }
                },
                footer = {
                    StudyTabs(
                        listOf(
                            stringResource(Res.string.course_transcript),
                            stringResource(Res.string.level_transcript)
                        ),
                        pager.currentPage,
                    ) { index ->
                        dismissDetail()
                        scope.launch { pager.animateScrollToPage(index) }
                    }
                    AnimatedToolbarContent(pager.currentPage) { page ->
                        val courses = page == 0
                        val result = if (courses) content?.course else content?.level
                        if (result?.isSuccess != true) return@AnimatedToolbarContent
                        AnimatedStudySearch(
                            visible = if (courses) courseSearching else levelSearching,
                            query = if (courses) filters.courseKeyword else filters.levelKeyword,
                            onQueryChange = { if (page == pager.currentPage) changeKeyword(it) },
                            hasFilters = courses,
                            hint = if (courses) Res.string.search_course_or_course_code else Res.string.search_exam_name,
                        )
                        if (courses) FlowRow(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                AssistChip(
                                    onClick = { termMenu = true },
                                    label = {
                                        Text(
                                            filters.semester
                                                ?: stringResource(Res.string.all_semesters)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Rounded.ExpandMore,
                                            null,
                                            Modifier.size(18.dp)
                                        )
                                    })
                                DropdownMenu(
                                    termMenu,
                                    onDismissRequest = { termMenu = false }) {
                                    val select: (String?) -> Unit = { term ->
                                        viewModel.selectSemester(term); termMenu =
                                        false; courseGrid.requestScrollToItem(0); dismissDetail()
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.all_semesters)) },
                                        onClick = { select(null) })
                                    courseItems.map { it.semester }
                                        .distinct().sortedDescending().forEach { term ->
                                            DropdownMenuItem(
                                                text = { Text(term.toString()) },
                                                onClick = { select(term.toString()) })
                                        }
                                }
                            }
                            FilterChip(
                                selected = filters.failedOnly,
                                onClick = {
                                    viewModel.showFailedOnly(!filters.failedOnly); courseGrid.requestScrollToItem(
                                    0
                                ); dismissDetail()
                                },
                                label = {
                                    val label = if (filters.semester == null) Res.string.transcript_failed_latest
                                    else Res.string.transcript_failed_term
                                    Text(stringResource(label))
                                },
                                leadingIcon = {
                                    Icon(
                                        if (filters.failedOnly) Icons.Rounded.Check else Icons.Rounded.FilterAlt,
                                        null,
                                        Modifier.size(18.dp)
                                    )
                                })
                        }
                    }
                    if (visibleResult?.isSuccess == true) key(pager.currentPage) {
                        CachedAcademicTimestamp(
                            if (coursePage) content?.courseCachedAt else content?.levelCachedAt,
                            updating = (if (coursePage) content?.courseUpdating else content?.levelUpdating) == true,
                            manualRefresh = refreshing,
                            consumeTimestamp = { timestamps.consume(coursePage, it) },
                        )
                    }
                },
            )
        }
    }, floatingActionButton = {
        if (visibleResult?.isSuccess == true) BackToTopButton(grid)
    }) { padding ->
        PomPullToRefreshBox(
            refreshing && visibleResult?.isSuccess == true,
            viewModel::refresh,
            contentPadding = padding,
            enabled = visibleResult?.isSuccess == true
        ) {
            when (val current = state) {
                TranscriptUiState.Loading -> LoadingContent(contentPadding = padding)
                TranscriptUiState.NotLoggedIn -> NotLoggedInContent(onLogin = {
                    backStack.add(
                        LoginRoute
                    )
                }, contentPadding = padding)

                is TranscriptUiState.Content -> {
                    val levelItems = current.level?.getOrNull()?.items.orEmpty()
                    val allGroups = remember(courseItems) { courseItems.courseGradeGroups() }
                    val cumulative = remember(allGroups) { allGroups.estimateGpa() }
                    val termGpa = remember(allGroups, filters.semester) {
                        filters.semester?.let { allGroups.estimateGpa(it) }
                    }
                    val groups = remember(
                        allGroups,
                        filters.courseKeyword,
                        filters.semester,
                        filters.failedOnly
                    ) {
                        allGroups.filterCourses(
                            filters.courseKeyword,
                            filters.semester,
                            filters.failedOnly
                        )
                    }
                    val levelGrades =
                        remember(levelItems, filters.levelKeyword) {
                            levelItems.filterLevelGradesByKeyword(filters.levelKeyword)
                        }
                    val gradeKeys = remember(levelGrades) {
                        levelGrades.occurrenceKeys { "${it.name}:${it.date}" }
                    }
                    HorizontalPager(
                        pager,
                        Modifier.fillMaxSize().padding(padding.withoutBottom()),
                        verticalAlignment = Alignment.Top
                    ) { page ->
                        val tab = TranscriptTab.entries[page]
                        val result = if (tab == TranscriptTab.Course) current.course else current.level
                        if (result == null) {
                            LoadingContent()
                            return@HorizontalPager
                        }
                        val failure = result.exceptionOrNull()
                        if (failure != null) {
                            Column(
                                Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                ErrorContent(failure, Modifier.weight(1f))
                                TextButton(onClick = { viewModel.retry(tab) }, enabled = !refreshing) {
                                    Text(stringResource(Res.string.retry))
                                }
                            }
                            return@HorizontalPager
                        }
                        if (tab == TranscriptTab.Course && compactCourseGrades == null) {
                            LoadingContent()
                            return@HorizontalPager
                        }
                        Column(Modifier.fillMaxSize()) {
                            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                val courses = tab == TranscriptTab.Course
                                val empty = if (courses) courseItems.isEmpty() else levelGrades.isEmpty()
                                val minCardWidth = 300.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                                val sidePadding = 16.dp
                                val showLevelBadge = maxWidth - sidePadding * 2 >= minCardWidth
                                if (empty) {
                                    val filtered = !courses && levelItems.isNotEmpty()
                                    EmptyContent(
                                        icon = if (filtered) Icons.TwoTone.SearchOff else Icons.TwoTone.School,
                                        message = stringResource(when {
                                            courses -> Res.string.no_course_transcript
                                            filtered -> Res.string.no_matching_exam_results
                                            else -> Res.string.no_level_transcript
                                        }),
                                        contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
                                    )
                                } else AnimatedCardGrid(
                                    minWidth = minCardWidth,
                                    modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize(),
                                    state = if (page == 0) courseGrid else levelGrid,
                                    contentPadding = PaddingValues(
                                        start = sidePadding,
                                        end = sidePadding,
                                        top = if (courses) 0.dp else ToolbarContentSpacing,
                                        bottom = padding.calculateBottomPadding() + if (courses) 4.dp else 16.dp,
                                    ),
                                    // 课程行自带下间距，让首行紧跟可点击的绩点摘要。
                                    verticalArrangement = if (courses) Arrangement.Top else Arrangement.spacedBy(12.dp),
                                    gap = 12.dp
                                ) {
                                    if (courses) {
                                        item(key = "transcript:gpa", span = { GridItemSpan(maxLineSpan) }) {
                                            TranscriptGpaSummary(cumulative, termGpa) {
                                                dismissDetail()
                                                backStack.add(allGroups.gpaRoute(cumulative, filters.semester))
                                            }
                                        }
                                        if (filters.failedOnly || filters.courseKeyword.isNotBlank()) {
                                            item(key = "transcript:filterNote", span = { GridItemSpan(maxLineSpan) }) {
                                                Text(
                                                    stringResource(Res.string.transcript_gpa_unfiltered),
                                                    Modifier.padding(start = 4.dp, bottom = 10.dp),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        if (groups.isEmpty()) {
                                            item(key = "transcript:noMatches", span = { GridItemSpan(maxLineSpan) }) {
                                                EmptyMessage(
                                                    stringResource(Res.string.no_matching_course_grades),
                                                    icon = Icons.TwoTone.SearchOff,
                                                )
                                            }
                                        }
                                        items(groups, key = { it.id }) { group ->
                                            Box(Modifier.padding(bottom = 12.dp)) {
                                                CourseGradesCard(
                                                    group = group,
                                                    compact = compactCourseGrades == true,
                                                    isSelected = group.displayed.id == selectedDetailId,
                                                ) {
                                                    backStack.openTranscriptDetail(group.detailRoute())
                                                }
                                            }
                                        }
                                    } else itemsIndexed(
                                        levelGrades,
                                        key = { index, _ -> gradeKeys[index] },
                                    ) { index, grade ->
                                        val detailRoute = grade.detailRoute(index)
                                        LevelGradeCard(
                                            grade,
                                            badgeIndex = index.takeIf { showLevelBadge },
                                            isSelected = detailRoute.detail.id == selectedDetailId,
                                        ) { backStack.openTranscriptDetail(detailRoute) }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CourseGradesCard(
    group: CourseGradeGroup,
    compact: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val grade = group.displayed.grade
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val failed = grade.isFailed
    val scoreColor = if (failed) colors.error else colors.primary
    val gradeStatus = if (failed) stringResource(Res.string.not_passed) else null
    val container by animateColorAsState(
        if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "Grade selection",
    )

    CompositionLocalProvider(LocalRippleConfiguration provides RippleConfiguration(color = colors.primary)) {
        Surface(
            onClick = onClick,
            modifier = Modifier.semantics {
                gradeStatus?.let { stateDescription = it }
                if (isSelected) selected = true
            },
            shape = MaterialTheme.shapes.medium,
            color = container,
            border = BorderStroke(.5.dp, colors.outlineVariant),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(courseNameText(grade.name), style = typography.titleMedium)
                    val motion = MaterialTheme.motionScheme
                    AnimatedVisibility(
                        visible = !compact,
                        enter = expandVertically(motion.fastSpatialSpec(), expandFrom = Alignment.Top) +
                            fadeIn(motion.fastEffectsSpec()),
                        exit = shrinkVertically(motion.fastSpatialSpec(), shrinkTowards = Alignment.Top) +
                            fadeOut(motion.fastEffectsSpec()),
                    ) {
                        Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                listOf(
                                    grade.courseId,
                                    stringResource(Res.string.credit_count, credit(grade.credits)),
                                    transcriptLabel(grade.attribute),
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                style = typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            Text(
                                courseGradeSummary(grade.semester.toString(), grade.examCategory),
                                style = typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (group.displayed.id != group.attempts.last().id) {
                        val latest = group.latest
                        Text(
                            stringResource(
                                Res.string.transcript_later_grade,
                                courseGradeSummary(latest.semester.toString(), latest.examCategory),
                                transcriptLabel(latest.score),
                            ),
                            style = typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                Column(Modifier.widthIn(max = 100.dp), horizontalAlignment = Alignment.End) {
                    Text(
                        transcriptLabel(grade.score),
                        style = typography.bodyLarge,
                        color = scoreColor,
                        textAlign = TextAlign.End,
                    )
                    grade.gradePoint?.let { points ->
                        Text(
                            stringResource(Res.string.transcript_point_value, points.formatGpa(singleCourse = true)),
                            style = typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelGradeCard(grade: LevelGrade, badgeIndex: Int?, isSelected: Boolean, onClick: () -> Unit) {
    ExpressiveActionCard(onClick, selected = isSelected) { pressed ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (badgeIndex != null) ExpressiveIconBadge(Icons.Rounded.Verified, badgeIndex, pressed)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(grade.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    grade.date.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                grade.score,
                Modifier.widthIn(max = 100.dp),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.End,
            )
        }
    }
}
