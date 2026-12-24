package com.chow.pomegranate.service.electricity.demo

import com.chow.pomegranate.service.electricity.*
import com.chow.pomegranate.utils.campusZone
import kotlinx.coroutines.delay
import kotlinx.datetime.*
import kotlin.time.Clock

/** 离线电控服务。与真实接口共用最近读数和区间用量的计算逻辑。 */
internal class MockElectricity(
    private val responseDelayMillis: Long = 350L,
    private val now: () -> LocalDateTime = { Clock.System.now().toLocalDateTime(campusZone) },
) : ElectricityQueries {
    private val referenceDate = now().date
    private val readingTime = LocalTime(10, 0)
    // 按同一基准日生成各区间的累计读数，切换周期时同一天的数值不变。
    private val offsets = listOf(0.0, 0.0, 0.0, 1.03, -0.63, 0.55, -0.08)
    private val sampleRoom = "14607"

    override suspend fun readings(room: ElectricityRoom, from: LocalDate, to: LocalDate): List<ElectricityRecord> {
        delay(responseDelayMillis)
        val current = now()
        val latest = if (current.time < readingTime) current.date.minus(1, DateTimeUnit.DAY) else current.date
        val low = room.code == sampleRoom
        val daily = if (low) 2.86 else 4.20
        val todayRemaining = if (low) 16.32 else 49.05
        val todayTotal = if (low) 454.67 else 300.00
        val records = mutableListOf<ElectricityRecord>()
        var date = from
        while (date <= minOf(to, latest)) {
            val days = referenceDate.toEpochDays() - date.toEpochDays()
            val consumed = days * daily + offsets[days.mod(offsets.size)]
            val remaining = todayRemaining + consumed
            val total = todayTotal - consumed
            records += ElectricityRecord(
                date = date,
                remaining = formatElectricityValue(remaining),
                totalUsage = formatElectricityValue(total),
                totalPurchase = formatElectricityValue(total + remaining),
                time = readingTime.toString(),
            )
            date = date.plus(1, DateTimeUnit.DAY)
        }
        return records
    }
}
