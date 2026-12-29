package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.Res
import com.chow.pomegranate.campus_direct_hint
import com.chow.pomegranate.course_round_unavailable
import com.chow.pomegranate.i18n.AcademicStateException
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.repository.ClassroomReplacementRepository
import com.chow.pomegranate.repository.ClassroomReplacements
import com.chow.pomegranate.repository.NameReplacementTarget
import com.chow.pomegranate.repository.CourseSearchFilters
import com.chow.pomegranate.repository.CourseSelectionOverview
import com.chow.pomegranate.repository.CourseSelectionRepository
import com.chow.pomegranate.repository.hasNextPage
import com.chow.pomegranate.repository.NumberedPager
import com.chow.pomegranate.repository.TimetableRepository
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionState
import com.chow.pomegranate.session.academicAction
import com.chow.pomegranate.session.isLoggedInWithWait
import com.chow.pomegranate.session_expired
import com.chow.pomegranate.utils.runSuspendCatching
import com.chow.pomegranate.utils.toCampusInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.koin.core.annotation.KoinViewModel
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal val CourseSelectCategory.requiresFilters: Boolean
    get() = supportsCourseFilters && this != CourseSelectCategory.General

data class CourseSearchProgress(val searched: Int = 0, val total: Int? = null)

sealed interface CourseSelectionUiState {
    data object Loading : CourseSelectionUiState
    data object NotLoggedIn : CourseSelectionUiState
    data class LoginFailed(val reason: StringResource) : CourseSelectionUiState
    class Waiting(
        val nextRound: CourseSystemEntrance?,
        val retryAt: Instant,
        val retryNumber: Int = 0,
    ) : CourseSelectionUiState

    data class Error(val throwable: Throwable) : CourseSelectionUiState
    data class Success(
        val overview: CourseSelectionOverview,
        val query: String = "",
        val category: CourseSelectCategory = CourseSelectCategory.General,
        val searchResults: List<SelectableCourse> = emptyList(),
        val hasMore: Boolean = false,
        val searchProgress: CourseSearchProgress = CourseSearchProgress(),
        val otherQueries: Map<CourseSelectCategory, String> = emptyMap(),
        val searchVersion: Long = 0,
        val filtersByCategory: Map<CourseSelectCategory, CourseSearchFilters> = emptyMap(),
        val isSearching: Boolean = false,
        val isOperating: Boolean = false,
        val appendError: Boolean = false,
        val notice: CourseSelectionNotice? = null,
        val creditsFailed: Boolean = false,
        val selectedFailed: Boolean = false,
        val logs: List<CourseDropLog>? = null,
        val loadingLogs: Boolean = false,
        val logError: Throwable? = null,
        val timetable: SelectedCourseTimetable? = null,
        val loadingTimetable: Boolean = false,
        val timetableError: Throwable? = null,
    ) : CourseSelectionUiState {
        val filters: CourseSearchFilters get() = filtersFor(category)

        val quickSearch: Boolean get() = category.requiresFilters && !filters.hasNonCampusConditions
        val needsFilters: Boolean get() = quickSearch && query.isBlank()
        val serverFilters: CourseSearchFilters
            get() = when {
                quickSearch -> filters.copy(courseName = query.trim(), campus = null)
                category.requiresFilters -> filters.copy(campus = null)
                else -> filters
            }

        // 只有通识课接口接受校区参数。其他分类共用原始页，按记录中的 xqid 过滤。
        val localCampus: Campus? get() = filters.campus.takeIf { category.requiresFilters }
        val localQuery: String get() = if (quickSearch) "" else query

        fun queryFor(target: CourseSelectCategory): String =
            if (target == category) query else otherQueries[target].orEmpty()

        fun filtersFor(target: CourseSelectCategory): CourseSearchFilters =
            filtersByCategory[target] ?: CourseSearchFilters()

        /** 与分页结果分开保存，刷新列表时保留同一轮次的筛选。 */
        fun withFilters(
            target: CourseSelectCategory,
            selection: CourseSearchFilters? = null,
            preferenceMode: Boolean = false,
        ): Success {
            val filters = (selection ?: filtersFor(target)).forCategory(target)
            val effective = if (preferenceMode) filters.copy(filterFull = false) else filters
            val updated = when {
                effective == CourseSearchFilters() -> filtersByCategory - target
                effective == filtersByCategory[target] -> filtersByCategory
                else -> filtersByCategory + (target to effective)
            }
            // 本地关键词不能在清空筛选时变成发给教务的课程名，反向切换也不能叠加旧条件。
            val modeChanged = target.requiresFilters && filtersFor(target).hasNonCampusConditions != effective.hasNonCampusConditions
            val retained = when {
                category == target -> otherQueries
                query.isEmpty() -> otherQueries - target
                else -> (otherQueries - target) + (category to query)
            }
            return copy(
                category = target,
                query = if (modeChanged) "" else queryFor(target),
                otherQueries = retained,
                filtersByCategory = updated,
            )
        }
    }
}

enum class CourseSelectionNotice { SearchFailed }

@KoinViewModel
class CourseSelectionViewModel(
    private val repository: CourseSelectionRepository,
    private val session: SessionManager,
    private val timetables: TimetableRepository,
    val workspace: com.chow.pomegranate.repository.CourseSelectionWorkspace,
    replacements: ClassroomReplacementRepository,
) : ViewModel() {
    val uiState: StateFlow<CourseSelectionUiState>
        field = MutableStateFlow<CourseSelectionUiState>(CourseSelectionUiState.Loading)
    val isRefreshing: StateFlow<Boolean>
        field = MutableStateFlow(false)
    val operationNotice = repository.operationNotice
    fun consumeOperationNotice() = repository.consumeOperationNotice()
    private var entryRequest: Job? = null
    private var openingSignal: CompletableDeferred<Unit>? = null
    private var searchRequest: Job? = null
    private var searchVersion = 0L
    private var creditsRequest: Job? = null
    private var selectedRequest: Job? = null
    private var pendingRefresh = false
    private var logRequest: Job? = null
    private var timetableRequest: Job? = null
    private val pages = NumberedPager<CourseSearchResponse>(viewModelScope)
    private val categories = CourseCategoryPages()
    private var courseNames = ClassroomReplacements(target = NameReplacementTarget.Course)

    private suspend fun findCourses(
        current: CourseSelectionUiState.Success,
        append: Boolean = false,
    ): CourseMatches {
        val ownerKey = workspace.state.value.key
        val previous = if (append) categories[current] else null
        // 追加失败前可能已有若干页未命中。重试直接从失败页开始，不重复消耗本批预算。
        val first = categories.nextPage(current)
        val names = courseNames
        val filters = current.serverFilters
        suspend fun fetch(number: Int) =
            pages.load(number, number == 0, { key, batch -> batch.hasNextPage(key) }) { key ->
                repository.searchPage(
                    filters.courseName, current.category, key, filters = filters, courseNames = names,
                )
            }.also { runSuspendCatching { workspace.refreshFavorites(current.category, it.items, ownerKey) } }

        val matches = loadCourseMatches(
            current.localQuery, first,
            maxPages = if (current.category.supportsCourseFilters) 3 else Int.MAX_VALUE,
            names = names,
            campus = current.localCampus,
        ) { number ->
            categories.page(current, number) { fetch(number) }
        }
        currentCoroutineContext().ensureActive()
        return categories.store(current, matches, previous)
    }

    init {
        viewModelScope.launch {
            var initialized = false
            replacements.rules
                .map { entries -> entries.filter { it.target == NameReplacementTarget.Course } }
                .distinctUntilChanged()
                .collect { rules ->
                    courseNames = ClassroomReplacements(rules, NameReplacementTarget.Course)
                    val current = uiState.value as? CourseSelectionUiState.Success
                    if (initialized || current?.query?.isNotBlank() == true ||
                        current?.filters?.courseName?.isNotBlank() == true
                    ) {
                        categories.clear()
                        if (current != null && !isRefreshing.value) search()
                    }
                    initialized = true
                }
        }
        viewModelScope.launch {
            var initialized = false
            var owner: LocalAccount? = null
            combine(session.localAccount, session.state, ::Pair).distinctUntilChanged().collect { (account, status) ->
                if (initialized && owner == account) {
                    val current = uiState.value
                    if (status == SessionState.Active &&
                        (current == CourseSelectionUiState.NotLoggedIn || current is CourseSelectionUiState.LoginFailed)
                    ) {
                        refresh(manual = false)
                    } else if (status == SessionState.Expired && account != null) {
                        pendingRefresh = false
                        entryRequest?.cancelAndJoin()
                        cancelQueries()
                        uiState.value = CourseSelectionUiState.LoginFailed(Res.string.session_expired)
                    }
                    return@collect
                }
                owner = account
                initialized = true
                pendingRefresh = false
                entryRequest?.cancelAndJoin()
                cancelQueries()
                workspace.invalidate()
                repository.consumeOperationNotice()
                isRefreshing.value = false
                uiState.value = CourseSelectionUiState.Loading
                // 打开选课页或切换账号，和用户主动刷新一样允许立即恢复登录。
                refresh(manual = true)
            }
        }
    }

    private fun cancelQueries() {
        searchRequest?.cancel()
        creditsRequest?.cancel()
        selectedRequest?.cancel()
        logRequest?.cancel()
        timetableRequest?.cancel()
    }

    fun refresh() = refresh(manual = true)

    internal suspend fun checkOpening(waiting: CourseSelectionUiState.Waiting, early: Boolean = false) {
        if (uiState.value !== waiting) return
        if (early && session.state.value != SessionState.Active) return
        // 到点唤醒仍在等待响应的提前检查，共用一次进入和页面初始化。
        if (!early && isRefreshing.value) {
            openingSignal?.complete(Unit)
            entryRequest?.join()
        }
        if (uiState.value === waiting && !isRefreshing.value) refresh(manual = false, early = early)
    }

    private fun entryFailure(
        error: Exception,
        automatic: CourseSelectionUiState.Waiting?,
        early: Boolean,
    ): CourseSelectionUiState {
        // 入口请求可能触发 Cookie 失效后的自动重登。
        if (error.loginMessageResource != null || session.state.value != SessionState.Active) {
            return CourseSelectionUiState.LoginFailed(error.loginMessageResource ?: Res.string.campus_direct_hint)
        }
        val unavailable = error is CourseRoundUnavailable && error.resource == Res.string.course_round_unavailable
        val retryable = error !is AcademicStateException || error is CourseRoundUnavailable
        // 开放前被拒绝或网络抖动时保留原倒计时，不消耗到点后的重试次数。
        if (early && retryable && automatic != null) return automatic
        val next = (error as? CourseRoundUnavailable)?.nextRound
        if (next != null) {
            return CourseSelectionUiState.Waiting(next, next.startTime.toCampusInstant())
        }
        // 只在到点后快速重试。登录、连接切换和账号状态错误需要用户处理。
        if (automatic != null && (automatic.nextRound != null || automatic.retryNumber > 0) &&
            automatic.retryNumber < 3 && retryable
        ) {
            val delay = (1 shl automatic.retryNumber).seconds
            return CourseSelectionUiState.Waiting(null, Clock.System.now() + delay, automatic.retryNumber + 1)
        }
        // 学校仍未开放时恢复低频检查。其他错误交给用户手动重试。
        return if (unavailable) CourseSelectionUiState.Waiting(null, Clock.System.now() + 15.seconds)
        else CourseSelectionUiState.Error(error)
    }

    private fun refresh(manual: Boolean, early: Boolean = false) {
        val waiting = uiState.value as? CourseSelectionUiState.Waiting
        val opening = waiting?.nextRound != null
        if (isRefreshing.value) {
            // 倒计时和到点重试期间的下拉刷新复用当前检查，成功后不再重载课程。
            if (!opening && (waiting?.retryNumber ?: 0) == 0) pendingRefresh = true
            return
        }
        isRefreshing.value = true
        // 手动刷新仍查询最新公告，只有自动提前检查才尝试尚未到点的缓存入口。
        val signal = if (opening && (early || manual)) CompletableDeferred<Unit>() else null
        openingSignal = signal
        val previous = uiState.value as? CourseSelectionUiState.Success
        cancelQueries()
        pages.reset()
        categories.clear()
        entryRequest = viewModelScope.launch(academicAction(manual)) {
            uiState.value = previous?.copy(isSearching = false, loadingLogs = false)
                ?: waiting ?: CourseSelectionUiState.Loading
            try {
                // 倒计时结束时允许立即登录一次，后续重试和定时检查仍遵守冷却期。
                val immediateLogin = manual || (!early && waiting?.nextRound != null)
                val ready = runSuspendCatching { session.isLoggedInWithWait(manual = immediateLogin) }
                if (ready.getOrNull() != true) {
                    currentCoroutineContext().ensureActive()
                    uiState.value = when {
                        session.localAccount.first() == null -> CourseSelectionUiState.NotLoggedIn
                        session.state.value == SessionState.Expired ->
                            CourseSelectionUiState.LoginFailed(Res.string.session_expired)
                        else -> CourseSelectionUiState.LoginFailed(
                            ready.exceptionOrNull()?.loginMessageResource ?: Res.string.campus_direct_hint,
                        )
                    }
                    return@launch
                }
                val entrance = try {
                    repository.enterRound(
                        earlyStart = if (early) waiting?.nextRound?.startTime else null,
                        opening = signal,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    // 到点已补发过请求时，按正式检查处理失败，避免立即再发第三次。
                    val updatedRound = (error as? CourseRoundUnavailable)?.nextRound
                    val beforeOpening = signal?.isCompleted == false && waiting != null &&
                        Clock.System.now() < waiting.retryAt && (early || updatedRound == null)
                    uiState.value = entryFailure(error, waiting, beforeOpening)
                    return@launch
                }
                val overview = CourseSelectionOverview(entrance)
                workspace.activate(overview)
                currentCoroutineContext().ensureActive()
                val current = previous?.takeIf {
                    it.overview.entrance.id == overview.entrance.id &&
                        it.overview.entrance.semester == overview.entrance.semester
                }?.copy(
                    overview = overview,
                    creditsFailed = false,
                    selectedFailed = false,
                    logs = null,
                    logError = null,
                    loadingLogs = false,
                    timetable = null,
                    timetableError = null,
                    loadingTimetable = false,
                    appendError = false
                ) ?: CourseSelectionUiState.Success(overview)
                val effective = current.withFilters(current.category, preferenceMode = workspace.state.value.preferenceMode)
                // 轮次有效即可进入。各页独立加载，任何一页失败都保留其他页。
                uiState.value = effective
                search()
                loadSelected()
                loadCredits()
                if (previous?.logs != null || previous?.loadingLogs == true || previous?.logError != null) loadLogs()
                val account = session.localAccount.first()
                if (previous?.loadingTimetable == true || previous?.timetable != null || previous?.timetableError != null ||
                    account != null && runSuspendCatching { timetables.isAutoGenerationEnabled(account) }.getOrDefault(false)
                ) loadTimetable()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                uiState.value = CourseSelectionUiState.Error(error)
            } finally {
                openingSignal = null
                isRefreshing.value = false
                if (pendingRefresh) {
                    pendingRefresh = false
                    currentCoroutineContext().ensureActive()
                    refresh()
                }
            }
        }
    }

    /** 滑动经过的相邻页只读缓存，不发起搜索或中断当前页。 */
    internal fun categoryPage(
        current: CourseSelectionUiState.Success, category: CourseSelectCategory,
    ): CourseSelectionUiState.Success {
        if (category == current.category) return current
        val target = current.withFilters(category, preferenceMode = workspace.state.value.preferenceMode)
        // 待输入筛选条件的分类不会发请求，直接显示提示。其他未缓存页与停稳后的搜索共用加载状态。
        if (!target.needsFilters) categories[target]?.let { return target.withResults(it) }
        return target.copy(
            searchResults = emptyList(),
            hasMore = false,
            searchProgress = CourseSearchProgress(),
            isSearching = !target.needsFilters,
            appendError = false,
            notice = null,
        )
    }

    private fun CourseSelectionUiState.Success.withResults(matches: CourseMatches) = copy(
        searchResults = matches.items,
        searchProgress = categories.progress(this),
        hasMore = matches.hasMore,
        isSearching = false,
        appendError = false,
    )

    fun submitKeyword(category: CourseSelectCategory, query: String, retry: Boolean = false) {
        val latest = uiState.value as? CourseSelectionUiState.Success ?: return
        if (latest.category != category || isRefreshing.value) return
        if (latest.query != query) search(query, debounce = !retry)
        else if (retry && latest.appendError) continueSearch(latest, retry = true)
    }

    internal fun continueSearch(page: CourseSelectionUiState.Success, retry: Boolean = false) {
        val latest = uiState.value as? CourseSelectionUiState.Success ?: return
        if (latest.category != page.category || latest.searchVersion != page.searchVersion ||
            latest.isSearching || isRefreshing.value || retry != latest.appendError
        ) return
        if (latest.hasMore) search(loadMore = true)
        else if (retry) search()
    }

    internal fun search(
        query: String? = null,
        category: CourseSelectCategory? = null,
        filters: CourseSearchFilters? = null,
        loadMore: Boolean = false,
        debounce: Boolean = false,
    ) {
        val previous = uiState.value as? CourseSelectionUiState.Success ?: return
        if (loadMore && (!previous.hasMore || previous.isSearching || isRefreshing.value)) return
        searchRequest?.cancel()
        val target = previous.withFilters(
            category ?: previous.category, filters, workspace.state.value.preferenceMode,
        )
        // 志愿模式可能在滚动时取消“过滤已满”。条件变更后必须从第一页开始。
        val append = loadMore && target.category == previous.category && target.filters == previous.filters &&
            query == null
        val current = target.copy(
            query = query ?: target.query,
            searchVersion = ++searchVersion,
            searchResults = if (append) previous.searchResults else emptyList(),
            hasMore = append && previous.hasMore,
            searchProgress = if (append) previous.searchProgress else CourseSearchProgress(),
            isSearching = true,
            notice = null,
            appendError = false
        )
        if (!append) {
            // 相同页码也可能属于不同分类，切换后不能复用旧 PagingSource 的请求闭包。
            pages.reset()
            if (current.needsFilters) {
                uiState.value = current.copy(isSearching = false)
                return
            }
            // 另一关键词的查询被中断时，原始缓存可能已比上次展示的结果多了几页。
            val cached = categories.localMatches(current, courseNames) ?: categories[current]
            cached?.let { saved ->
                uiState.value = current.withResults(saved)
                return
            }
        }
        uiState.value = current
        searchRequest = viewModelScope.launch(academicAction(query != null || filters != null)) {
            try {
                // 缓存命中立即显示，只对输入引起的网络请求防抖。
                if (debounce && current.query.isNotBlank() && current.category.supportsCourseFilters) delay(400)
                val result = findCourses(current, append)
                currentCoroutineContext().ensureActive()
                // 日志请求可能同时完成，保留它更新的状态。
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.withResults(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                pages.reset()
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.copy(
                    isSearching = false,
                    searchProgress = categories.progress(latest),
                    notice = CourseSelectionNotice.SearchFailed,
                    appendError = true
                )
            }
        }
    }

    fun loadCredits() {
        val current = uiState.value as? CourseSelectionUiState.Success ?: return
        if (creditsRequest?.isActive == true || current.overview.credits != null) return
        uiState.value = current.copy(creditsFailed = false)
        creditsRequest = viewModelScope.launch {
            val credits = runSuspendCatching { repository.getCredits() }.getOrNull()
            currentCoroutineContext().ensureActive()
            val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
            uiState.value = latest.copy(
                overview = latest.overview.copy(credits = credits),
                creditsFailed = credits == null,
            )
        }
    }

    fun loadSelected() {
        val current = uiState.value as? CourseSelectionUiState.Success ?: return
        if (selectedRequest?.isActive == true || current.overview.selectedCourses != null) return
        uiState.value = current.copy(selectedFailed = false)
        selectedRequest = viewModelScope.launch {
            val selected = runSuspendCatching { repository.getSelected() }.getOrNull()
            currentCoroutineContext().ensureActive()
            val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
            val overview = latest.overview.copy(selectedCourses = selected)
            uiState.value = latest.copy(overview = overview, selectedFailed = selected == null)
            if (selected != null) {
                workspace.updateSelected(selected)
                if (latest.timetable != null || latest.timetableError != null) saveTimetable(overview, latest.timetable)
            }
        }
    }

    // 已选明细和周表的返回顺序不固定。周表请求失败时仍可用已选明细生成。
    private suspend fun saveTimetable(overview: CourseSelectionOverview, timetable: SelectedCourseTimetable?) {
        if (overview.selectedCourses == null) return
        runSuspendCatching {
            val account = session.localAccount.first() ?: return@runSuspendCatching
            timetables.saveSelection(account, overview, timetable)
        }
    }

    fun loadLogs() {
        val current = uiState.value as? CourseSelectionUiState.Success ?: return
        if (current.loadingLogs || current.logs != null) return
        uiState.value = current.copy(loadingLogs = true, logError = null)
        logRequest = viewModelScope.launch {
            try {
                val logs = repository.getDropLogs()
                currentCoroutineContext().ensureActive()
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.copy(logs = logs, loadingLogs = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.copy(loadingLogs = false, logError = error)
            }
        }
    }

    fun consumeNotice() {
        (uiState.value as? CourseSelectionUiState.Success)?.let {
            uiState.value = it.copy(notice = null)
        }
    }

    fun loadTimetable() {
        val current = uiState.value as? CourseSelectionUiState.Success ?: return
        if (current.loadingTimetable || current.timetable != null) return
        uiState.value = current.copy(loadingTimetable = true, timetableError = null)
        timetableRequest = viewModelScope.launch {
            try {
                val account = session.localAccount.first() ?: return@launch
                val overview = current.overview
                val timetable = repository.getTimetable(account, overview.entrance)
                currentCoroutineContext().ensureActive()
                if (session.localAccount.first() != account) return@launch
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                if (latest.overview.entrance != overview.entrance) return@launch
                uiState.value = latest.copy(timetable = timetable, loadingTimetable = false)
                // 本地生成失败不阻断选退课和原始网格的查看。
                saveTimetable(latest.overview, timetable)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.copy(timetableError = error, loadingTimetable = false)
                saveTimetable(latest.overview, null)
            }
        }
    }
}

@KoinViewModel
class CourseOperationViewModel(private val repository: CourseSelectionRepository) : ViewModel() {
    fun operate(route: CourseOperationRoute, onResult: (Result<CourseOperateResult>) -> Unit) {
        viewModelScope.launch {
            val result = try {
                Result.success(
                    when (route.operation) {
                        CourseOperation.Select -> repository.select(
                            route.courseId,
                            CourseSelectCategory.valueOf(route.category)
                        )

                        CourseOperation.Drop -> repository.drop(route.courseId)
                    }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            if (result.getOrNull()?.isSuccess == true) repository.notifyOperation(route.operation == CourseOperation.Drop)
            onResult(result)
        }
    }
}

internal data class CourseMatches(val items: List<SelectableCourse>, val lastPage: Int, val hasMore: Boolean)

/** 每个分类只保留最后一次成功查询，页码以服务端为准（本地搜索可能跳过多页）。 */
internal class CourseCategoryPages {
    private data class Saved(val query: String, val filters: CourseSearchFilters, val matches: CourseMatches)
    private val saved = mutableMapOf<CourseSelectCategory, Saved>()

    // 每个分类只保留一组服务端条件下的原始页，本地关键词不影响缓存。
    private class Source(val filters: CourseSearchFilters) {
        val pages = mutableMapOf<Int, CourseSearchResponse>()
        val fullPages = mutableSetOf<List<String>>()
        var progress = CourseSearchProgress()
    }

    private val sources = mutableMapOf<CourseSelectCategory, Source>()

    suspend fun page(
        state: CourseSelectionUiState.Success,
        number: Int,
        fetch: suspend () -> CourseSearchResponse,
    ): CourseSearchResponse {
        val source = sources[state.category]?.takeIf { it.filters == state.serverFilters }
            ?: Source(state.serverFilters).also {
                saved.remove(state.category)
                sources[state.category] = it
            }
        return source.pages.getOrPut(number) {
            val result = fetch()
            currentCoroutineContext().ensureActive()
            // 无总数时满页表示还有下一页，防止教务重复返回同一页导致无限请求。
            if (result.filteredCount < 0 && result.hasNextPage(number) &&
                !source.fullPages.add(result.items.map { it.id })
            ) return@getOrPut result.copy(items = emptyList())

            // 只累计新加载的原始记录。筛选后的总数不能用整个分类的记录数代替。
            val searched = source.progress.searched + result.items.size
            val total = result.filteredCount.takeIf { it >= 0 }
                ?: result.totalCount.takeIf { it >= 0 && !source.filters.hasConditions }
                ?: source.progress.total
            source.progress = CourseSearchProgress(searched, total?.takeIf { it >= searched })
            result
        }
    }

    fun progress(state: CourseSelectionUiState.Success): CourseSearchProgress =
        sources[state.category]?.takeIf { it.filters == state.serverFilters }?.progress ?: CourseSearchProgress()

    fun nextPage(state: CourseSelectionUiState.Success): Int =
        sources[state.category]?.takeIf { it.filters == state.serverFilters }?.pages?.size ?: 0

    fun localMatches(state: CourseSelectionUiState.Success, names: ClassroomReplacements? = null): CourseMatches? {
        val source = sources[state.category]?.takeIf { it.filters == state.serverFilters } ?: return null
        val last = source.pages.size - 1
        val finalPage = source.pages[last] ?: return null
        val keyword = CourseKeyword(state.localQuery, names, state.localCampus)
        val items = source.pages.values.asSequence().flatMap { it.items }
            .filter { keyword.matches(it) }.distinctBy { it.id }.toList()
        val more = finalPage.hasNextPage(last)
        // 缓存未命中且还有下一页时，交给搜索协程继续查找，已缓存的页不会再次请求。
        if (items.isEmpty() && more) return null
        return store(state, CourseMatches(items, last, more))
    }

    operator fun get(state: CourseSelectionUiState.Success): CourseMatches? =
        saved[state.category]?.takeIf {
            it.query == state.query && it.filters == state.filters
        }?.matches

    fun store(
        state: CourseSelectionUiState.Success, result: CourseMatches, previous: CourseMatches? = null,
    ): CourseMatches {
        val merged = if (previous == null) result else result.copy(
            items = (previous.items + result.items).distinctBy { it.id },
        )
        saved[state.category] = Saved(state.query, state.filters, merged)
        return merged
    }

    fun clear() {
        saved.clear()
        sources.clear()
    }
}

/** 自动跳过未命中的页，直到命中、到达末页或用完本批页数。 */
internal suspend fun loadCourseMatches(
    query: String,
    first: Int,
    maxPages: Int = Int.MAX_VALUE,
    names: ClassroomReplacements? = null,
    campus: Campus? = null,
    fetch: suspend (Int) -> CourseSearchResponse,
): CourseMatches {
    val keyword = CourseKeyword(query, names, campus)
    var number = first
    while (true) {
        currentCoroutineContext().ensureActive()
        val result = fetch(number)
        val items = result.items.filter { keyword.matches(it) }
        val more = result.hasNextPage(number)
        if (items.isNotEmpty() || !more || number - first + 1 >= maxPages) {
            return CourseMatches(items.distinctBy { it.id }, number, more)
        }
        number++
    }
}
