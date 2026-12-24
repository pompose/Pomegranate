package com.chow.pomegranate.ui.screen.electricity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.ElectricityRepository
import com.chow.pomegranate.repository.ElectricityRoomRepository
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.service.electricity.*
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.runSuspendCatching
import com.chow.pomegranate.utils.toCampusInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import org.koin.core.annotation.KoinViewModel
import kotlin.time.Clock

internal enum class ElectricityTab(private val days: Int? = null) {
    Yesterday, Week(7), Month(30), Custom;

    fun range(today: LocalDate): Pair<LocalDate, LocalDate>? {
        val length = days ?: return null
        return today.minus(length, DateTimeUnit.DAY) to today.minus(1, DateTimeUnit.DAY)
    }
}

internal data class RoomMeterSettings(val refreshTime: LocalTime, val threshold: Double)

internal data class UsagePage(
    val usage: ElectricityUsage? = null,
    val loading: Boolean = false,
    val error: ElectricityFailure? = null,
)

internal data class ElectricityUiState(
    val demo: Boolean = false,
    val today: LocalDate,
    val roomsLoaded: Boolean = false,
    val room: ElectricityRoom? = null,
    val latest: ElectricityRecord? = null,
    val latestLoaded: Boolean = false,
    val updatedAtMillis: Long? = null,
    val latestLoading: Boolean = false,
    val refreshing: Boolean = false,
    val latestError: ElectricityFailure? = null,
    val yesterday: ElectricityUsage? = null,
    val tab: ElectricityTab = ElectricityTab.Yesterday,
    val customRange: Pair<LocalDate, LocalDate>? = null,
    val pages: Map<ElectricityTab, UsagePage> = emptyMap(),
    val roomSettings: Map<String, RoomMeterSettings> = emptyMap(),
    val initialSelection: Boolean = true,
) {
    // 本地宿舍和演示读数就绪后一起展示，避免首帧误显示未选房间。
    val showContent get() = roomsLoaded && (!initialSelection || !demo || room == null || latestLoaded || latestError != null)
    val failure get() = latestError ?: pages[tab]?.error
    val canRefresh get() = room != null && !latestLoading && pages[tab]?.loading != true && !refreshing
    val threshold get() = roomSettings[room?.code]?.threshold ?: LOW_BALANCE_THRESHOLD
    val refreshTime get() = roomSettings[room?.code]?.refreshTime ?: defaultMeterRefreshTime
    val lowBalance get() = latest?.remainingValue?.let { it < threshold } == true

    fun rangeFor(period: ElectricityTab): Pair<LocalDate, LocalDate>? =
        if (period == ElectricityTab.Custom) customRange else period.range(today)

    fun withPage(period: ElectricityTab, page: UsagePage) = copy(pages = pages + (period to page))

    fun withCustomRange(start: LocalDate, end: LocalDate): ElectricityUiState {
        val range = start to end
        return copy(
            tab = ElectricityTab.Custom,
            customRange = range,
            pages = if (range == customRange) pages else pages - ElectricityTab.Custom,
        )
    }

    fun forRefresh(date: LocalDate) = copy(
        refreshing = true,
        today = date,
        // 当前页保留原数据直到新结果就绪，其他页在下次选中时再查。
        pages = pages.filterKeys { it == tab && (date == today || it == ElectricityTab.Custom) },
    )

    fun withRoom(selected: ElectricityRoom?, date: LocalDate): ElectricityUiState {
        // 首次展示后只更新房间相关数据，保留所选时间段。
        return ElectricityUiState(
            demo = demo, today = date, roomsLoaded = true, room = selected,
            initialSelection = !roomsLoaded, roomSettings = roomSettings,
            tab = if (selected == null) ElectricityTab.Yesterday else tab,
            customRange = customRange,
        )
    }
}

/** 电控系统按北京时间抄表。 */
internal fun electricityToday(): LocalDate =
    Clock.System.now().toLocalDateTime(campusZone).date

@KoinViewModel
internal class ElectricityViewModel(
    private val demoMode: DemoModeRepository,
    private val queries: ElectricityRepository,
    private val alerts: MeterAlertRepository,
    private val rooms: ElectricityRoomRepository,
) : ViewModel() {
    private val state = MutableStateFlow(ElectricityUiState(today = electricityToday()))
    val uiState: StateFlow<ElectricityUiState> = state.asStateFlow()

    // 返回用电页会重建顶部栏，同一次更新只提示一次。
    private var lastShownTimestamp: Long? = null

    internal fun consumeTimestamp(timestamp: Long): Boolean {
        if (timestamp != state.value.updatedAtMillis || timestamp == lastShownTimestamp) return false
        lastShownTimestamp = timestamp
        return true
    }

    // 重试入口取自页面状态，Snackbar 只消费本次请求的结果。
    private val failureEvents = Channel<ElectricityFailure?>(Channel.CONFLATED)
    val failures = failureEvents.receiveAsFlow()

    private var checkJob: Job? = null
    private val usageJobs = mutableMapOf<ElectricityTab, Job>()

    private fun cancelUsage() {
        usageJobs.values.forEach { it.cancel() }
        usageJobs.clear()
    }

    init {
        // 快速返回时，等后台初始化和查询协程退出后再关闭当前页面的客户端。
        val _ = viewModelScope.coroutineContext.job.invokeOnCompletion { queries.close() }
        viewModelScope.launch {
            demoMode.isEnabled()
            demoMode.enabled.filterNotNull().collectLatest { demo -> loadSelection(demo) }
        }
    }

    private suspend fun loadSelection(demo: Boolean) = coroutineScope {
        checkJob?.cancel()
        cancelUsage()
        state.value = ElectricityUiState(demo = demo, today = electricityToday())
        launch {
            alerts.observe(demo).catch { emit(MeterConfig()) }.collect { config ->
                val settings = config.subscriptions.mapValues { (_, options) ->
                    RoomMeterSettings(
                        options.refreshTime,
                        options.threshold.takeIf { options.low }?.toDoubleOrNull() ?: LOW_BALANCE_THRESHOLD,
                    )
                }
                state.value = state.value.copy(roomSettings = settings)
            }
        }
        rooms.observe(demo).map { it.firstOrNull() }.distinctUntilChanged().collect { room ->
            checkJob?.cancel()
            cancelUsage()
            state.value = state.value.withRoom(room, electricityToday())
            if (room != null) {
                submitRoom()
                loadUsage()
            }
        }
    }

    fun submitRoom() {
        checkJob?.cancel()
        val current = state.value
        val room = current.room ?: return
        val today = current.today
        failureEvents.trySend(null).getOrThrow()
        state.value = current.copy(latestLoading = true, latestError = null)
        checkJob = viewModelScope.launch {
            try {
                val result = queries.check(room, today)
                if (state.value.room?.key != room.key) return@launch
                state.value = state.value.copy(
                    latest = result.latest,
                    latestLoaded = true,
                    updatedAtMillis = Clock.System.now().toEpochMilliseconds(),
                    latestLoading = false,
                    latestError = null,
                    yesterday = electricityUsageFor(
                        result.recent,
                        today.minus(1, DateTimeUnit.DAY),
                        today.minus(1, DateTimeUnit.DAY),
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ElectricityException) {
                if (state.value.room?.key != room.key) return@launch
                applyLatestFailure(error.failure)
            } catch (_: Exception) {
                if (state.value.room?.key != room.key) return@launch
                applyLatestFailure(ElectricityFailure.Response)
            }
        }
    }

    private fun applyLatestFailure(failure: ElectricityFailure) {
        val notFound = failure == ElectricityFailure.RoomNotFound || failure == ElectricityFailure.BuildingNotFound
        state.value = state.value.copy(
            latest = if (notFound) null else state.value.latest,
            latestLoaded = if (notFound) false else state.value.latestLoaded,
            latestLoading = false,
            latestError = failure,
            updatedAtMillis = null,
            yesterday = if (notFound) null else state.value.yesterday,
        )
        if (!state.value.refreshing) failureEvents.trySend(failure).getOrThrow()
    }

    fun selectTab(tab: ElectricityTab) {
        if (tab == state.value.tab) return
        state.value = state.value.copy(tab = tab)
        failureEvents.trySend(null).getOrThrow()
        loadUsage()
    }

    fun selectRange(start: LocalDate, end: LocalDate) {
        if (start > end || end > state.value.today) return
        state.value = state.value.withCustomRange(start, end)
        loadUsage()
    }

    fun retryUsage() = loadUsage(force = true)

    private fun loadUsage(force: Boolean = false) {
        val current = state.value
        val room = current.room ?: return
        val tab = current.tab
        val (start, end) = current.rangeFor(tab) ?: return
        val page = current.pages[tab]
        if (!force && page != null) return
        usageJobs[tab]?.cancel()
        failureEvents.trySend(null).getOrThrow()
        state.value = current.withPage(tab, UsagePage(usage = page?.usage, loading = true))
        usageJobs[tab] = viewModelScope.launch {
            val result = runSuspendCatching { queries.usage(room, start, end) }
            ensureActive()
            val error = result.exceptionOrNull()?.let {
                (it as? ElectricityException)?.failure ?: ElectricityFailure.Response
            }
            state.value = state.value.withPage(tab, UsagePage(result.getOrNull() ?: page?.usage, error = error))
            if (error != null && state.value.tab == tab && !state.value.refreshing) failureEvents.trySend(error).getOrThrow()
        }
    }

    suspend fun refreshDaily(refreshTime: LocalTime) {
        while (true) {
            val now = Clock.System.now()
            val next = nextMeterRefresh(now, refreshTime, missingReading = true)
            delay(next - now)
            val today = electricityToday()
            val firstCheck = next == today.atTime(refreshTime).toCampusInstant()
            if ((firstCheck || state.value.latest?.date != today) && !alerts.paused(today)) refresh()
        }
    }

    fun refresh() {
        val current = state.value
        if (!current.canRefresh) return
        cancelUsage()
        state.value = current.forRefresh(electricityToday())
        submitRoom()
        loadUsage(force = true)
        val check = checkJob ?: return
        val usage = usageJobs[current.tab]
        viewModelScope.launch {
            check.join()
            usage?.join()
            if (checkJob !== check || check.isCancelled) return@launch
            val updated = state.value
            state.value = updated.copy(
                refreshing = false,
                updatedAtMillis = if (updated.failure == null) Clock.System.now().toEpochMilliseconds() else null,
            )
            state.value.failure?.let { failureEvents.trySend(it).getOrThrow() }
        }
    }
}
