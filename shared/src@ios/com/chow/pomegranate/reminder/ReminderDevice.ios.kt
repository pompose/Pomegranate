package com.chow.pomegranate.reminder

import androidx.compose.runtime.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chow.pomegranate.data.local.createAppDatabase
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.service.electricity.rememberMeterAccess
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.timeFormat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.toLocalDateTime
import org.koin.mp.KoinPlatform
import platform.Foundation.NSDateComponents
import platform.Foundation.NSTimeZone
import platform.Foundation.timeZoneWithName
import platform.UserNotifications.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.time.Clock
import kotlin.time.Instant

class AppleClassAlarm(val key: String, val fire: Long, val title: String)

interface AppleClassAlarmHost {
    fun authorized(): Boolean
    fun canRequest(): Boolean
    fun requestAccess(done: () -> Unit)
    fun openSettings()
    fun reconcile(
        alarms: List<AppleClassAlarm>, stopLabel: String, skipLabel: String,
        result: (List<String>, Boolean) -> Unit,
    )
}

object AppleClassAlarms {
    internal var host: AppleClassAlarmHost? = null
        private set

    fun install(delegate: AppleClassAlarmHost) {
        host = delegate
    }

    // A notification action can launch the app in the background before Compose starts.
    fun skip(identifier: String, done: () -> Unit) {
        CoroutineScope(Dispatchers.Default).launch {
            try {
                lock.withLock {
                    val running = runCatching { KoinPlatform.getKoin().getOrNull<ClassReminders>() }.getOrNull()
                    val db = if (running == null) createAppDatabase() else null
                    try {
                        val reminders = running ?: ClassReminders(checkNotNull(db))
                        val plans = reminders.plans(currentLocalDate())
                        val plan = plans.first()
                        val alert = plan.alerts.firstOrNull { plan.key(it) + PREVIEW == identifier }
                        if (alert != null) reminders.skipAlarm(plan, alert, nowMillis())
                        reconcile(plans.first())
                    } finally {
                        db?.close()
                    }
                }
            } catch (_: Exception) {
                // Do not let a failed background action terminate the iOS process.
                runCatching { KoinPlatform.getKoin().getOrNull<ClassReminders>() }.getOrNull()?.failed?.value = true
            } finally {
                withContext(Dispatchers.Main) { done() }
            }
        }
    }
}

internal actual val supportsClassAlarm: Boolean get() = AppleClassAlarms.host != null

@Composable
internal actual fun rememberReminderAccess(): ReminderAccess {
    val host = AppleClassAlarms.host
    var allowed by remember { mutableStateOf(host?.authorized() == true) }
    var canRequest by remember { mutableStateOf(host?.canRequest() == true) }
    LifecycleResumeEffect(host) {
        allowed = host?.authorized() == true
        canRequest = host?.canRequest() == true
        onPauseOrDispose {}
    }
    return ReminderAccess(
        checkNotNull(rememberMeterAccess(false)),
        requestAlarm = if (host != null && !allowed && canRequest) ({ done ->
            host.requestAccess {
                allowed = host.authorized()
                canRequest = host.canRequest()
                done(allowed)
            }
        }) else null,
        alarmSettings = if (host != null && !allowed) host::openSettings else null,
    )
}

private const val PREFIX = "class."
private const val PREVIEW = ".upcoming"
private const val PREVIEW_CATEGORY = "class.upcoming"
private const val PREVIEW_LEAD = 10 * 60_000L
private val lock = Mutex()
private fun nowMillis() = Clock.System.now().toEpochMilliseconds()
private fun ReminderPlan.key(alert: ClassAlert) = "$PREFIX${settings.token}.${alert.start}.${alert.fire}"

// Keep native mutations serialized even if the UI switches accounts during a callback.
internal actual suspend fun scheduleReminders(plan: ReminderPlan) = lock.withLock { reconcile(plan) }

private suspend fun reconcile(plan: ReminderPlan) {
    val center = UNUserNotificationCenter.currentNotificationCenter()
    val host = AppleClassAlarms.host
    val notificationsAllowed = !plan.settings.active || suspendCoroutine { continuation ->
        center.getNotificationSettingsWithCompletionHandler { settings ->
            continuation.resume(settings?.authorizationStatus == UNAuthorizationStatusAuthorized)
        }
    }
    val now = nowMillis()
    val useAlarm = plan.useAlarm(host?.authorized() == true)
    // Only ringing events need an extra slot for the advance notice.
    var slots = 48
    val upcoming = plan.upcoming(now).takeWhile {
        slots -= if (useAlarm && it.ring) 2 else 1
        slots >= 0
    }
    val alarms = if (useAlarm) {
        // Keep an alarm already ringing when the app returns to the foreground.
        (plan.alerts.filter { it.due(now) } + upcoming).filter { it.ring }.map {
            AppleClassAlarm(plan.key(it), it.fire, "${it.title} · ${it.body}")
        }
    } else emptyList()
    val (armed, success) = if (host == null) emptySet<String>() to true else suspendCoroutine { continuation ->
        host.reconcile(alarms, plan.stopLabel, plan.skipLabel) { keys, ok ->
            continuation.resume(keys.toSet() to ok)
        }
    }
    val requests = suspendCoroutine { continuation ->
        center.getPendingNotificationRequestsWithCompletionHandler { list ->
            continuation.resume(list.orEmpty().filterIsInstance<UNNotificationRequest>())
        }
    }.filter { it.identifier.startsWith(PREFIX) }.associateBy { it.identifier }
    val desired = buildMap {
        // AlarmKit has its own permission. Do not retry blocked notification requests.
        if (notificationsAllowed) for (alert in upcoming) {
            val id = plan.key(alert)
            put(id, alert)
            if (id in armed && alert.fire - PREVIEW_LEAD > now) put(id + PREVIEW, alert)
        }
    }
    val obsolete = requests.keys - desired.keys
    if (obsolete.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(obsolete.toList())
    val delivered = suspendCoroutine { continuation ->
        center.getDeliveredNotificationsWithCompletionHandler { list ->
            continuation.resume(list.orEmpty().filterIsInstance<UNNotification>().map { it.request.identifier })
        }
    }.filter { id ->
        id.startsWith(PREFIX) && if (id.endsWith(PREVIEW)) {
            val key = id.removeSuffix(PREVIEW)
            key !in armed || key !in desired
        } else plan.alerts.none { id == plan.key(it) }
    }
    if (delivered.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(delivered)
    for ((id, alert) in desired) {
        currentCoroutineContext().ensureActive()
        val preview = id.endsWith(PREVIEW)
        val silent = preview || id in armed
        val passive = silent && !preview
        val fire = if (preview) alert.fire - PREVIEW_LEAD else alert.fire
        val time = Instant.fromEpochMilliseconds(alert.fire).toLocalDateTime(campusZone).time
        val title = if (preview) "${timeFormat.format(time)}  ${plan.previewLabel}" else alert.title
        val body = if (preview) "${alert.title} · ${alert.body}" else alert.body
        val existing = requests[id]?.content
        if (existing?.title == title && existing.body == body && (existing.sound == null) == silent &&
            (existing.interruptionLevel == UNNotificationInterruptionLevel.UNNotificationInterruptionLevelPassive) == passive
        ) continue
        if (fire <= nowMillis()) continue
        val at = Instant.fromEpochMilliseconds(fire).toLocalDateTime(campusZone)
        val parts = NSDateComponents().apply {
            timeZone = NSTimeZone.timeZoneWithName("Asia/Shanghai")
            year = at.year.toLong()
            month = at.month.ordinal + 1L
            day = at.day.toLong()
            hour = at.hour.toLong()
            minute = at.minute.toLong()
            second = 0
        }
        val content = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(body)
            if (!silent) setSound(UNNotificationSound.defaultSound)
            if (passive) setInterruptionLevel(UNNotificationInterruptionLevel.UNNotificationInterruptionLevelPassive)
            if (preview) setCategoryIdentifier(PREVIEW_CATEGORY)
        }
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(parts, repeats = false)
        val request = UNNotificationRequest.requestWithIdentifier(id, content, trigger)
        check(suspendCoroutine { continuation ->
            center.addNotificationRequest(request) { error -> continuation.resume(error == null) }
        })
    }
    // Keep ordinary notifications audible when AlarmKit cannot schedule a particular class.
    check(success)
}
