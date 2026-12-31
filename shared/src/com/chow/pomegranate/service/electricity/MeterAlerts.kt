package com.chow.pomegranate.service.electricity

import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.METER_HOLIDAY_UPDATES
import com.chow.pomegranate.repository.MeterCalendarRepository
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.ui.theme.ThemeMode
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.runSuspendCatching
import com.chow.pomegranate.utils.toCampusInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class MeterConfirmationFailed : Exception()

@Serializable
internal enum class MeterOutcome { Updated, Unreachable, Incomplete, MailFailed, SystemFailed, BothFailed }

@Serializable
internal data class MeterStatus(val time: String, val outcome: MeterOutcome, val remaining: String? = null)

internal const val METER_ACTIVE = "electricity_alerts_enabled"
internal const val METER_CHANGED = "electricity_subscriptions_changed"
internal fun meterStatusKey(room: String) = "electricity_alerts_status.$room"
private const val OPTIONS = "electricity_subscriptions"
private const val DELIVERED = "electricity_alerts_sent"
private const val RUN = "electricity_alerts_run"
internal val defaultMeterRefreshTime = LocalTime(10, 5)
private val retryOffsets = listOf(10.minutes, 25.minutes, 1.hours)
private val alertLock = Mutex()
private val refreshLock = Mutex()

// 只留当天待发报告所需的读数。发送时可离开校园网，重启后也不必重新查表。
@Serializable
private data class MeterRun(
    val day: LocalDate,
    val next: Instant,
    val records: List<ElectricityRecord> = emptyList(),
    val failures: Int = 0,
)

/** 每天只在尚未取得当天读数时安排补查，错过的时间点不补排。 */
internal fun nextMeterRefresh(
    now: Instant,
    refreshTime: LocalTime = defaultMeterRefreshTime,
    missingReading: Boolean = false,
): Instant {
    val today = now.toLocalDateTime(campusZone).date
    val start = today.atTime(refreshTime).toCampusInstant()
    if (now < start) return start
    if (missingReading) {
        for (offset in retryOffsets) {
            val retry = start + offset
            if (retry > now && retry.toLocalDateTime(campusZone).date == today) return retry
        }
    }
    return today.plus(1, DateTimeUnit.DAY).atTime(refreshTime).toCampusInstant()
}

private fun Instant.delayFrom(now: Instant) = (this - now).inWholeMilliseconds.coerceAtLeast(1_000L)

@Serializable
internal data class MeterRecipient(
    val address: String = "",
    val reportTime: LocalTime? = null,
    val id: String = Uuid.random().toString(),
) {
    override fun toString() = "MeterRecipient(redacted)"
}

internal data class MeterChannel(val id: String, val recipient: MeterRecipient?, val reportTime: LocalTime)

@Serializable
internal data class MeterConfig(
    val accounts: List<MeterAccount> = emptyList(),
    val subscriptions: Map<String, MeterOptions> = emptyMap(),
) {
    fun account(id: String?) = accounts.firstOrNull { it.id == id }
    fun roomsUsing(id: String) = subscriptions.values.filter { it.email && it.accountId == id }
    fun withoutSecrets() = copy(accounts = accounts.map { it.copy(secret = "") })

    fun withAccount(input: MeterAccount): MeterConfig {
        val old = account(input.id)
        if (accounts.any { it.id != input.id && it.sender.equals(input.sender, ignoreCase = true) }) {
            throw MeterAccountDuplicate()
        }
        if (old != null && old.sender != input.sender && roomsUsing(input.id).isNotEmpty()) throw MeterAccountInUse()
        val updated = if (old == null) accounts + input else accounts.map { if (it.id == input.id) input else it }
        return copy(accounts = updated)
    }

    fun withoutAccount(id: String): MeterConfig {
        if (roomsUsing(id).isNotEmpty()) throw MeterAccountInUse()
        return copy(accounts = accounts.filterNot { it.id == id })
    }

    fun withSubscription(input: MeterOptions): MeterConfig {
        require(input.valid() && electricityRoomFor(null, input.room) != null)
        if (!input.active) return copy(subscriptions = subscriptions - input.room)
        if (input.email) checkNotNull(account(input.accountId))
        val clean = if (input.email) input else input.copy(accountId = null, recipients = emptyList())
        return copy(subscriptions = subscriptions + (input.room to clean))
    }
}

internal class MeterAccountInUse : Exception()
internal class MeterAccountDuplicate : Exception()
internal class MeterLoginFailed : Exception()

@Serializable
internal data class MeterOptions(
    val room: String = "",
    val system: Boolean = false,
    val email: Boolean = false,
    val low: Boolean = true,
    val threshold: String = formatElectricityThreshold(LOW_BALANCE_THRESHOLD),
    val daily: Boolean = false,
    val weekly: Boolean = false,
    val monthly: Boolean = false,
    val refreshTime: LocalTime = defaultMeterRefreshTime,
    val reportTime: LocalTime = LocalTime(10, 30),
    val accountId: String? = null,
    val recipients: List<MeterRecipient> = emptyList(),
) {
    val active get() = system || email
    val roomLabel: String
        get() = electricityRoomFor(null, room)?.let {
            "${it.building.displayNumber} 栋 ${it.roomNumber} 室（${it.code}）"
        } ?: room

    // 普通偏好里只记录随机标识和发送进度，不保存邮箱地址。
    fun channels(): List<MeterChannel> = buildList {
        if (system) add(MeterChannel("system", null, reportTime))
        if (email) recipients.forEach { add(MeterChannel(it.id, it, it.reportTime ?: reportTime)) }
    }

    fun valid(): Boolean {
        if (!active) return true
        val limit = threshold.toDoubleOrNull()
        return (low || daily || weekly || monthly) &&
            (!low || limit != null && limit.isFinite() && limit > 0) &&
            (!email || validMail()) && electricityRoomFor(null, room) != null
    }

    override fun toString() = "MeterOptions(redacted)"
}

internal data class ReportPeriod(val id: String, val name: String, val start: LocalDate, val end: LocalDate)

internal fun reportPeriods(options: MeterOptions, today: LocalDate): List<ReportPeriod> = buildList {
    val yesterday = today.minus(1, DateTimeUnit.DAY)
    if (options.daily) add(ReportPeriod("day", "日报", yesterday, yesterday))
    if (options.weekly) {
        val monday = today.minus(today.dayOfWeek.ordinal, DateTimeUnit.DAY)
        add(ReportPeriod("week", "周报", monday.minus(7, DateTimeUnit.DAY), monday.minus(1, DateTimeUnit.DAY)))
    }
    if (options.monthly) {
        val first = today.minus(today.day - 1, DateTimeUnit.DAY)
        add(ReportPeriod("month", "月报", first.minus(1, DateTimeUnit.MONTH), first.minus(1, DateTimeUnit.DAY)))
    }
}

internal sealed interface MeterMessage {
    val id: String
    val stamp: String
    val title: String
    val text: String
    val notificationText: String get() = text
}

internal class MeterReport(period: ReportPeriod, val usage: ElectricityUsage, total: Double) : MeterMessage {
    override val id = period.id
    override val stamp = period.end.toString()
    override val title = "宿舍用电${period.name}"
    val consumption = formatElectricityValue(total)
    val average = formatElectricityValue(total / usage.days.size)
    override val notificationText get() = if (id == "day") "昨天用电 $consumption 度。" else text
    override val text = if (id == "day") {
        "${period.start} 用电 $consumption 度。"
    } else {
        "${period.start} 至 ${period.end}，共 ${usage.days.size} 天，用电 $consumption 度，日均 $average 度。"
    }
}

internal class MeterLowBalance(val latest: ElectricityRecord, val threshold: String) : MeterMessage {
    override val id = "low"
    override val stamp = "low"
    override val title = "宿舍电量不足"
    override val text = "${latest.readingAt} 剩余 ${latest.remaining} 度，低于 $threshold 度。"
}

internal fun ReportPeriod.message(rows: List<ElectricityRecord>): MeterMessage? {
    val length = start.daysUntil(end) + 1
    val report = electricityUsageFor(rows, start, end)
    // 抄表滞后时等待下次检查，避免把缺少读数的日期计为零并提前标记已发。
    if (report.days.size != length || report.hasMissingUsage) return null
    val total = report.totalUsage ?: return null
    return MeterReport(this, report, total)
}

private suspend fun meterReadings(room: ElectricityRoom, from: LocalDate, to: LocalDate): List<ElectricityRecord> {
    val client = ElectricityClient()
    return try {
        client.readings(room, from, to)
    } finally {
        client.close()
    }
}

internal class MeterAlerts(
    private val preferences: AppPreferenceRepository,
    private val secure: SecureStore,
    private val device: MeterDevice,
    private val calendar: MeterCalendarRepository,
    private val readings: suspend (ElectricityRoom, LocalDate, LocalDate) -> List<ElectricityRecord> = ::meterReadings,
) {
    private fun readConfig(): MeterConfig =
        secure.get(OPTIONS)?.let { Json.decodeFromString<MeterConfig>(it) } ?: MeterConfig()

    suspend fun load() = withContext(Dispatchers.IO) { alertLock.withLock { readConfig().withoutSecrets() } }

    private suspend fun persist(config: MeterConfig) {
        val now = Clock.System.now()
        val today = now.toLocalDateTime(campusZone).date
        val next = config.subscriptions.values.minOfOrNull { options ->
            lastRun(options.room)?.takeIf { it.day == today }?.next
                ?: today.atTime(options.refreshTime).toCampusInstant()
        }
        if (next != null || preferences.get(METER_ACTIVE) != null) device.schedule(next?.delayFrom(now))
        if (config.accounts.isEmpty() && config.subscriptions.isEmpty()) {
            secure.remove(OPTIONS)
        } else {
            val encoded = Json.encodeToString(config)
            secure.put(OPTIONS, encoded)
            check(secure.get(OPTIONS) == encoded)
        }
        val revision = Uuid.random().toString()
        preferences.set(METER_ACTIVE, revision.takeIf { next != null })
        preferences.set(METER_CHANGED, revision)
    }

    suspend fun setHolidayUpdates(enabled: Boolean) = alertLock.withLock {
        check(preferences.get(PreferenceKeys.DEMO_MODE) != "true")
        preferences.set(METER_HOLIDAY_UPDATES, enabled.toString())
        if (preferences.get(METER_ACTIVE) != null) {
            // 使正在进行的查询失效，并在开关改变后重新计算最近的执行时间。
            preferences.set(METER_ACTIVE, Uuid.random().toString())
            device.schedule(1_000L)
        }
    }

    suspend fun saveAccount(input: MeterAccount) = withContext(Dispatchers.IO) {
        require(input.id.isNotBlank() && input.validServer())
        alertLock.withLock {
            check(preferences.get(PreferenceKeys.DEMO_MODE) != "true")
            val updated = readConfig().withAccount(input)
            require(input.secret.isNotBlank())
            runSuspendCatching { verifyMeterAccount(device, input) }.getOrElse { throw MeterLoginFailed() }
            persist(updated)
        }
    }

    suspend fun removeAccount(id: String) = withContext(Dispatchers.IO) {
        alertLock.withLock {
            check(preferences.get(PreferenceKeys.DEMO_MODE) != "true")
            persist(readConfig().withoutAccount(id))
        }
    }

    suspend fun save(settings: MeterOptions, expected: MeterOptions? = null) = withContext(Dispatchers.IO) {
        alertLock.withLock {
            check(preferences.get(PreferenceKeys.DEMO_MODE) != "true")
            val config = readConfig()
            val room = settings.room
            val previous = config.subscriptions[room]
            if (expected != null) check((previous ?: MeterOptions(room = room)) == expected)
            val updated = config.withSubscription(settings)
            if (updated == config) return@withLock false
            val clean = updated.subscriptions[room] ?: MeterOptions(room = room)
            val confirmed = if (clean.email) {
                confirmRecipients(checkNotNull(config.account(clean.accountId)), previous, clean)
            } else false
            val retainedRun = when {
                !clean.active -> null
                previous?.copy(
                    reportTime = clean.reportTime, recipients = clean.recipients, accountId = clean.accountId,
                ) == clean ->
                    lastRun(room)?.takeIf { it.records.isNotEmpty() }?.let {
                        it.copy(next = it.day.atTime(clean.refreshTime).toCampusInstant())
                    }
                else -> null
            }
            val unchanged = clean.channels().filter { channel ->
                previous?.channels()?.any {
                    it.id == channel.id && it.recipient?.address.equals(channel.recipient?.address, ignoreCase = true)
                } == true
            }.map { it.id }.toSet()
            val retained = delivered(room).filterKeys { it.substringBefore('.') in unchanged }
            preferences.set("$DELIVERED.$room", retained.takeIf { it.isNotEmpty() }?.let { Json.encodeToString(it) })
            preferences.set("$RUN.$room", retainedRun?.let { Json.encodeToString(it) })
            preferences.remove(meterStatusKey(room))
            persist(updated)
            confirmed
        }
    }

    private suspend fun mailColors(): MeterMailColors {
        val mode = preferences.get(PreferenceKeys.THEME_MODE)?.toIntOrNull()
        val dark = when (ThemeMode.entries.getOrNull(mode ?: -1)) {
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
            else -> device.isSystemDark()
        }
        return MeterMailColors(preferences.get(PreferenceKeys.PRIMARY_COLOR), dark)
    }

    private suspend fun confirmRecipients(account: MeterAccount, previous: MeterOptions?, clean: MeterOptions): Boolean {
        val confirmations = clean.recipients.filter { recipient ->
            previous?.accountId != account.id ||
                previous.recipients.none { it.address.equals(recipient.address, ignoreCase = true) }
        }
        if (confirmations.isEmpty()) return false
        try {
            sendMeterMail(device, account, confirmations, clean.confirmationMail(mailColors()))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw MeterConfirmationFailed()
        }
        return true
    }

    /** 前台和系统任务共用同一个进度，返回距离下一次检查的毫秒数。 */
    suspend fun refresh(at: Instant = Clock.System.now(), background: Boolean = false): Long = withContext(Dispatchers.IO) {
        refreshLock.withLock {
            val revision = preferences.get(METER_ACTIVE) ?: return@withLock 1.hours.inWholeMilliseconds
            val delay = if (preferences.get(PreferenceKeys.DEMO_MODE) == "true") {
                1.hours.inWholeMilliseconds
            } else {
                runSuspendCatching {
                    val config = alertLock.withLock { readConfig() }
                    val today = at.toLocalDateTime(campusZone).date
                    val paused = calendar.paused(today)
                    config.subscriptions.values.minOfOrNull { options ->
                        if (paused) return@minOfOrNull today.plus(1, DateTimeUnit.DAY)
                            .atTime(options.refreshTime).toCampusInstant()
                        runSuspendCatching {
                            checkToday(revision, at, options, config.account(options.accountId))
                        }.getOrDefault(at + 1.hours)
                    }?.delayFrom(at) ?: 1.hours.inWholeMilliseconds
                }
                    .getOrDefault(1.hours.inWholeMilliseconds)
            }
            if (background) alertLock.withLock {
                if (preferences.get(METER_ACTIVE) == revision) device.schedule(delay)
            }
            delay
        }
    }

    private suspend fun lastRun(room: String): MeterRun? =
        preferences.get("$RUN.$room")?.let { Json.decodeFromString<MeterRun>(it) }

    private suspend fun checkToday(
        revision: String, at: Instant, options: MeterOptions, account: MeterAccount?,
    ): Instant {
        check(options.active && options.valid())
        val now = at.toLocalDateTime(campusZone)
        val today = now.date
        val start = today.atTime(options.refreshTime).toCampusInstant()
        if (at < start) return start
        val previous = lastRun(options.room)?.takeIf { it.day == today }
        if (previous != null && previous.next > at) return previous.next

        val tomorrow = nextMeterRefresh(at, options.refreshTime)
        val channels = options.channels()
        val sent = delivered(options.room).toMutableMap()
        val periods = reportPeriods(options, today).filter { period ->
            channels.any { sent["${it.id}.${period.id}"] != period.end.toString() }
        }
        if (!options.low && periods.isEmpty()) return tomorrow

        val nextReport = channels.filter { channel ->
            channel.reportTime > now.time && periods.any { sent["${channel.id}.${it.id}"] != it.end.toString() }
        }.minOfOrNull { today.atTime(it.reportTime).toCampusInstant() }
        val rows = previous?.records.orEmpty().ifEmpty {
            val recent = today.minus(7, DateTimeUnit.DAY)
            val from = periods.minOfOrNull { it.start.minus(1, DateTimeUnit.DAY) }?.let { minOf(it, recent) } ?: recent
            val room = checkNotNull(electricityRoomFor(null, options.room))
            runSuspendCatching { readings(room, from, today) }.getOrDefault(emptyList())
        }
        return alertLock.withLock {
            if (preferences.get(METER_ACTIVE) != revision || preferences.get(PreferenceKeys.DEMO_MODE) == "true") {
                return@withLock tomorrow
            }
            val hasToday = rows.any { it.date == today }
            val result = when {
                rows.isEmpty() -> Delivery(MeterOutcome.Unreachable, incomplete = true)
                !hasToday -> Delivery(MeterOutcome.Incomplete, incomplete = true)
                else -> deliver(options, rows, periods, now.time, sent, account)
            }
            val missing = result.incomplete
            val failures = if (missing || result.failed) (previous?.failures ?: 0) + 1 else 0
            var next = if (hasToday) nextReport ?: tomorrow
                else nextMeterRefresh(at, options.refreshTime, missingReading = true)
            // 读数滞后按宿舍的计划补查，连接或投递失败另外按小时重试。
            if ((rows.isEmpty() || hasToday) && failures in 1..3) {
                val retry = at + 1.hours
                if (retry.toLocalDateTime(campusZone).date == today) next = minOf(next, retry)
            }
            val cache = if (!missing && next < tomorrow) rows else emptyList()
            preferences.set("$RUN.${options.room}", Json.encodeToString(MeterRun(today, next, cache, failures)))
            val time = now.toString().take(16).replace('T', ' ')
            preferences.set(meterStatusKey(options.room), Json.encodeToString(MeterStatus(time, result.outcome, result.remaining)))
            next
        }
    }

    private suspend fun delivered(room: String): Map<String, String> =
        preferences.get("$DELIVERED.$room")?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()

    internal data class Delivery(
        val outcome: MeterOutcome,
        val incomplete: Boolean = false,
        val remaining: String? = null,
    ) {
        val failed get() = outcome == MeterOutcome.MailFailed || outcome == MeterOutcome.SystemFailed ||
            outcome == MeterOutcome.BothFailed
    }

    internal suspend fun deliver(
        options: MeterOptions,
        rows: List<ElectricityRecord>,
        periods: List<ReportPeriod>,
        now: LocalTime,
        sent: MutableMap<String, String>,
        account: MeterAccount?,
    ): Delivery {
        val latest = rows.maxWith(compareBy({ it.date }, { it.time }))
        val balance = latest.remainingValue?.takeIf { it.isFinite() }
        val messages = periods.mapNotNull { it.message(rows) }.toMutableList()
        val missing = messages.size < periods.size || (options.low && balance == null)
        if (options.low && balance != null) {
            if (balance < options.threshold.toDouble()) {
                messages += MeterLowBalance(latest, options.threshold)
            } else {
                sent.keys.removeAll { it.endsWith(".low") }
                preferences.set("$DELIVERED.${options.room}", Json.encodeToString(sent))
            }
        }
        var colors: MeterMailColors? = null
        var mailFailed = false
        var systemFailed = false
        for (channel in options.channels()) {
            val due = messages.filter {
                (it.id == "low" || now >= channel.reportTime) && sent["${channel.id}.${it.id}"] != it.stamp
            }
            if (due.isEmpty()) continue
            currentCoroutineContext().ensureActive()
            if (preferences.get(PreferenceKeys.DEMO_MODE) == "true") break
            try {
                if (channel.recipient != null) {
                    val palette = colors ?: mailColors().also { colors = it }
                    sendMeterMail(device, checkNotNull(account), listOf(channel.recipient), options.reminderMail(due, palette))
                    due.forEach { sent["${channel.id}.${it.id}"] = it.stamp }
                    preferences.set("$DELIVERED.${options.room}", Json.encodeToString(sent))
                } else {
                    for (message in due) {
                        check(device.notify(
                            "${options.room}.${message.id}", "${options.roomLabel} · ${message.title}", message.notificationText,
                        ))
                        sent["system.${message.id}"] = message.stamp
                        preferences.set("$DELIVERED.${options.room}", Json.encodeToString(sent))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (channel.recipient != null) mailFailed = true else systemFailed = true
            }
        }
        val outcome = when {
            mailFailed && systemFailed -> MeterOutcome.BothFailed
            mailFailed -> MeterOutcome.MailFailed
            systemFailed -> MeterOutcome.SystemFailed
            missing -> MeterOutcome.Incomplete
            else -> MeterOutcome.Updated
        }
        return Delivery(outcome, missing, latest.remaining.takeIf { balance != null })
    }
}
