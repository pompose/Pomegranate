package com.chow.pomegranate.repository

import com.chow.pomegranate.Res
import com.chow.pomegranate.course_drop_result
import com.chow.pomegranate.course_favorites_reopen
import com.chow.pomegranate.course_list_reload
import com.chow.pomegranate.course_preference_result
import com.chow.pomegranate.course_priority_duplicate
import com.chow.pomegranate.course_priority_limit
import com.chow.pomegranate.course_priority_missing
import com.chow.pomegranate.course_request_failed
import com.chow.pomegranate.course_round_changed
import com.chow.pomegranate.course_round_ended
import com.chow.pomegranate.course_selection_result
import com.chow.pomegranate.course_submission_failed
import com.chow.pomegranate.course_submission_ok
import com.chow.pomegranate.course_submission_skipped
import com.chow.pomegranate.i18n.AcademicInputException
import com.chow.pomegranate.i18n.AcademicStateException
import com.chow.pomegranate.i18n.checkAcademicState
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.StringResource
import org.koin.core.annotation.Single
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

@Serializable
data class FavoriteCourse(
    val course: SelectableCourse,
    val category: String,
    val needsMatch: Boolean = false,
) {
    val key get() = "$category:${course.id}"
    internal fun withoutSelection() = if (!course.isSelected) this else copy(course = course.copy(isSelected = false))
}

@Serializable
data class CourseFavoriteScope(
    val key: String,
    val semester: String,
    val roundId: String,
    val roundName: String,
    val endTime: String
) {
    fun isExpired(): Boolean = LocalDateTime.parse(endTime) <= Clock.System.now()
        .toLocalDateTime(TimeZone.of("Asia/Shanghai"))
}

data class ArchivedCourseFavorite(val scope: CourseFavoriteScope, val favorite: FavoriteCourse)

@Serializable
data class CourseCartItem(
    val id: String,
    val courseCode: String,
    val name: String,
    val teacher: String,
    val credits: Double,
    val category: String,
    val detail: StudyDetailRoute,
    val priority: Int? = null
)

@Serializable
enum class CourseBatchOperation { Select, Drop }
data class CourseItemResult(
    val item: CourseCartItem,
    val success: Boolean,
    val message: String? = null,
    val fallback: StringResource = if (success) Res.string.course_submission_ok else Res.string.course_submission_failed,
)

data class CourseBatchReport(
    val operation: CourseBatchOperation,
    val results: List<CourseItemResult>,
    val preference: Boolean
) {
    val successCount get() = results.count { it.success }
    val failureCount get() = results.size - successCount
    val summary get() = when {
        operation == CourseBatchOperation.Drop -> Res.string.course_drop_result
        preference -> Res.string.course_preference_result
        else -> Res.string.course_selection_result
    }
}

data class CourseWorkspaceState(
    val expiryMinute: Long = 0,
    val key: String = "",
    val scope: CourseFavoriteScope? = null,
    val expired: Boolean = false,
    val archived: List<ArchivedCourseFavorite> = emptyList(),
    val favorites: List<FavoriteCourse> = emptyList(),
    val pendingSelect: List<CourseCartItem> = emptyList(),
    val pendingDrop: List<CourseCartItem> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val selectionOverrides: Map<String, Boolean> = emptyMap(),
    val error: String? = null,
    val submittedPreferences: Map<String, Int> = emptyMap(),
    val priorities: Map<String, Int> = emptyMap(),
    val preferenceMode: Boolean = false,
    val running: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val report: CourseBatchReport? = null,
)

/** 收藏按账号、数据模式及选课目标学期隔离；待选/待退只保留于当前轮次，同一时间只允许一个批次。 */
@Single
class CourseSelectionWorkspace(
    private val preferences: AppPreferenceRepository,
    private val session: SessionManager,
    private val mode: DemoModeRepository,
    private val courses: CourseSelectionRepository,
) {
    val state: StateFlow<CourseWorkspaceState>
        field = MutableStateFlow(CourseWorkspaceState())
    private val storage = Mutex()
    private val operation = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private var activeIdentity = ""
    private fun identity() = "${mode.enabled.value}:${session.userId.value}"
    private fun preferenceKey(key: String) = "course_favorites:$key"

    fun invalidate() {
        state.value = CourseWorkspaceState(running = state.value.running)
        activeIdentity = ""
    }

    private fun registryKey(owner: String) = "course_favorite_scopes:$owner"
    private suspend fun readScopes(owner: String): List<CourseFavoriteScope> =
        preferences.get(registryKey(owner))
            ?.let { json.decodeFromString<List<CourseFavoriteScope>>(it) }.orEmpty()

    private suspend fun readFavorites(key: String): List<FavoriteCourse> =
        preferences.get(preferenceKey(key))?.let { raw ->
            json.decodeFromString<List<FavoriteCourse>>(raw).filter { favorite ->
                CourseSelectCategory.entries.any { it.name == favorite.category }
            }.map { it.withoutSelection() }
        }.orEmpty()

    suspend fun activate(overview: CourseSelectionOverview) = storage.withLock {
        val owner = identity()
        val entrance = overview.entrance
        // 学期末预选和开学补选可能跨自然年，以入口的目标学期为准。
        val term = entrance.semester.toString()
        val key = json.encodeToString(listOf(owner, term, entrance.id))
        val scope = CourseFavoriteScope(
            "semester:" + json.encodeToString(listOf(owner, term)),
            term, entrance.id, entrance.name, entrance.endTime.toString()
        )
        val (sameTerm, otherTerms) = readScopes(owner).partition { it.semester == term }
        val previous = sameTerm.find { it.key == scope.key }
        val saved = readFavorites(scope.key)
        val oldRounds = sameTerm.filterNot { it.key == scope.key || it.key == key }
        val currentRound = readFavorites(key)
        // 最早的键没有学期，轮次 ID 可能复用，只迁移能确认目标学期的课程。
        val legacy = json.encodeToString(listOf(owner, entrance.id))
        val (matching, remaining) = readFavorites(legacy).partition { it.course.semesterId == term }
        val favorites = buildList {
            // 旧版每轮一份，优先保留本轮记录。
            addAll(currentRound)
            addAll(saved.map { if (previous?.roundId == entrance.id) it else it.copy(needsMatch = true) })
            addAll(matching)
            for (old in oldRounds.asReversed()) {
                addAll(readFavorites(old.key).map { it.copy(needsMatch = true) })
            }
        }.distinctBy { it.key }
        if (saved != favorites) preferences.set(preferenceKey(scope.key), json.encodeToString(favorites))
        preferences.set(registryKey(owner), json.encodeToString(otherTerms + scope))
        // 先写入学期收藏再清理旧键，避免取消收藏后从旧轮次恢复。
        if (currentRound.isNotEmpty()) preferences.remove(preferenceKey(key))
        oldRounds.forEach { preferences.remove(preferenceKey(it.key)) }
        if (matching.isNotEmpty()) {
            preferences.set(preferenceKey(legacy), remaining.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) })
        }
        val archived = otherTerms.flatMap { old ->
            runSuspendCatching { readFavorites(old.key) }.getOrDefault(emptyList())
                .map { ArchivedCourseFavorite(old, it) }
        }
        if (owner != identity()) return@withLock
        if (state.value.key != key) {
            activeIdentity = owner
            state.value = CourseWorkspaceState(
                key = key,
                scope = scope,
                expired = scope.isExpired(),
                archived = archived,
                favorites = favorites,
                running = state.value.running,
                preferenceMode = preferences.get("course_preference_mode:$key") == "true"
            )
        }
        state.update { it.copy(scope = scope, expired = scope.isExpired(), archived = archived) }
        overview.selectedCourses?.let { updateSelected(it) }
    }

    internal fun updateSelected(selected: List<SelectedCourse>) {
        val ids = selected.mapNotNull { it.id.takeIf(String::isNotBlank) }.toSet()
        state.update {
            it.copy(
                selectedIds = ids,
                // 无退课链接的已选行没有教学班 ID，不能据此否定本轮搜索返回的已选状态。
                favorites = if (selected.any { course -> course.id.isBlank() }) it.favorites
                    else it.favorites.map { favorite ->
                        if (favorite.course.id in ids) favorite else favorite.withoutSelection()
                    },
                pendingDrop = it.pendingDrop.filter { c -> c.id in ids },
                selectionOverrides = emptyMap(),
                pendingSelect = it.pendingSelect.filterNot { c -> c.id in ids })
        }
    }

    fun refreshExpiry() {
        state.update {
            it.copy(
                expired = it.scope?.isExpired() == true,
                expiryMinute = Clock.System.now().epochSeconds / 60
            )
        }
    }

    /** 仅由用户点击触发；到期本身只改标记，不删除收藏。 */
    suspend fun clearExpiredFavorites(): Int = storage.withLock {
        val owner = activeIdentity
        val current = state.value
        checkAcademicState(
            owner == identity() && current.key.isNotEmpty(),
            Res.string.course_favorites_reopen,
        )
        val scopes = readScopes(owner)
        val semester = requireNotNull(current.scope).semester
        val expired = scopes.filter { it.semester < semester && it.isExpired() }
        var removed = 0
        expired.forEach { old ->
            preferences.get(preferenceKey(old.key))
                ?.let { removed += json.decodeFromString<List<FavoriteCourse>>(it).size }
            preferences.remove(preferenceKey(old.key))
        }
        preferences.set(registryKey(owner), json.encodeToString(scopes - expired.toSet()))
        val keys = expired.map { it.key }.toSet()
        state.update {
            if (activeIdentity != owner || owner != identity()) it else it.copy(
                archived = it.archived.filterNot { old -> old.scope.key in keys })
        }
        removed
    }

    suspend fun toggleFavorite(
        course: SelectableCourse, category: String, ownerKey: String = state.value.key,
    ) = storage.withLock {
        val current = state.value
        checkAcademicState(
            ownerKey.isNotEmpty() && current.key == ownerKey && activeIdentity == identity(),
            Res.string.course_list_reload,
        )
        val favorite = FavoriteCourse(course, category)
        val remaining = current.favorites.filterNot { it.key == favorite.key }
        val next = if (remaining.size == current.favorites.size) remaining + favorite else remaining
        saveFavorites(current, next)
    }

    private suspend fun saveFavorites(current: CourseWorkspaceState, next: List<FavoriteCourse>) {
        if (next == current.favorites) return
        // 不把收藏时的已选状态带到下次登录。
        preferences.set(preferenceKey(requireNotNull(current.scope).key), json.encodeToString(next.map { it.withoutSelection() }))
        state.update { if (it.key == current.key) it.copy(favorites = next) else it }
    }

    /** 仅查询上轮遗留的收藏，单个分类不可用不影响其他分类或选课入口。 */
    internal suspend fun reconcileFavorites() {
        val snapshot = state.value
        if (snapshot.expired) return
        val groups = snapshot.favorites.filter { it.needsMatch }.groupBy {
            val category = CourseSelectCategory.valueOf(it.category)
            val local = category == CourseSelectCategory.Basic || category == CourseSelectCategory.Optional
            category to if (local) "" else it.course.name
        }
        for ((group, targets) in groups) {
            val (category, query) = group
            runSuspendCatching {
                val found = mutableMapOf<String, SelectableCourse>()
                var page = 0
                while (true) {
                    if (state.value.key != snapshot.key || activeIdentity != identity()) return
                    val result = courses.searchPage(query, category, page)
                    val before = found.size
                    result.items.forEach { found[it.id] = it }
                    if (!result.hasNextPage(page)) {
                        refreshFavorites(category, found.values, snapshot.key, targets)
                        break
                    }
                    // 服务端重复返回同一页时，不能据此认定改号的教学班唯一。
                    if (found.size == before || targets.all { it.course.id in found }) {
                        refreshFavorites(category, found.values, snapshot.key)
                        break
                    }
                    page++
                }
            }
        }
    }

    internal suspend fun refreshFavorites(
        category: CourseSelectCategory,
        items: Collection<SelectableCourse>,
        ownerKey: String,
        completeTargets: List<FavoriteCourse> = emptyList(),
    ) = storage.withLock {
        val current = state.value
        if (current.key != ownerKey || activeIdentity != identity() || current.favorites.isEmpty()) return@withLock
        val fresh = items.filter { it.semesterId.isNullOrBlank() || it.semesterId == current.scope?.semester }
            .associateBy { it.id }
        val next = current.favorites.map { favorite ->
            if (favorite.category != category.name) return@map favorite
            val old = favorite.course
            val exact = fresh[old.id]?.takeIf { it.courseId == old.courseId }
            val match = exact ?: if (favorite in completeTargets) {
                fresh.values.singleOrNull { it.sameTeachingClass(old) }
            } else null
            if (match == null) favorite else FavoriteCourse(match, favorite.category)
        }.distinctBy { it.key }
        saveFavorites(current, next)
    }

    fun showError(message: String?) {
        state.update { it.copy(error = message) }
    }

    suspend fun setPreferenceMode(enabled: Boolean) = storage.withLock {
        if (state.value.running) return@withLock
        val key = state.value.key
        checkAcademicState(key.isNotEmpty() && activeIdentity == identity(), Res.string.course_list_reload)
        preferences.set("course_preference_mode:$key", enabled.toString())
        state.update {
            it.copy(
                preferenceMode = enabled,
                error = null,
                pendingSelect = if (enabled) it.pendingSelect.mapIndexed { i, c ->
                    c.copy(
                        priority = (it.pendingSelect.take(i)
                            .count { previous -> previous.courseCode == c.courseCode } + 1).takeIf { n -> n <= 3 })
                } else it.pendingSelect.map { c -> c.copy(priority = null) })
        }
    }

    fun togglePending(item: CourseCartItem, drop: Boolean) {
        state.update { current ->
            // 连续点按可能在列表重新筛选前到达，不能把选课和退课混入同一次多选。
            if (current.running || (if (drop) current.pendingSelect else current.pendingDrop).isNotEmpty()) {
                return@update current
            }
            val list = if (drop) current.pendingDrop else current.pendingSelect
            val existing = list.find { it.id == item.id }
            val remaining = list.filterNot { it.id == item.id }
            val next =
                if (existing != null && (drop || existing.category == item.category)) remaining else remaining + item.copy(
                    priority = if (!drop && current.preferenceMode) item.priority
                        ?: suggestedPriority(item) else null
                )
            if (drop) current.copy(pendingDrop = next) else current.copy(pendingSelect = next)
        }
    }

    fun removePending(id: String, drop: Boolean) {
        if (state.value.running) return
        state.update {
            if (drop) it.copy(pendingDrop = it.pendingDrop.filterNot { c -> c.id == id })
            else it.copy(pendingSelect = it.pendingSelect.filterNot { c -> c.id == id })
        }
    }

    fun clearPending(drop: Boolean) {
        if (state.value.running) return
        state.update { if (drop) it.copy(pendingDrop = emptyList()) else it.copy(pendingSelect = emptyList()) }
    }

    fun setPriority(id: String, priority: Int) {
        if (state.value.running || priority !in 1..3) return
        state.update { current ->
            current.copy(
                priorities = current.priorities + (id to priority),
                pendingSelect = current.pendingSelect.map { if (it.id == id) it.copy(priority = priority) else it })
        }
    }

    fun suggestedPriority(item: CourseCartItem): Int? {
        val current = state.value
        return current.priorities[item.id]
            ?: current.pendingSelect.firstOrNull { it.id == item.id }?.priority
            ?: (1..3).firstOrNull { p ->
                (current.pendingSelect.filter { it.courseCode == item.courseCode && it.id != item.id }
                    .map { it.priority } +
                        current.submittedPreferences.filterKeys { it.startsWith("${item.courseCode}:") && it != "${item.courseCode}:${item.id}" }.values).none { it == p }
            }
    }

    /** 每门课保留独立结果；成功项移出清单，失败项原位保留。相同教学班不重复发送。 */
    suspend fun submit(
        items: List<CourseCartItem>,
        drop: Boolean,
        expectedOwner: String = state.value.key
    ): CourseBatchReport? {
        if (items.isEmpty() || !operation.tryLock()) return null
        val snapshot = state.value
        val owner = activeIdentity
        val preference = snapshot.preferenceMode && !drop
        val unique = items.distinctBy { it.id }
        try {
            checkAcademicState(
                snapshot.key == expectedOwner && snapshot.key.isNotEmpty() && owner == identity() &&
                    items.all { it.detail.action?.ownerKey.isNullOrEmpty() || it.detail.action?.ownerKey == snapshot.key },
                Res.string.course_round_changed,
            )
            state.update { it.copy(error = null) }
            checkAcademicState(snapshot.scope?.isExpired() != true, Res.string.course_round_ended)
            if (preference) validatePriorities(unique, snapshot.submittedPreferences)
            state.update {
                it.copy(
                    running = true,
                    completed = 0,
                    total = unique.size,
                    report = null
                )
            }
            val results = coroutineScope {
                unique.map { item ->
                    async {
                        val result = if (owner != identity() || state.value.key != snapshot.key ||
                            snapshot.scope?.isExpired() == true
                        ) {
                            CourseItemResult(item, false, fallback = Res.string.course_submission_skipped)
                        } else {
                            submitItem(item, drop, preference)
                        }
                        state.update { current ->
                            if (current.key != snapshot.key || owner != identity()) current
                            else current.recordResult(result, drop, preference)
                        }
                        result
                    }
                }.awaitAll()
            }
            val report = CourseBatchReport(
                if (drop) CourseBatchOperation.Drop else CourseBatchOperation.Select,
                results,
                preference
            )
            if (state.value.key == snapshot.key && owner == identity()) {
                state.update { if (it.key == snapshot.key) it.copy(report = report) else it }
                if (report.successCount > 0) courses.notifyOperation(drop)
            }
            return report
        } finally {
            state.update { it.copy(running = false) }
            operation.unlock()
        }
    }

    private suspend fun submitItem(
        item: CourseCartItem,
        drop: Boolean,
        preference: Boolean,
    ): CourseItemResult = try {
        val response = if (drop) courses.drop(item.id) else courses.select(
            item.id,
            CourseSelectCategory.valueOf(item.category),
            if (preference) CourseSelectPriority.entries.first { it.id == item.priority } else null,
        )
        CourseItemResult(item, response.isSuccess, response.message?.takeIf(String::isNotBlank))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val loginError = error.loginMessageResource
        val fallback = loginError ?: (error as? AcademicStateException)?.resource
            ?: Res.string.course_request_failed
        val message = if (loginError == null) error.message?.takeIf(String::isNotBlank) else null
        CourseItemResult(item, false, message, fallback)
    }
}

private fun CourseWorkspaceState.recordResult(
    result: CourseItemResult,
    drop: Boolean,
    preference: Boolean,
): CourseWorkspaceState {
    if (!result.success) return copy(completed = completed + 1)
    val item = result.item
    return copy(
        completed = completed + 1,
        selectionOverrides = selectionOverrides + (item.id to !drop),
        favorites = if (!drop) favorites else favorites.map {
            if (it.course.id == item.id) it.withoutSelection() else it
        },
        pendingSelect = pendingSelect.filterNot { it.id == item.id },
        pendingDrop = pendingDrop.filterNot { it.id == item.id },
        selectedIds = when {
            preference -> selectedIds
            drop -> selectedIds - item.id
            else -> selectedIds + item.id
        },
        submittedPreferences = when {
            preference -> submittedPreferences + ("${item.courseCode}:${item.id}" to requireNotNull(item.priority))
            drop -> submittedPreferences.filterKeys { !it.endsWith(":${item.id}") }
            else -> submittedPreferences
        },
    )
}

// 教学班改号时，仅接受同一分类完整结果中唯一、且课程和授课安排都一致的班级。
private fun SelectableCourse.sameTeachingClass(old: SelectableCourse): Boolean =
    courseId.isNotBlank() && courseId == old.courseId && name == old.name &&
        teacher.isNotBlank() && teacher == old.teacher && campusId == old.campusId &&
        schedule.isNotBlank() && schedule == old.schedule && courseSequence == old.courseSequence &&
        (old.teacherIds.isNullOrBlank() || teacherIds == old.teacherIds)

internal fun validatePriorities(
    items: List<CourseCartItem>,
    submitted: Map<String, Int> = emptyMap()
) {
    items.groupBy { it.courseCode }.forEach { (code, group) ->
        val existing =
            submitted.filterKeys { it.startsWith("$code:") && group.none { item -> it == "$code:${item.id}" } }.values
        if (group.size + existing.size > 3) {
            throw AcademicInputException(Res.string.course_priority_limit, group.first().name)
        }
        if (group.any { it.priority !in 1..3 }) throw AcademicInputException(Res.string.course_priority_missing)
        if ((group.map { it.priority } + existing).distinct().size != group.size + existing.size) {
            throw AcademicInputException(Res.string.course_priority_duplicate, group.first().name)
        }
    }
}
