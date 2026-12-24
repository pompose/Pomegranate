package com.chow.pomegranate.repository

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal fun List<FavoriteCourse>.requestGroups(): Map<String, List<FavoriteCourse>> =
    filter { it.course.courseId.isNotBlank() }
        .groupBy { it.course.courseId }
        .mapValues { (_, group) ->
            group.distinctBy { it.course.id }.sortedBy { it.requestRank ?: Int.MAX_VALUE }
        }.filterValues { it.size > 1 }

internal fun Map<String, List<FavoriteCourse>>.savedOrders(): Map<String, List<String>> =
    filterValues { group -> group.any { it.requestRank != null } }
        .mapValues { (_, group) -> group.map { it.course.id } }

// 各组独立执行，结果仍按原清单顺序展示。
internal suspend fun <T> List<CourseCartItem>.requestInOrder(
    orders: Map<String, List<String>>,
    request: suspend (CourseCartItem) -> T,
): List<T> = coroutineScope {
    if (orders.isEmpty()) return@coroutineScope map { async { request(it) } }.awaitAll()
    val queues = withIndex().groupBy { it.value.courseCode }.flatMap { (code, items) ->
        val order = orders[code].orEmpty()
        val (ordered, parallel) = items.partition { it.value.id in order }
        buildList {
            if (ordered.isNotEmpty()) add(ordered.sortedBy { order.indexOf(it.value.id) })
            parallel.forEach { add(listOf(it)) }
        }
    }
    queues.map { queue ->
        async { queue.map { it.index to request(it.value) } }
    }.awaitAll().flatten().sortedBy { it.first }.map { it.second }
}
