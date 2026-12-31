package com.chow.pomegranate.repository

import com.chow.pomegranate.Res
import com.chow.pomegranate.choice_filled
import com.chow.pomegranate.choice_verify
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
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.CancellationException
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
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

@Serializable
data class CourseChoice(val group: String, val rank: Int)

@Serializable
data class FavoriteCourse(
    val course: SelectableCourse,
    val category: String,
    val requestRank: Int? = null,
    val choice: CourseChoice? = null,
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
        .toLocalDateTime(campusZone)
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

enum class CourseSkipReason(val message: StringResource) {
    RoundChanged(Res.string.course_submission_skipped),
    GroupFilled(Res.string.choice_filled),
    CheckSelection(Res.string.choice_verify),
}

data class CourseItemResult(
    val item: CourseCartItem,
    val success: Boolean,
    val message: String? = null,
    val fallback: StringResource = if (success) Res.string.course_submission_ok else Res.string.course_submission_failed,
    val skipReason: CourseSkipReason? = null,
    val uncertain: Boolean = false,
) {
    val skipped get() = skipReason != null
}

data class CourseBatchReport(
    val operation: CourseBatchOperation,
    val results: List<CourseItemResult>,
    val preference: Boolean
) {
    val successCount get() = results.count { it.success }
    val skippedCount get() = results.count { it.skipped }
    val failureCount get() = results.size - successCount - skippedCount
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
    val groups: List<CourseGroup> = emptyList(),
    val pendingSelect: List<CourseCartItem> = emptyList(),
    val pendingDrop: List<CourseCartItem> = emptyList(),
    val selectedCourses: List<SelectedCourse>? = null,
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
    val unconfirmedIds: Set<String> = emptySet(),
) {
    internal fun isSelected(course: SelectableCourse) = selectionOverrides[course.id]
        ?: (course.isSelected || course.id in selectedIds || "${course.courseId}:${course.id}" in submittedPreferences)

    internal val courseCodes by lazy { favorites.associate { it.course.id to it.course.courseId } }

    internal val groupByClass by lazy {
        buildMap { groups.forEach { group -> group.members.forEach { put(it, group) } } }
    }

    internal fun sameGroup(first: String, second: String): Boolean {
        val group = groupByClass[first] ?: return false
        return group.id == groupByClass[second]?.id
    }

    internal val blockedGroupAdditions by lazy {
        // 没有退课链接时教务不返回教学班 ID，保守地按课程编号判断。
        val codes = selectedCourses.orEmpty().mapNotNullTo(mutableSetOf()) {
            it.courseId.takeIf { code -> it.id.isBlank() && code.isNotBlank() }
        }
        // 添加一个教学班会自动带入同课的其他班，不能间接带入已选课。
        buildSet {
            for ((course) in favorites) {
                if (!isSelected(course)) continue
                add(course.id)
                if (course.courseId.isNotBlank()) codes.add(course.courseId)
            }
            for ((course) in favorites) if (course.courseId in codes) add(course.id)
        }
    }

    internal val filledChoiceIds by lazy {
        blockedGroupAdditions.asSequence()
            .mapNotNull { groupByClass[it] }
            .distinctBy { it.id }
            .flatMap { it.members }
            .toSet()
    }

    internal fun withoutFilledChoices(): CourseWorkspaceState {
        if (pendingSelect.none { it.id in filledChoiceIds }) return this
        return copy(pendingSelect = pendingSelect.filterNot { it.id in filledChoiceIds })
    }
}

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

    private suspend fun readCollection(key: String): CourseFavorites {
        val raw = preferences.get(preferenceKey(key)) ?: return CourseFavorites(emptyList())
        val saved = if (raw.trimStart().startsWith("[")) {
            val rows = json.decodeFromString<List<FavoriteCourse>>(raw)
            CourseFavorites(rows, rows.legacyGroups())
        } else json.decodeFromString<CourseFavorites>(raw)
        return saved.copy(favorites = saved.favorites.filter { favorite ->
            CourseSelectCategory.entries.any { it.name == favorite.category }
        }.map { it.withoutSelection() })
    }

    private suspend fun readFavorites(key: String) = readCollection(key).favorites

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
        val saved = readCollection(scope.key)
        val oldRounds = sameTerm.filterNot { it.key == scope.key || it.key == key }
        val currentRound = readFavorites(key)
        // 最早的键没有学期，轮次 ID 可能复用，只迁移能确认目标学期的课程。
        val legacy = json.encodeToString(listOf(owner, entrance.id))
        val (matching, remaining) = readFavorites(legacy).partition { it.course.semesterId == term }
        val favorites = buildList {
            // 旧版每轮一份，优先保留本轮记录。
            addAll(currentRound)
            // 同学期直接沿用教学班 ID，已选状态由本轮数据提供。
            addAll(saved.favorites)
            addAll(matching)
            for (old in oldRounds.asReversed()) {
                addAll(readFavorites(old.key))
            }
        }.distinctBy { it.key }
        val collection = CourseFavorites(
            favorites.map { it.copy(requestRank = null, choice = null) },
            favorites.resolveGroups(saved.groups),
        )
        if (saved != collection) preferences.set(preferenceKey(scope.key), json.encodeToString(collection))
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
                favorites = collection.favorites,
                groups = collection.groups,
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
                selectedCourses = selected,
                selectedIds = ids,
                // 无退课链接的已选行没有教学班 ID，不能据此否定本轮搜索返回的已选状态。
                favorites = if (selected.any { course -> course.id.isBlank() }) it.favorites
                    else it.favorites.map { favorite ->
                        if (favorite.course.id in ids) favorite else favorite.withoutSelection()
                    },
                pendingDrop = it.pendingDrop.filter { c -> c.id in ids },
                selectionOverrides = emptyMap(),
                unconfirmedIds = emptySet(),
                pendingSelect = it.pendingSelect.filterNot { c -> c.id in ids },
            ).withoutFilledChoices()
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
            removed += readFavorites(old.key).size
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
        course: SelectableCourse, category: String, ownerKey: String = state.value.key, enabled: Boolean? = null,
    ) = storage.withLock {
        val current = state.value
        checkAcademicState(
            ownerKey.isNotEmpty() && current.key == ownerKey && activeIdentity == identity(),
            Res.string.course_list_reload,
        )
        val favorite = FavoriteCourse(course, category)
        val remaining = current.favorites.filterNot { it.key == favorite.key }
        val alreadySaved = remaining.size != current.favorites.size
        if (enabled == alreadySaved) return@withLock
        val next = if (!alreadySaved) remaining + favorite else remaining
        saveFavorites(current, next)
    }

    private fun editableWorkspace(ownerKey: String): CourseWorkspaceState {
        val current = state.value
        checkAcademicState(
            current.key.isNotBlank() && current.key == ownerKey && activeIdentity == identity() &&
                !current.running && !current.expired,
            Res.string.course_list_reload,
        )
        return current
    }

    internal suspend fun moveFavorite(ownerKey: String, move: FavoriteMove) = storage.withLock {
        val current = editableWorkspace(ownerKey)
        fun group(id: String) = current.groups.firstOrNull { it.id == id }
            ?: throw AcademicStateException(Res.string.course_list_reload)

        fun <T> List<T>.moved(from: String, to: String, key: (T) -> String?): List<T> {
            val start = indexOfFirst { key(it) == from }
            val end = indexOfFirst { key(it) == to }
            checkAcademicState(start >= 0 && end >= 0, Res.string.course_list_reload)
            return toMutableList().apply { add(end, removeAt(start)) }
        }

        fun <T> List<T>.inserting(
            items: List<T>, at: FavoriteInsertion, key: (T) -> String?,
        ): List<T> {
            val index = indexOfFirst { key(it) == at.anchor }
            checkAcademicState(index >= 0, Res.string.course_list_reload)
            return toMutableList().apply { addAll(if (at.after) index + 1 else index, items) }
        }

        fun ungroupedKey(row: FavoriteCourse) = row.key.takeIf { row.course.id !in current.groupByClass }

        when (move) {
            is FavoriteMove.Groups -> saveFavorites(
                current, current.favorites, current.groups.moved(move.fromId, move.toId) { it.id },
            )
            is FavoriteMove.Ungrouped -> {
                val next = current.favorites.moved(move.fromKey, move.toKey, ::ungroupedKey)
                saveFavorites(current, next)
            }
            is FavoriteMove.Members -> {
                val group = group(move.groupId)
                val members = group.members.moved(move.fromId, move.toId) { it }
                saveGroup(current, group.copy(members = members))
            }
            is FavoriteMove.IntoGroup -> {
                val group = group(move.groupId)
                val members = move.insertion?.let { at -> group.members.inserting(move.ids, at) { it } }
                    ?: (group.members + move.ids)
                saveGroup(current, group.copy(members = members))
            }
            is FavoriteMove.OutOfGroup -> {
                val group = group(move.groupId)
                checkAcademicState(!group.automatic && move.classId in group.members, Res.string.course_list_reload)
                val ids = group.sameCourseIds(move.classId, current.courseCodes)
                val groups = current.groups.map {
                    if (it.id == group.id) group.copy(members = group.members - ids.toSet()) else it
                }
                // 同课教学班移出后恢复自动分组，保留刚刚调整的选课顺位。
                val next = if (ids.size == 1) groups else groups + CourseGroup(
                    name = current.favorites.first { it.course.id == move.classId }.course.name,
                    members = ids,
                    automatic = true,
                )
                val favorites = if (move.insertion != null && ids.size == 1) {
                    val (moving, rest) = current.favorites.partition { it.course.id == move.classId }
                    rest.inserting(moving, move.insertion, ::ungroupedKey)
                } else current.favorites
                saveFavorites(current, favorites, next)
            }
        }
    }

    internal suspend fun saveGroup(ownerKey: String, draft: CourseGroup, remove: Boolean = false) = storage.withLock {
        saveGroup(editableWorkspace(ownerKey), draft, remove)
    }

    private suspend fun saveGroup(current: CourseWorkspaceState, draft: CourseGroup, remove: Boolean = false) {
        val original = current.groups.find { it.id == draft.id }
        val others = current.groups.filterNot { it.id == draft.id }
        val name = draft.name.trim()
        val members = draft.members.toSet()
        if (remove) {
            checkAcademicState(original?.automatic == false, Res.string.course_list_reload)
            saveFavorites(current, current.favorites, others)
            return
        }
        checkAcademicState(
            name.isNotBlank() && others.none { !it.automatic && it.name == name } &&
                members.size == draft.members.size && current.favorites.map { it.course.id }.containsAll(members) &&
                (members - original?.members.orEmpty().toSet()).none { it in current.blockedGroupAdditions } &&
                others.none { !it.automatic && it.members.any { id -> id in members } },
            Res.string.course_list_reload,
        )
        val automatic = original?.automatic == true && name == original.name && members == original.members.toSet()
        val group = draft.copy(name = name, automatic = automatic)
        val next = if (original == null) current.groups + group
            else current.groups.map { if (it.id == group.id) group else it }
        saveFavorites(current, current.favorites, next)
    }

    private suspend fun saveFavorites(
        current: CourseWorkspaceState,
        next: List<FavoriteCourse>,
        groups: List<CourseGroup> = current.groups,
    ) {
        val resolved = next.resolveGroups(groups)
        if (next == current.favorites && resolved == current.groups) return
        // 分组和收藏一次写入，空分组也能跨轮次保留。不把已选状态带到下次登录。
        val saved = CourseFavorites(next.map { it.withoutSelection() }, resolved)
        preferences.set(preferenceKey(requireNotNull(current.scope).key), json.encodeToString(saved))
        state.update {
            if (it.key == current.key) it.copy(favorites = next, groups = resolved).withoutFilledChoices() else it
        }
    }

    internal suspend fun refreshFavorites(
        category: CourseSelectCategory,
        items: Collection<SelectableCourse>,
        ownerKey: String,
    ) = storage.withLock {
        val current = state.value
        if (current.key != ownerKey || activeIdentity != identity()) return@withLock
        val scope = current.scope ?: return@withLock
        val demo = mode.enabled.value == true && category == CourseSelectCategory.General
        if (current.favorites.isEmpty() && !demo) return@withLock
        val fresh = items.filter { it.semesterId.isNullOrBlank() || it.semesterId == scope.semester }
            .associateBy { it.id }
        // 复用演示课程目录的首屏结果，每个演示账号每学期仅补一次，取消收藏后不再添加。
        val sampleKey = "demo_order_sample:${scope.key}"
        val sample = if (demo) {
            fresh.values.filter { it.courseId == MockAcademicAffairs.ORDER_SAMPLE_CODE }
        } else emptyList()
        val seed = sample.size >= 2 && preferences.get(sampleKey) == null
        val next = current.favorites.map { favorite ->
            if (favorite.category != category.name) return@map favorite
            val old = favorite.course
            val match = fresh[old.id]?.takeIf { it.courseId == old.courseId }
            if (match == null) favorite else favorite.copy(course = match)
        }
        if (seed) {
            val additions = sample.filter { course -> next.none { it.course.id == course.id } }
            saveFavorites(current, next + additions.map { FavoriteCourse(it, category.name) })
            preferences.set(sampleKey, "true")
        } else {
            saveFavorites(current, next)
        }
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
                        priority = (it.pendingSelect.take(i).count { previous ->
                            previous.courseCode == c.courseCode && !it.sameGroup(previous.id, c.id)
                        } + 1).takeIf { n -> n <= 3 })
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
                (current.pendingSelect.filter {
                    it.courseCode == item.courseCode && it.id != item.id && !current.sameGroup(it.id, item.id)
                }.map { it.priority } +
                        current.submittedPreferences.filterKeys { it.startsWith("${item.courseCode}:") && it != "${item.courseCode}:${item.id}" }.values).none { it == p }
            }
    }

    /** 同一教学班只发送一次。一组成功后整体移出待选清单，全部失败的组保留供重试。 */
    suspend fun submit(
        items: List<CourseCartItem>,
        drop: Boolean,
        expectedOwner: String = state.value.key,
        usePreferences: Boolean? = null,
        beforeSubmit: suspend () -> Unit = {},
    ): CourseBatchReport? {
        if (items.isEmpty() || !operation.tryLock()) return null
        val snapshot = state.value
        val owner = activeIdentity
        val preference = (usePreferences ?: snapshot.preferenceMode) && !drop
        val unique = items.distinctBy { it.id }
        try {
            checkAcademicState(
                snapshot.key == expectedOwner && snapshot.key.isNotEmpty() && owner == identity() &&
                    items.all { it.detail.action?.ownerKey.isNullOrEmpty() || it.detail.action.ownerKey == snapshot.key },
                Res.string.course_round_changed,
            )
            state.update { it.copy(error = null) }
            checkAcademicState(snapshot.scope?.isExpired() != true, Res.string.course_round_ended)
            if (preference) snapshot.validatePriorities(unique)
            state.update {
                it.copy(
                    running = true,
                    completed = 0,
                    total = unique.size,
                    report = null
                )
            }
            val groups = if (drop) emptyList() else snapshot.groups
            val results = unique.requestInOrder(groups) { item, group, stopped ->
                val skip = when {
                    owner != identity() || state.value.key != snapshot.key ||
                        snapshot.scope?.isExpired() == true -> CourseSkipReason.RoundChanged
                    group.isEmpty() -> null
                    stopped?.success == true || item.id in snapshot.filledChoiceIds -> CourseSkipReason.GroupFilled
                    stopped?.uncertain == true || snapshot.selectedCourses == null ||
                        group.any { it in snapshot.unconfirmedIds } -> CourseSkipReason.CheckSelection
                    else -> null
                }
                val result = if (skip == null) {
                    beforeSubmit()
                    submitItem(item, drop, preference, grouped = group.isNotEmpty())
                } else {
                    CourseItemResult(item, false, fallback = skip.message, skipReason = skip)
                }
                state.update { current ->
                    if (current.key != snapshot.key || owner != identity()) current
                    else current.recordResult(result, drop, preference, group)
                }
                result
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
        grouped: Boolean,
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
        CourseItemResult(item, false, message, fallback, uncertain = grouped)
    }
}

private fun CourseWorkspaceState.recordResult(
    result: CourseItemResult,
    drop: Boolean,
    preference: Boolean,
    group: Set<String>,
): CourseWorkspaceState {
    if (!result.success) return copy(
        completed = completed + 1,
        unconfirmedIds = if (result.uncertain) unconfirmedIds + result.item.id else unconfirmedIds,
        pendingSelect = if (result.skipReason == CourseSkipReason.GroupFilled) pendingSelect.filterNot { it.id in group }
            else pendingSelect,
    )
    val item = result.item
    return copy(
        completed = completed + 1,
        selectionOverrides = selectionOverrides + (item.id to !drop),
        favorites = if (!drop) favorites else favorites.map {
            if (it.course.id == item.id) it.withoutSelection() else it
        },
        pendingSelect = pendingSelect.filterNot { it.id == item.id || it.id in group },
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

private fun CourseWorkspaceState.validatePriorities(items: List<CourseCartItem>) {
    items.groupBy { it.courseCode }.forEach { (code, group) ->
        val existing = submittedPreferences.filterKeys { key ->
            key.startsWith("$code:") && group.none { key == "$code:${it.id}" }
        }.values
        // 组内只会成功提交一项，互为备选的教学班可以使用同一个教务志愿位。
        val slots = group.groupBy { groupByClass[it.id]?.id?.let { id -> "group:$id" } ?: "class:${it.id}" }
        if (slots.size + existing.size > 3) {
            throw AcademicInputException(Res.string.course_priority_limit, group.first().name)
        }
        if (group.any { it.priority !in 1..3 }) throw AcademicInputException(Res.string.course_priority_missing)
        val used = existing.toMutableSet()
        for (alternatives in slots.values) {
            val priorities = alternatives.map { requireNotNull(it.priority) }.toSet()
            if (priorities.any { it in used }) {
                throw AcademicInputException(Res.string.course_priority_duplicate, group.first().name)
            }
            used.addAll(priorities)
        }
    }
}
