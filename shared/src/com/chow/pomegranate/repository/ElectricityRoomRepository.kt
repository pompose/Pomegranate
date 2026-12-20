package com.chow.pomegranate.repository

import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.service.electricity.ElectricityRoom
import com.chow.pomegranate.service.electricity.electricityRoomFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single

/** 按最近使用顺序保存完整房号。首项是当前查询宿舍，提醒订阅有独立的房号。 */
@Single
internal class ElectricityRoomRepository(private val preferences: AppPreferenceRepository) {
    private val mutex = Mutex()

    private fun key(demo: Boolean) = if (demo) PreferenceKeys.DEMO_ELECTRICITY_ROOMS else PreferenceKeys.ELECTRICITY_ROOMS

    fun observe(demo: Boolean) = preferences.observe(key(demo)).map { raw ->
        val codes = when {
            raw != null -> Json.decodeFromString<List<String>>(raw)
            demo -> listOf("14607")
            else -> emptyList()
        }
        codes.distinct().mapNotNull { electricityRoomFor(null, it) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun save(demo: Boolean, room: ElectricityRoom, select: Boolean) = mutex.withLock {
        val rooms = observe(demo).first()
        val codes = if (select) listOf(room.code) + rooms.map { it.code } else rooms.map { it.code } + room.code
        preferences.set(key(demo), Json.encodeToString(codes.distinct()))
    }

    suspend fun remove(demo: Boolean, code: String) = mutex.withLock {
        val codes = observe(demo).first().map { it.code }.filterNot { it == code }
        preferences.set(key(demo), Json.encodeToString(codes))
    }
}
