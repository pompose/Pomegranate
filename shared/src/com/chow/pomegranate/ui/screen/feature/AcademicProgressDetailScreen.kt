package com.chow.pomegranate.ui.screen.feature

import androidx.compose.animation.core.animate
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pending
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.twotone.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.academic_progress
import com.chow.pomegranate.close_details
import com.chow.pomegranate.collapse_course_info
import com.chow.pomegranate.completed
import com.chow.pomegranate.course_id
import com.chow.pomegranate.course_kind
import com.chow.pomegranate.progress_suggested_term
import com.chow.pomegranate.credit_count
import com.chow.pomegranate.credits
import com.chow.pomegranate.credits_unconfirmed
import com.chow.pomegranate.exemption_information
import com.chow.pomegranate.expand_course_info
import com.chow.pomegranate.incomplete
import com.chow.pomegranate.no_matching_courses
import com.chow.pomegranate.not_provided
import com.chow.pomegranate.notice_filter_all
import com.chow.pomegranate.pending_confirmation
import com.chow.pomegranate.progress_category_met
import com.chow.pomegranate.progress_semester_number
import com.chow.pomegranate.progress_unspecified_semester
import com.chow.pomegranate.progress_elective_note
import com.chow.pomegranate.recommended_semester
import com.chow.pomegranate.recommended_semester_with_source
import com.chow.pomegranate.single_credit
import com.chow.pomegranate.repository.credit
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal enum class ProgressCourseFilter(val label: StringResource) {
    All(Res.string.notice_filter_all),
    Incomplete(Res.string.incomplete),
    Complete(Res.string.completed),
    Unknown(Res.string.pending_confirmation),
}

internal data class ProgressCourseRow(
    val index: Int,
    val course: StudyProgressCourse,
    val metCategory: String? = null,
    val firstSemester: Int? = null,
) {
    val key = "$index:${course.id}"
}

/** 在原始快照上分配稳定键，搜索/筛选不会把某门课的展开状态移给另一门课。 */
internal fun StudyAcademicProgress.filteredCourses(
    query: String,
    filter: ProgressCourseFilter = ProgressCourseFilter.All,
): List<ProgressCourseRow> {
    val keyword = query.trim()
    return courses.mapIndexedNotNull { index, course ->
        if (!filter.matches(course)) return@mapIndexedNotNull null
        if (course.matchesKeyword(keyword)) ProgressCourseRow(index, course) else null
    }
}

internal fun StudyProgressCourse.matchesKeyword(keyword: String): Boolean =
    keyword.isEmpty() || name.contains(keyword, true) || id.contains(keyword, true) || attribute.contains(keyword, true)

private fun ProgressCourseFilter.matches(course: StudyProgressCourse) = when (this) {
    ProgressCourseFilter.All -> true
    ProgressCourseFilter.Incomplete -> course.completed == false && !course.needsConfirmation
    ProgressCourseFilter.Complete -> course.completed == true
    ProgressCourseFilter.Unknown -> course.needsConfirmation
}

@Composable
internal fun AcademicProgressDetailScreen(route: StudyDetailRoute) {
    val progress = route.academicProgress ?: return
    val backStack = LocalBackStack.current
    val pane = isStudyTwoPane()
    var searching by rememberSaveable(route.id) { mutableStateOf(false) }
    var query by rememberSaveable(route.id) { mutableStateOf("") }
    val matches = remember(progress, query) { progress.filteredCourses(query) }
    val listState = rememberLazyStaggeredGridState()
    val headerState = key(route.id) { rememberTopAppBarState() }
    var filtersPinned by remember { mutableStateOf(true) }
    val layoutDirection = LocalLayoutDirection.current
    Scaffold(topBar = {
        PomTopAppBar(
            shadowElevation = if (filtersPinned) 0.dp else ToolbarShadowElevation,
            title = { ProgressToolbarTitle(stringResource(Res.string.academic_progress)) },
            navigationIcon = {
                if (!pane) BackIconButton(onClick = { backStack.removeLastOrNull() })
            },
            actions = {
                StudySearchButton(searching, query) {
                    searching = !searching
                    if (searching && !filtersPinned) listState.requestScrollToItem(0)
                }
                if (pane) IconButton(onClick = { backStack.removeLastOrNull() }) {
                    Icon(Icons.Rounded.Close, stringResource(Res.string.close_details))
                }
            },
        )
    }, floatingActionButton = {
        if (filtersPinned) ProgressBackToTopButton(listState, headerState)
        else BackToTopButton(listState)
    }) { padding ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(layoutDirection),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(layoutDirection),
            ).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter
        ) {
            val pinFilters = maxHeight - padding.calculateBottomPadding() >= 240.dp * LocalDensity.current.fontScale
            SideEffect { filtersPinned = pinFilters }
            ProgressCourseList(
                id = route.id,
                courses = matches,
                hasUnconfirmed = progress.courses.any { it.needsConfirmation },
                listState = listState,
                bottomInset = padding.calculateBottomPadding(),
                header = { ProgressSummary(route.title, progress) },
                search = {
                    AnimatedStudySearch(searching, query, hasFilters = true, onQueryChange = {
                        query = it
                        listState.requestScrollToItem(0)
                    })
                },
                headerState = headerState,
                pinFilters = pinFilters,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProgressBackToTopButton(list: LazyStaggeredGridState, header: TopAppBarState) {
    val visible by remember(list, header) {
        derivedStateOf {
            // 列表到达首项后，折叠的概览仍可回顶，尤其是筛选后只剩少量课程时。
            if (list.canScrollBackward) list.lastScrolledBackward
            else header.heightOffset < 0f && !list.isScrollInProgress
        }
    }
    val scope = rememberCoroutineScope()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    BackToTopButton(visible) {
        scope.launch {
            if (list.canScrollBackward) list.animateScrollToItem(0)
            if (header.heightOffset != 0f) animate(header.heightOffset, 0f, animationSpec = spatial) { value, _ ->
                header.heightOffset = value
            }
        }
    }
}

// 只有概览随滚动折叠，搜索框和筛选栏保持可见。
@Composable
private fun CollapsingProgressHeader(state: TopAppBarState, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val limit = -child.height.toFloat()
            if (state.heightOffsetLimit != limit) {
                val fraction = state.collapsedFraction
                state.heightOffsetLimit = limit
                state.heightOffset = limit * fraction
            }
            val offset = state.heightOffset.roundToInt().coerceIn(-child.height, 0)
            layout(child.width, child.height + offset) { child.placeRelative(0, offset) }
        }.padding(top = 16.dp, bottom = 8.dp),
    ) { content() }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProgressCourseList(
    id: String,
    courses: List<ProgressCourseRow>,
    hasUnconfirmed: Boolean,
    listState: LazyStaggeredGridState,
    bottomInset: Dp,
    header: @Composable () -> Unit,
    search: (@Composable () -> Unit)? = null,
    leadingFilter: (@Composable () -> Unit)? = null,
    showSemester: Boolean = false,
    pinFilters: Boolean = true,
    headerState: TopAppBarState? = rememberTopAppBarState(),
) {
    var filter by rememberSaveable(id) { mutableIntStateOf(0) }
    var expandedKeys by rememberSaveable(id) { mutableStateOf(emptyList<String>()) }
    val matches = remember(courses, showSemester) {
        courses.sortedWith(
            compareBy<ProgressCourseRow> {
                when {
                    it.course.completed == true -> 3
                    it.course.needsConfirmation -> 2
                    it.metCategory != null -> 1
                    else -> 0
                }
            }.thenBy { if (showSemester) it.firstSemester ?: Int.MAX_VALUE else 0 }.thenBy { it.course.name }
        )
    }
    val options = remember(hasUnconfirmed, matches) {
        ProgressCourseFilter.entries.filter {
            it != ProgressCourseFilter.Unknown || hasUnconfirmed
        }.map { option -> option to matches.count { option.matches(it.course) } }
    }
    val rows = remember(matches, filter) {
        matches.filter { ProgressCourseFilter.entries[filter].matches(it.course) }
    }
    val scroll = if (headerState != null && pinFilters) {
        val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            state = headerState,
            snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        )
        Modifier.nestedScroll(behavior.nestedScrollConnection)
    } else Modifier
    val chip: @Composable (ProgressCourseFilter, Int) -> Unit = { option, count ->
        FilterChip(
            selected = filter == option.ordinal,
            onClick = {
                if (filter != option.ordinal) {
                    filter = option.ordinal
                    // 筛选会替换课程键，按当前行号和偏移量保持视口位置。
                    listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                }
            },
            label = { Text("${stringResource(option.label)} $count") },
        )
    }
    val horizontalPadding = if (pinFilters) 16.dp else 0.dp
    val inset = Modifier.padding(horizontal = horizontalPadding)
    val contentWidth = Modifier.widthIn(max = 1100.dp).fillMaxWidth()
    val filters: @Composable () -> Unit = {
        Column(contentWidth) {
            val drag = if (headerState != null && pinFilters) {
                scroll.scrollable(listState, Orientation.Vertical, reverseDirection = true)
            } else Modifier
            Box(inset.then(drag)) {
                if (headerState != null && pinFilters) CollapsingProgressHeader(headerState, header)
                else if (headerState != null) Box(Modifier.padding(top = 12.dp, bottom = 8.dp)) { header() }
                else header()
            }
            search?.invoke()
            if (leadingFilter != null) {
                AnimatedLazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "semester") { leadingFilter() }
                    items(options, key = { it.first.name }) { (option, count) -> chip(option, count) }
                }
            } else {
                FlowRow(inset.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    options.forEach { (option, count) -> chip(option, count) }
                }
            }
        }
    }
    // 搜索框在滚动容器外展开，列表视口随之移动，焦点变化不会滚动课程或拉出概览。
    Column(Modifier.fillMaxSize()) {
        if (pinFilters) PomToolbarSurface(Modifier.zIndex(1f)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { filters() }
        }
        AnimatedStaggeredCardGrid(
            minWidth = 332.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
            modifier = Modifier.align(Alignment.CenterHorizontally).then(contentWidth).weight(1f).then(scroll),
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = if (pinFilters) ToolbarContentSpacing else 0.dp,
                bottom = 16.dp + bottomInset,
            ),
            verticalItemSpacing = 8.dp,
            gap = 10.dp,
            maxColumns = 3,
            animatePlacement = false,
        ) {
            if (!pinFilters) item(key = "filters", span = StaggeredGridItemSpan.FullLine) { filters() }
            if (rows.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) {
                EmptyMessage(
                    icon = Icons.TwoTone.SearchOff,
                    message = stringResource(Res.string.no_matching_courses)
                )
            }
            items(rows, key = { it.key }) { row ->
                val expanded = row.key in expandedKeys
                ProgressCourseItem(row, expanded, showSemester) {
                    expandedKeys = if (expanded) expandedKeys - row.key else expandedKeys + row.key
                }
            }
        }
    }
}

@Composable
private fun ProgressSummary(title: String, progress: StudyAcademicProgress) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val summary = StudyAchievement(progress.earned, progress.required, stringResource(Res.string.credits))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        border = BorderStroke(.5.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.padding(end = 8.dp), style = type.titleMedium)
                Text(creditStatusLabel(summary), style = type.titleSmall, color = colors.primary)
            }
            if (progress.earned != null && progress.required != null && progress.required > 0) {
                StudyProgress((progress.earned / progress.required).toFloat(), Modifier.padding(vertical = 6.dp))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(progressCreditFraction(progress.earned, progress.required), style = type.bodyMedium, color = colors.onSurfaceVariant)
                Text(progressCourseCount(progress.courses.size), style = type.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (progress.required != null && progress.courses.sumOf { it.credits } > progress.required) {
                Text(stringResource(Res.string.progress_elective_note), style = type.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ProgressCourseItem(
    row: ProgressCourseRow,
    expanded: Boolean,
    showSemester: Boolean,
    onClick: () -> Unit
) {
    val course = row.course
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        val colors = MaterialTheme.colorScheme
        val (icon, status) = when {
            course.completed == true -> Icons.Rounded.CheckCircle to Res.string.completed
            course.needsConfirmation -> Icons.Rounded.Pending to Res.string.credits_unconfirmed
            else -> Icons.Rounded.RadioButtonUnchecked to Res.string.incomplete
        }
        val semester = if (showSemester) course.suggestedTermLabel() else null
        val notes = listOfNotNull(
            semester,
            if (row.metCategory != null) stringResource(Res.string.progress_category_met) else null,
        )
        Column(Modifier.fillMaxWidth()) {
            ProgressCourseSummary(
                title = courseNameText(course.name),
                attribute = course.attribute,
                credits = course.creditValue(),
                note = notes.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                leading = {
                    Icon(
                        icon, stringResource(status), Modifier.size(17.dp),
                        tint = if (course.completed == true) colors.primary else colors.outline,
                    )
                },
                trailing = {
                    ExpansionArrow(
                        expanded, Modifier.size(20.dp),
                        contentDescription = stringResource(
                            if (expanded) Res.string.collapse_course_info else Res.string.expand_course_info
                        ),
                        tint = colors.outline,
                    )
                },
            )
            ExpandableCourseDetails(expanded) {
                SelectionContainer {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stacked = maxWidth < 310.dp * LocalDensity.current.fontScale
                        Column(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ProgressCourseField(stacked, stringResource(Res.string.course_id), course.id)
                            if (row.metCategory != null) {
                                ProgressCourseField(stacked, stringResource(Res.string.course_kind), row.metCategory)
                            }
                            ProgressCourseField(
                                stacked,
                                stringResource(Res.string.recommended_semester),
                                if (course.suggestedSemesters.isEmpty()) course.suggestedSemester
                                else stringResource(
                                    Res.string.recommended_semester_with_source,
                                    course.suggestedSemesters.joinToString("\n"),
                                    course.suggestedSemester,
                                ),
                            )
                            if (!course.exemption.isNullOrBlank()) {
                                ProgressCourseField(
                                    stacked, stringResource(Res.string.exemption_information), course.exemption,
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
internal fun StudyProgressCourse.suggestedTermLabel(): String {
    val terms = suggestedSemesters
    if (terms.isEmpty()) {
        return if (semesterNumbers().isEmpty()) stringResource(Res.string.progress_unspecified_semester)
        else stringResource(Res.string.progress_semester_number, suggestedSemester)
    }
    return stringResource(Res.string.progress_suggested_term) + " " + terms.joinToString(" / ")
}

@Composable
internal fun StudyProgressCourse.creditValue(): String {
    if (needsConfirmation || (earnedCredits != 0.0 && earnedCredits != credits)) {
        return progressCreditFraction(earnedCredits, credits)
    }
    return stringResource(
        if (credits == 1.0) Res.string.single_credit else Res.string.credit_count,
        credit(credits),
    )
}

@Composable
private fun ProgressCourseField(stacked: Boolean, label: String, value: String) {
    val display = value.ifBlank { stringResource(Res.string.not_provided) }
    val style = MaterialTheme.typography.bodyMedium
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    if (stacked) {
        Column {
            Text(label, style = style, color = labelColor)
            Text(display, style = style)
        }
    } else {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(2f), style = style, color = labelColor)
            Text(display, Modifier.weight(3f), style = style)
        }
    }
}
