package com.chow.pomegranate.service.electricity

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/** 学校电控系统的低电量预警线（度）。 */
internal const val LOW_BALANCE_THRESHOLD = 20.0

/** 日期选择器允许查询的最早日期。 */
internal val ELECTRICITY_MIN_DATE: LocalDate = LocalDate(2020, 1, 1)

/** 电控系统登录页列出的楼栋。名称与系统保持一致，房间编号前两位即楼栋号。 */
internal data class ElectricityBuilding(
    val id: String,
    val number: String,
) {
    val name: String get() = "${number}栋"
    val roomPrefix: String get() = number.padStart(2, '0')
    val displayNumber: String get() = number.trimStart('0')
}

internal val ELECTRICITY_BUILDINGS: List<ElectricityBuilding> = listOf(
    ElectricityBuilding("1707", "01"),
    ElectricityBuilding("1708", "02"),
    ElectricityBuilding("1709", "03"),
    ElectricityBuilding("1", "04"),
    ElectricityBuilding("2", "05"),
    ElectricityBuilding("3", "06"),
    ElectricityBuilding("4", "07"),
    ElectricityBuilding("5", "08"),
    ElectricityBuilding("731", "10"),
    ElectricityBuilding("732", "11"),
    ElectricityBuilding("733", "12"),
    ElectricityBuilding("1710", "13"),
    ElectricityBuilding("1711", "14"),
    ElectricityBuilding("1712", "15"),
    ElectricityBuilding("734", "16"),
    ElectricityBuilding("735", "17"),
    ElectricityBuilding("736", "18"),
    ElectricityBuilding("1713", "19"),
    ElectricityBuilding("1714", "20"),
    ElectricityBuilding("1715", "21"),
)

/**
 * 已解析的电控房间。
 *
 * @property roomNumber 用户看到的房间号（如 607）
 * @property code 电控系统使用的完整房间编号（如 14607）
 */
internal data class ElectricityRoom(
    val building: ElectricityBuilding,
    val roomNumber: String,
    val code: String,
) {
    val key: String get() = code
}

/** 自定义楼栋只保存楼号，登录时从页面匹配实际 ID，不猜测服务端编号。 */
internal fun electricityBuildingFor(input: String): ElectricityBuilding? {
    if (input.length !in 1..2 || input.any { it !in '0'..'9' }) return null
    val number = input.padStart(2, '0')
    if (number == "00" || number == "09" || number == "22") return null
    return ELECTRICITY_BUILDINGS.firstOrNull { it.roomPrefix == number } ?: ElectricityBuilding("", number)
}

/** 3 位房间号补上楼栋前缀；5 位完整编号直接使用并从编号推断楼栋。 */
internal fun electricityRoomFor(building: ElectricityBuilding?, input: String): ElectricityRoom? {
    val digits = input.trim()
    if (digits.length !in setOf(3, 5) || digits.any { !it.isDigit() }) return null
    if (digits.length == 5) {
        val inferred = electricityBuildingFor(digits.take(2)) ?: return null
        return ElectricityRoom(inferred, digits.drop(2), digits)
    }
    val selected = building ?: return null
    return ElectricityRoom(selected, digits, selected.roomPrefix + digits)
}

/** 一条抄表记录。数值保留学校页面上的原始字符串用于展示。 */
@Serializable
internal data class ElectricityRecord(
    val date: LocalDate,
    val remaining: String,
    val totalUsage: String,
    val totalPurchase: String,
    val time: String,
) {
    val remainingValue: Double? get() = remaining.toDoubleOrNull()
    val totalUsageValue: Double? get() = totalUsage.toDoubleOrNull()
    val readingAt: String get() = if (time.isEmpty()) date.toString() else "$date $time"
}

internal data class ElectricityDay(
    val date: LocalDate,
    val usage: Double?,
    val remaining: String,
    val time: String,
)

internal data class ElectricityUsage(
    val start: LocalDate,
    val end: LocalDate,
    val days: List<ElectricityDay>,
) {
    /** 已知每日用电量之和；首日缺少前一条记录时不计入。 */
    val totalUsage: Double?
        get() = days.mapNotNull { it.usage }.takeIf { it.isNotEmpty() }?.sum()

    val hasMissingUsage: Boolean
        get() = days.any { it.usage == null }
}

/** 最近一次抄表以及最近几天的记录，供余额提醒和「昨天」列表共用。 */
internal data class ElectricityLatest(
    val latest: ElectricityRecord?,
    val recent: List<ElectricityRecord>,
)

private val EMAIL_ADDRESS = Regex("""^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$""")

internal fun isElectricityEmailValid(value: String): Boolean = EMAIL_ADDRESS.matches(value.trim())

internal enum class ElectricityFailure {
    BuildingNotFound,
    RoomNotFound,
    Unreachable,
    Response,
    SessionExpired,
}

internal class ElectricityException(
    val failure: ElectricityFailure,
    cause: Throwable? = null,
) : IllegalStateException(cause?.message, cause)

internal interface ElectricityQueries {
    suspend fun readings(room: ElectricityRoom, from: LocalDate, to: LocalDate): List<ElectricityRecord>

    suspend fun check(room: ElectricityRoom, today: LocalDate): ElectricityLatest {
        val rows = readings(room, today.minus(7, DateTimeUnit.DAY), today)
        return ElectricityLatest(rows.lastOrNull(), rows)
    }

    suspend fun usage(room: ElectricityRoom, from: LocalDate, to: LocalDate): ElectricityUsage {
        if (to < from) return ElectricityUsage(from, to, emptyList())
        val rows = readings(room, from.minus(1, DateTimeUnit.DAY), to)
        return electricityUsageFor(rows, from, to)
    }
}

/** 根据累计用电量差值计算每日用电。 */
internal fun electricityUsageFor(
    records: List<ElectricityRecord>,
    start: LocalDate,
    end: LocalDate,
): ElectricityUsage {
    if (end < start) return ElectricityUsage(start, end, emptyList())
    val sorted = records.sortedBy { it.date }
    val byDate = sorted.associateBy { it.date }
    val days = mutableListOf<ElectricityDay>()
    var date = start
    while (date <= end) {
        val record = byDate[date]
        if (record != null) {
            val previous = byDate[date.minus(1, DateTimeUnit.DAY)]
            val currentUsage = record.totalUsageValue
            val previousUsage = previous?.totalUsageValue
            val usage = if (currentUsage != null && previousUsage != null) {
                (currentUsage - previousUsage).takeIf { it.isFinite() && it >= 0 }
            } else {
                null
            }
            days += ElectricityDay(date, usage, record.remaining, record.time)
        }
        date = date.plus(1, DateTimeUnit.DAY)
    }
    return ElectricityUsage(start, end, days)
}

/** 固定两位小数，避免跨平台格式化差异。 */
internal fun formatElectricityValue(value: Double): String {
    val scaled = (value * 100).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val absolute = abs(scaled)
    return "$sign${absolute / 100}.${(absolute % 100).toString().padStart(2, '0')}"
}

/** 阈值等整数场景去掉无意义的小数位。 */
internal fun formatElectricityThreshold(value: Double): String =
    formatElectricityValue(value).let { formatted ->
        if (formatted.endsWith(".00")) formatted.dropLast(3) else formatted.trimEnd('0').trimEnd('.')
    }
