package com.chow.pomegranate.repository

import com.chow.pomegranate.Res
import com.chow.pomegranate.course_round_changed
import com.chow.pomegranate.course_round_unavailable
import com.chow.pomegranate.course_system_reopen
import com.chow.pomegranate.i18n.AcademicStateException
import com.chow.pomegranate.i18n.checkAcademicState
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseDropLog
import com.chow.pomegranate.service.academic.affairs.model.CourseOperateResult
import com.chow.pomegranate.service.academic.affairs.model.CourseRoundUnavailable
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchParam
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchResponse
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectPriority
import com.chow.pomegranate.service.academic.affairs.model.CourseSystemEntrance
import com.chow.pomegranate.service.academic.affairs.model.CreditSummary
import com.chow.pomegranate.service.academic.affairs.model.Section
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import com.chow.pomegranate.service.academic.affairs.model.SelectedCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionExpiredException
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import org.koin.core.annotation.Single
import kotlin.time.Clock

/** 选课系统仓库。 */
@Single
class CourseSelectionRepository(
    private val academicAffairs: AcademicAffairs,
    private val session: SessionManager,
    private val snapshots: AcademicSnapshotRepository,
) {
    private data class Entered(val account: LocalAccount, val revision: Long, val round: CourseSystemEntrance)

    private val entranceLock = Mutex()
    private val recoveryLock = Mutex()
    private val entered = MutableStateFlow<Entered?>(null)
    private val rounds = ListSerializer(CourseSystemEntrance.serializer())
    private val storageKey = "course_rounds"

    suspend fun enterRound(
        earlyStart: LocalDateTime? = null,
        opening: Deferred<Unit>? = null,
    ): CourseSystemEntrance = entranceLock.withLock {
        val owner = session.localAccount.first() ?: throw SessionExpiredException()
        val cached = snapshots.read(owner, storageKey, rounds).orEmpty()
        val now = schoolTime()
        val candidate = cached.latestCourseSystemEntrance(now)
            ?: cached.firstOrNull { it.startTime == earlyStart && it.id.isNotBlank() }
        val active = entered.value
        // 服务器已允许提前进入时，同一会话内刷新仍复用该轮次。
        val round = if (active != null && active.account == owner && active.revision == session.academicRevision &&
            (active.round == candidate || candidate == null && active.round.startTime > now && active.round in cached)
        ) active.round else enter(owner, candidate, earlyStart, opening)
        checkAcademicState(session.localAccount.first() == owner, Res.string.course_system_reopen)
        entered.value = Entered(owner, session.academicRevision, round)
        round
    }

    suspend fun getCredits(): CreditSummary = readInRound { getCreditSummary() }

    suspend fun getSelected(): List<SelectedCourse> = readInRound { getSelectedCourses() }

    private suspend fun enter(
        owner: LocalAccount,
        cached: CourseSystemEntrance?,
        earlyStart: LocalDateTime?,
        opening: Deferred<Unit>?,
    ): CourseSystemEntrance {
        val courses = academicAffairs.courseSystem
        val rejected = if (cached != null) {
            try {
                openingRequest(opening) { courses.enterCourseSystem(cached.id) }
                return cached
            } catch (failure: CourseRoundUnavailable) {
                // 已知轮次尚未开放时，不为每次提前检查再请求一次列表。
                if (cached.startTime == earlyStart && failure.resource == Res.string.course_round_unavailable) throw failure
                failure
            }
        } else null

        val available = openingRequest(opening, usable = { list ->
            list.any { it.startTime == earlyStart && it.id.isNotBlank() } ||
                list.latestCourseSystemEntrance() != null
        }) { courses.getEntrances() }
        checkAcademicState(session.localAccount.first() == owner, Res.string.course_system_reopen)
        val now = schoolTime()
        val candidates = available.filter { it.endTime > now && it.id.isNotBlank() }
        val round = candidates.latestCourseSystemEntrance(now)
            ?: candidates.firstOrNull { it.startTime == earlyStart }
        // 提前公布的下一轮也要保存。未开放或旧 ID 被拒绝都不缓存为失败状态。
        val future = candidates.filter { it.startTime > now && it != round }
        if (future.isNotEmpty() || rejected != null) snapshots.save(owner, storageKey, rounds, future)
        if (round == null) {
            // 已到开放时间但链接尚未发布时，继续检查本轮，不能直接等到下一轮。
            val pending = available.any { it.startTime <= now && now < it.endTime }
            val next = if (pending) null else available.filter { it.startTime > now }.minByOrNull { it.startTime }
            throw CourseRoundUnavailable(Res.string.course_round_unavailable, nextRound = next)
        }
        if (rejected != null && round.id == cached?.id) throw rejected
        openingRequest(opening) { courses.enterCourseSystem(round.id, round.entryLink) }
        checkAcademicState(session.localAccount.first() == owner, Res.string.course_system_reopen)
        snapshots.save(owner, storageKey, rounds, future + round)
        return round.copy(entryLink = null)
    }

    /** 登录过期后，新的教务会话也需要重新进入原轮次。只对查询恢复一次。 */
    private suspend fun <T> readInRound(block: suspend AcademicAffairs.CourseSystem.() -> T): T {
        val courses = academicAffairs.courseSystem
        val active = entered.value ?: return courses.block()
        checkAcademicState(
            session.localAccount.first() == active.account && active.round.endTime > schoolTime(),
            Res.string.course_round_changed,
        )
        if (active.revision == session.academicRevision) {
            try {
                return courses.block()
            } catch (expired: SessionExpiredException) {
                if (active.revision == session.academicRevision) throw expired
            }
        }
        recoveryLock.withLock {
            val current = entered.value ?: throw AcademicStateException(Res.string.course_round_changed)
            checkAcademicState(
                session.localAccount.first() == active.account && current.round == active.round &&
                    current.account == active.account && active.round.endTime > schoolTime(),
                Res.string.course_round_changed,
            )
            if (current.revision != session.academicRevision) {
                courses.enterCourseSystem(active.round.id)
                entered.value = current.copy(revision = session.academicRevision)
            }
        }
        return courses.block()
    }

    val operationNotice: StateFlow<Boolean?>
        field = MutableStateFlow<Boolean?>(null)

    fun notifyOperation(drop: Boolean) {
        operationNotice.value = drop
    }

    fun consumeOperationNotice() {
        operationNotice.value = null
    }

    suspend fun getDropLogs(): List<CourseDropLog> =
        readInRound { getCourseDropLogs() }

    internal suspend fun getTimetable(account: LocalAccount, entrance: CourseSystemEntrance) = entranceLock.withLock {
        val active = entered.value
        checkAcademicState(
            active?.account == account && active.round == entrance,
            Res.string.course_round_changed,
        )
        readInRound { getSelectedCourseTimetable() }
    }

    suspend fun search(query: String): List<SelectableCourse> = searchPage(query).items

    suspend fun searchPage(
        query: String, category: CourseSelectCategory = CourseSelectCategory.General,
        page: Int = 0, filterFull: Boolean = false, filterConflicts: Boolean = false,
        filters: CourseSearchFilters = CourseSearchFilters(
            filterFull = filterFull,
            filterConflicts = filterConflicts
        ),
        courseNames: ClassroomReplacements = ClassroomReplacements(commonCourseAliases, NameReplacementTarget.Course),
    ): CourseSearchResponse {
        val course = filters.serverQuery(courseNames, query)
        val params = when (category) {
            CourseSelectCategory.Basic -> CourseSearchParam.Basic(pageIndex = page, pageSize = 20)
            CourseSelectCategory.Optional -> CourseSearchParam.Optional(
                pageIndex = page,
                pageSize = 20
            )

            CourseSelectCategory.General -> CourseSearchParam.General(
                campus = filters.campus,
                query = course,
                teacher = filters.teacher.trim(),
                dayOfWeek = filters.weekday?.let { DayOfWeek.entries.getOrNull(it - 1) },
                section = filters.section,
                filterFull = filters.filterFull,
                filterConflicts = filters.filterConflicts,
                pageIndex = page,
                pageSize = 20
            )

            CourseSelectCategory.Professional -> CourseSearchParam.Professional(
                query = course,
                teacher = filters.teacher.trim(),
                dayOfWeek = filters.weekday?.let { DayOfWeek.entries.getOrNull(it - 1) },
                section = filters.section,
                filterFull = filters.filterFull,
                filterConflicts = filters.filterConflicts,
                pageIndex = page,
                pageSize = 20
            )

            CourseSelectCategory.CrossGrade -> CourseSearchParam.CrossGrade(
                query = course,
                teacher = filters.teacher.trim(),
                dayOfWeek = filters.weekday?.let { DayOfWeek.entries.getOrNull(it - 1) },
                section = filters.section,
                filterFull = filters.filterFull,
                filterConflicts = filters.filterConflicts,
                pageIndex = page,
                pageSize = 20
            )

            CourseSelectCategory.Interprofessional -> CourseSearchParam.Interprofessional(
                query = course,
                teacher = filters.teacher.trim(),
                dayOfWeek = filters.weekday?.let { DayOfWeek.entries.getOrNull(it - 1) },
                section = filters.section,
                filterFull = filters.filterFull,
                filterConflicts = filters.filterConflicts,
                pageIndex = page,
                pageSize = 20
            )
        }
        return readInRound { searchCourses(params) }
    }

    // Keep the selected round fixed between validating a user-approved target and dispatching it.
    internal suspend fun <T> inCurrentRound(
        owner: LocalAccount, round: CourseSystemEntrance, revision: Long, action: suspend () -> T,
    ): T = entranceLock.withLock {
        checkAcademicState(
            session.canSync(owner) && session.academicRevision == revision &&
                entered.value == Entered(owner, revision, round) && schoolTime() in round.startTime..<round.endTime,
            Res.string.course_round_changed,
        )
        action()
    }

    suspend fun select(
        id: String,
        category: CourseSelectCategory = CourseSelectCategory.General,
        priority: CourseSelectPriority? = null
    ): CourseOperateResult =
        academicAffairs.courseSystem.selectCourse(id, category, priority)

    /** 退课。 */
    suspend fun drop(id: String): CourseOperateResult {
        require(id.isNotBlank())
        return academicAffairs.courseSystem.dropCourse(id)
    }
}

// 只对跨过开放时刻的入口请求补发一次。两个响应共用轮次选择、缓存和会话更新。
private suspend fun <T> openingRequest(
    opening: Deferred<Unit>?,
    usable: (T) -> Boolean = { true },
    request: suspend () -> T,
): T {
    if (opening == null || opening.isCompleted) return request()
    return coroutineScope {
        val early = async { runSuspendCatching { request() } }
        val finished = select {
            early.onAwait { true }
            opening.onAwait { false }
        }
        if (finished) return@coroutineScope early.await().getOrThrow()

        val due = async { runSuspendCatching { request() } }
        val first = select {
            early.onAwait { early }
            due.onAwait { due }
        }
        val other = if (first === early) due else early
        val result = first.await()
        if (result.isSuccess && usable(result.getOrThrow())) {
            other.cancel()
            return@coroutineScope result.getOrThrow()
        }
        // 未开放、链接尚未公布或网络失败不能抢先覆盖另一路的成功。
        val remaining = other.await()
        if (remaining.isSuccess && usable(remaining.getOrThrow())) remaining.getOrThrow()
        else due.await().getOrThrow()
    }
}

/** 选课页概览数据。 */
data class CourseSelectionOverview(
    val entrance: CourseSystemEntrance,
    val credits: CreditSummary? = null,
    // null 表示尚未成功读取，不能当作已退掉全部课程。
    val selectedCourses: List<SelectedCourse>? = null,
)

private fun schoolTime() = Clock.System.now().toLocalDateTime(campusZone)

/** 同时开放时优先选择结束时间最晚的一轮。 */
internal fun List<CourseSystemEntrance>.latestCourseSystemEntrance(
    now: LocalDateTime = schoolTime(),
): CourseSystemEntrance? = filter { it.id.isNotBlank() && it.startTime <= now && now < it.endTime }.maxByOrNull(CourseSystemEntrance::endTime)

/** 筛选草稿在弹层内编辑，应用后才交给页面 ViewModel 发起请求。 */
@Serializable
data class CourseSearchFilters(
    val teacher: String = "",
    val weekday: Int? = null,
    val section: Section? = null,
    val campus: Campus? = null,
    val filterFull: Boolean = false,
    val filterConflicts: Boolean = false,
    val courseName: String = "",
    val expandAliases: Boolean = true,
) {
    val hasConditions: Boolean get() = campus != null || hasNonCampusConditions

    internal val hasNonCampusConditions: Boolean
        get() = courseName.isNotBlank() || teacher.isNotBlank() || weekday != null || section != null ||
            filterFull || filterConflicts

    internal fun serverQuery(names: ClassroomReplacements, input: String = courseName): String =
        if (expandAliases) names.expandCourseName(input.trim()) else input.trim()

    fun forCategory(category: CourseSelectCategory): CourseSearchFilters = when (category) {
        CourseSelectCategory.Basic, CourseSelectCategory.Optional -> CourseSearchFilters()
        else -> copy(courseName = courseName.trim(), teacher = teacher.trim())
    }
}

// 有的轮次只返回 aaData，沿用 Punica 的满页判定。
internal fun CourseSearchResponse.hasNextPage(page: Int) =
    if (filteredCount < 0) items.size == 20 else items.isNotEmpty() && (page + 1) * 20 < filteredCount
