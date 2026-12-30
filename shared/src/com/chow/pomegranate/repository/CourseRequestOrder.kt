package com.chow.pomegranate.repository

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/** 成员按列表顺序逐个尝试，新增教学班排在最后。 */
@Serializable
data class CourseGroup(
    val id: String = Uuid.random().toString(),
    val name: String = "",
    val members: List<String> = emptyList(),
    val automatic: Boolean = false,
) {
    fun rank(id: String): Int? = members.indexOf(id).takeIf { it >= 0 }

    internal fun sameCourseIds(id: String, codes: Map<String, String>): List<String> {
        val code = codes[id]
        return members.filter { it == id || !code.isNullOrBlank() && codes[it] == code }
    }

    internal fun retaining(ids: Set<String>) = copy(members = members.filter { it in ids })

    internal fun move(from: Int, to: Int) = copy(
        members = members.toMutableList().apply { add(to, removeAt(from)) },
    )
}

// 组内用教学班 ID，未分组用收藏 key，避免把筛选后的下标写回完整列表。
internal data class FavoriteInsertion(val anchor: String, val after: Boolean)

internal sealed interface FavoriteMove {
    data class Groups(val fromId: String, val toId: String) : FavoriteMove
    data class Ungrouped(val fromKey: String, val toKey: String) : FavoriteMove
    data class Members(val groupId: String, val fromId: String, val toId: String) : FavoriteMove
    data class IntoGroup(
        val groupId: String, val ids: List<String>, val insertion: FavoriteInsertion? = null,
    ) : FavoriteMove
    data class OutOfGroup(
        val groupId: String, val classId: String, val insertion: FavoriteInsertion? = null,
    ) : FavoriteMove
}

@Serializable
internal data class CourseFavorites(
    val favorites: List<FavoriteCourse>,
    val groups: List<CourseGroup> = emptyList(),
)

// 老版按教学班存储的分组、同课顺序在首次读取时迁入同一份学期数据。
internal fun List<FavoriteCourse>.legacyGroups() = filter { it.choice != null }
    .groupBy { requireNotNull(it.choice).group }
    .map { (name, rows) ->
        CourseGroup(name = name, members = rows.sortedBy { it.choice?.rank }.map { it.course.id }.distinct())
    }

/** 同一教学班在不同分类中共用位置。明确命名的组优先，新收藏的同课教学班自动跟随。 */
internal fun List<FavoriteCourse>.resolveGroups(saved: List<CourseGroup>): List<CourseGroup> {
    val classes = distinctBy { it.course.id }
    val codes = classes.filter { it.course.courseId.isNotBlank() }.associate { it.course.id to it.course.courseId }
    val remaining = classes.mapTo(linkedSetOf()) { it.course.id }
    return buildList {
        for (group in saved.sortedBy { it.automatic }) {
            val kept = group.retaining(remaining)
            val groupCodes = kept.members.mapNotNull { codes[it] }.toSet()
            remaining.removeAll(kept.members.toSet())
            val additions = remaining.filter { codes[it] in groupCodes }
            remaining.removeAll(additions.toSet())
            val members = kept.members + additions
            if (!group.automatic || members.size >= 2) add(kept.copy(members = members))
        }
        // 手动分组优先认领成员，展示顺序仍按用户保存的位置。
        val positions = saved.mapIndexed { index, group -> group.id to index }.toMap()
        sortBy { positions[it.id] }
        val ungrouped = classes.filter { it.course.id in remaining && it.course.id in codes }
        for (rows in ungrouped.groupBy { it.course.courseId }.values) {
            if (rows.size < 2) continue
            val order = rows.sortedBy { it.requestRank ?: Int.MAX_VALUE }.map { it.course.id }
            add(CourseGroup(name = rows.first().course.name, members = order, automatic = true))
        }
    }
}

internal fun CourseWorkspaceState.registrationLimit(items: List<CourseCartItem>): Int {
    val ids = items.map { it.id }.toSet()
    val backups = groups.sumOf { group -> (group.members.count { it in ids } - 1).coerceAtLeast(0) }
    return ids.size - backups
}

// 按组内顺序尝试本次勾选的教学班，只有明确失败才继续下一门。
internal suspend fun List<CourseCartItem>.requestInOrder(
    groups: List<CourseGroup>,
    request: suspend (CourseCartItem, Set<String>, CourseItemResult?) -> CourseItemResult,
): List<CourseItemResult> = coroutineScope {
    val remaining = associateByTo(mutableMapOf()) { it.id }
    val queues = buildList {
        for (group in groups) {
            val items = group.members.mapNotNull { remaining.remove(it) }
            if (items.isNotEmpty()) add(items to group.members.toSet())
        }
        remaining.values.forEach { add(listOf(it) to emptySet<String>()) }
    }
    val results = queues.map { (queue, group) ->
        async {
            var stopped: CourseItemResult? = null
            queue.map { item ->
                val result = request(item, group, stopped)
                if (result.success || result.uncertain) stopped = result
                result
            }
        }
    }.awaitAll().flatten().associateBy { it.item.id }
    map { results.getValue(it.id) }
}
