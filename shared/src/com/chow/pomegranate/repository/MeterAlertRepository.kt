package com.chow.pomegranate.repository

import com.chow.pomegranate.service.electricity.*
import com.chow.pomegranate.session.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid
import org.koin.core.annotation.Single

private const val DEMO_OPTIONS = "demo_electricity_subscriptions"

@Single
internal class MeterAlertRepository(
    private val preferences: AppPreferenceRepository,
    private val secure: SecureStore,
    private val calendar: MeterCalendarRepository,
) {
    private val alerts by lazy { MeterAlerts(preferences, secure, meterDevice(), calendar) }
    private val revision = preferences.observe(METER_ACTIVE).distinctUntilChanged()

    private fun holidayKey(demo: Boolean) = if (demo) "demo_$METER_HOLIDAY_UPDATES" else METER_HOLIDAY_UPDATES

    fun holidayUpdates(demo: Boolean) = preferences.observe(holidayKey(demo))
        .map { it != "false" }.distinctUntilChanged()

    suspend fun setHolidayUpdates(demo: Boolean, enabled: Boolean) {
        if (demo) preferences.set(holidayKey(true), enabled.toString())
        else alerts.setHolidayUpdates(enabled)
    }

    suspend fun paused(date: LocalDate) = calendar.paused(date)

    fun status(room: String) = preferences.observe(meterStatusKey(room)).map { value ->
        value?.let { runCatching { Json.decodeFromString<MeterStatus>(it) }.getOrNull() }
    }

    private val config = preferences.observe(METER_CHANGED).distinctUntilChanged().map {
        if (it == null) MeterConfig() else alerts.load()
    }

    // 演示数据单独保存，永远不写入后台任务监听的 METER_ACTIVE。
    private val demoLock = Mutex()
    private val demoConfig = preferences.observe(DEMO_OPTIONS).distinctUntilChanged().map { revision ->
        if (revision == null) demoDefaults()
        else withContext(Dispatchers.IO) { demoLock.withLock { readDemo() } }
    }

    private fun demoDefaults() = MeterConfig(accounts = listOf(
        MeterAccount(id = "demo", sender = "demo@example.com", host = "smtp.example.com"),
        MeterAccount(id = "dorm", sender = "dorm@example.com", host = "smtp.example.com"),
    ))

    private fun readDemo() = secure.get(DEMO_OPTIONS)?.let { Json.decodeFromString<MeterConfig>(it) } ?: demoDefaults()

    private suspend fun updateDemo(edit: (MeterConfig) -> MeterConfig) = withContext(Dispatchers.IO) {
        demoLock.withLock {
            val encoded = Json.encodeToString(edit(readDemo()).withoutSecrets())
            secure.put(DEMO_OPTIONS, encoded)
            check(secure.get(DEMO_OPTIONS) == encoded)
            preferences.set(DEMO_OPTIONS, Uuid.random().toString())
        }
    }

    fun observe(demo: Boolean) = if (demo) demoConfig else config

    suspend fun saveAccount(account: MeterAccount, demo: Boolean) {
        if (!demo) return alerts.saveAccount(account)
        require(account.validServer(allowEmptyHost = true))
        updateDemo { it.withAccount(account.copy(secret = "")) }
    }

    suspend fun removeAccount(id: String, demo: Boolean) {
        if (!demo) return alerts.removeAccount(id)
        updateDemo { it.withoutAccount(id) }
    }

    suspend fun save(options: MeterOptions, demo: Boolean, expected: MeterOptions? = null): Boolean {
        if (!demo) return alerts.save(options, expected)
        updateDemo {
            if (expected != null) check((it.subscriptions[options.room] ?: MeterOptions(room = options.room)) == expected)
            it.withSubscription(options)
        }
        return false
    }

    suspend fun poll() {
        revision.collectLatest { active ->
            if (active != null) while (true) delay(alerts.refresh())
        }
    }
}
