package com.chow.pomegranate.repository

import com.chow.pomegranate.service.electricity.ElectricityClient
import com.chow.pomegranate.service.electricity.ElectricityQueries
import com.chow.pomegranate.service.electricity.ElectricityRoom
import com.chow.pomegranate.service.electricity.demo.MockElectricity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.koin.core.annotation.Factory

/** 每个用电页独立持有房间会话。演示模式不初始化校园网客户端。 */
@Factory
internal class ElectricityRepository(private val mode: DemoModeRepository) {
    private val client = lazy { ElectricityClient() }
    private val mock by lazy { MockElectricity() }

    private suspend fun source(): ElectricityQueries = if (mode.isEnabled()) mock else client.value

    // 首次访问会初始化 Ktor，响应返回后还需解析 HTML，均在后台完成。
    suspend fun check(room: ElectricityRoom, today: LocalDate) = withContext(Dispatchers.IO) {
        source().check(room, today)
    }

    suspend fun usage(room: ElectricityRoom, from: LocalDate, to: LocalDate) = withContext(Dispatchers.IO) {
        source().usage(room, from, to)
    }

    fun close() {
        if (client.isInitialized()) client.value.close()
    }
}
