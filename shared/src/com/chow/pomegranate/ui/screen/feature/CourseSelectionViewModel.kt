package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.Res
import com.chow.pomegranate.campus_direct_hint
import com.chow.pomegranate.course_round_unavailable
import com.chow.pomegranate.i18n.AcademicStateException
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.repository.CourseSearchFilters
import com.chow.pomegranate.repository.CourseSelectionOverview
import com.chow.pomegranate.repository.CourseSelectionRepository
import com.chow.pomegranate.repository.hasNextPage
import com.chow.pomegranate.repository.NumberedPager
import com.chow.pomegranate.repository.TimetableRepository
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionState
import com.chow.pomegranate.session.isLoggedInWithWait
import com.chow.pomegranate.session_expired
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.jetbrains.compose.resources.StringResource
import org.koin.core.annotation.KoinViewModel
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 切换搜索类型时仅保留主框原文，弹窗中的另一项关键词不参与新查询。 */
internal data class CourseSearchTerms(val course: String, val teacher: String) {
    fun switchTo(byTeacher: Boolean): CourseSearchTerms =
        if (byTeacher) CourseSearchTerms("", course) else CourseSearchTerms(teacher, "")
}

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

        fun matchesInput(course: String, teacher: String): Boolean =
            query == course && filters.teacher == teacher.trim()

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
            return copy(category = target, filtersByCategory = updated)
        }
    }
}

enum class CourseSelectionNotice { SearchFailed }

@KoinViewModel
class CourseSelectionViewModel(
    private val repository: CourseSelectionRepository,
    private val session: SessionManager,
    private val timetables: TimetableRepository,
    val workspace: com.chow.pomegranate.repository.CourseSelectionWorkspace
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
    private var creditsRequest: Job? = null
    private var selectedRequest: Job? = null
    private var pendingRefresh = false
    private var logRequest: Job? = null
    private var timetableRequest: Job? = null
    private val pages = NumberedPager<CourseSearchResponse>(viewModelScope)
    private val categories = CourseCategoryPages()

    private suspend fun findCourses(
        current: CourseSelectionUiState.Success,
        append: Boolean = false,
    ): CourseMatches {
        val ownerKey = workspace.state.value.key
        val previous = if (append) categories[current] else null
        val first = previous?.let { it.lastPage + 1 } ?: 0
        suspend fun fetch(number: Int) =
            pages.load(number, number == 0, { key, batch -> batch.hasNextPage(key) }) { key ->
                repository.searchPage(current.query, current.category, key, filters = current.filters)
            }.also { runSuspendCatching { workspace.refreshFavorites(current.category, it.items, ownerKey) } }

        val matches = if (current.category.supportsCourseFilters) {
            // 教务系统已经按课程和教师筛选，直接使用返回的这一页。
            val result = fetch(first)
            CourseMatches(result.items.distinctBy { it.id }, first, result.hasNextPage(first))
        } else {
            loadCourseMatches(current.query, first) { number ->
                categories.page(current, number) { fetch(number) }
            }
        }
        currentCoroutineContext().ensureActive()
        return categories.store(current, matches, previous)
    }

    init {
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
            return CourseSelectionUiState.Waiting(next, next.startTime.toInstant(TimeZone.of("Asia/Shanghai")))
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
        entryRequest = viewModelScope.launch {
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
                search(effective.query)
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
    ): CourseSelectionUiState.Success? {
        if (category == current.category) return current
        val target = current.withFilters(category, preferenceMode = workspace.state.value.preferenceMode)
        val saved = categories[target] ?: return null
        return target.copy(searchResults = saved.items, hasMore = saved.hasMore, isSearching = false, appendError = false)
    }

    /** 防抖和键盘提交在主线程串行处理，按最新状态拦截已发出的同一查询。 */
    fun submitKeyword(category: CourseSelectCategory, course: String, teacher: String, retry: Boolean = false) {
        val latest = uiState.value as? CourseSelectionUiState.Success ?: return
        if (latest.category != category || isRefreshing.value) return
        if (latest.matchesInput(course, teacher) && !(retry && latest.appendError)) return
        search(course, filters = latest.filters.copy(teacher = teacher.trim()))
    }

    fun search(
        query: String,
        category: CourseSelectCategory? = null,
        filters: CourseSearchFilters? = null,
        append: Boolean = false
    ) {
        val previous = uiState.value as? CourseSelectionUiState.Success ?: return
        if (append && (!previous.hasMore || previous.isSearching || previous.query != query || isRefreshing.value)) return
        searchRequest?.cancel()
        val current = previous.withFilters(
            category ?: previous.category, filters, workspace.state.value.preferenceMode,
        ).copy(
            query = query,
            searchResults = if (append) previous.searchResults else emptyList(),
            hasMore = append && previous.hasMore,
            isSearching = true,
            notice = null,
            appendError = false
        )
        if (!append) {
            // 相同页码也可能属于不同分类，切换后不能复用旧 PagingSource 的请求闭包。
            pages.reset()
            val cached = when {
                !current.category.supportsCourseFilters -> categories.localMatches(current)
                previous.category != current.category -> categories[current]
                else -> null
            }
            cached?.let { saved ->
                uiState.value = current.copy(
                    searchResults = saved.items, hasMore = saved.hasMore, isSearching = false,
                )
                return
            }
        }
        uiState.value = current
        searchRequest = viewModelScope.launch {
            try {
                val result = findCourses(current, append)
                // 日志请求可能同时完成，保留它更新的状态。
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.copy(
                    searchResults = result.items,
                    hasMore = result.hasMore,
                    isSearching = false
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                val latest = uiState.value as? CourseSelectionUiState.Success ?: return@launch
                uiState.value = latest.copy(
                    isSearching = false,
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

    // 基础与必修课、选修课缓存原始页，供本地模糊搜索使用。刷新时一并清空。
    private class Source(val filters: CourseSearchFilters) {
        val pages = mutableMapOf<Int, CourseSearchResponse>()
        val fullPages = mutableSetOf<List<String>>()
    }

    private val sources = mutableMapOf<CourseSelectCategory, Source>()

    suspend fun page(
        state: CourseSelectionUiState.Success,
        number: Int,
        fetch: suspend () -> CourseSearchResponse,
    ): CourseSearchResponse {
        val source = sources[state.category]?.takeIf { it.filters == state.filters }
            ?: Source(state.filters).also { sources[state.category] = it }
        return source.pages.getOrPut(number) {
            val result = fetch()
            // 无总数时满页表示还有下一页，防止教务重复返回同一页导致无限请求。
            if (result.filteredCount < 0 && result.hasNextPage(number) &&
                !source.fullPages.add(result.items.map { it.id })
            ) result.copy(items = emptyList()) else result
        }
    }

    fun localMatches(state: CourseSelectionUiState.Success): CourseMatches? {
        val source = sources[state.category]?.takeIf { it.filters == state.filters } ?: return null
        val last = source.pages.size - 1
        val finalPage = source.pages[last] ?: return null
        val keyword = CourseKeyword(state.query)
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

/** 自动跳过未命中的页，直到找到匹配项或到达末页。 */
internal suspend fun loadCourseMatches(
    query: String,
    first: Int,
    fetch: suspend (Int) -> CourseSearchResponse,
): CourseMatches {
    val keyword = CourseKeyword(query)
    var number = first
    while (true) {
        currentCoroutineContext().ensureActive()
        val result = fetch(number)
        val items = result.items.filter { keyword.matches(it) }
        val more = result.hasNextPage(number)
        if (items.isNotEmpty() || !more) {
            return CourseMatches(items.distinctBy { it.id }, number, more)
        }
        number++
    }
}
