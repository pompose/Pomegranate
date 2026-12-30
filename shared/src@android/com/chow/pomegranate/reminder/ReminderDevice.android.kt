package com.chow.pomegranate.reminder

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.room3.Room
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.openDatabase
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.service.electricity.rememberNotificationAccess
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.timeFormat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.toLocalDateTime
import org.koin.mp.KoinPlatform
import kotlin.time.Instant

internal actual val supportsClassAlarm = true
private const val CHANNEL = "class_reminders"
private const val FIRE = "com.chow.pomegranate.CLASS_REMINDER"
private const val PREVIEW = "com.chow.pomegranate.UPCOMING_CLASS_ALARM"
private const val SKIP = "com.chow.pomegranate.SKIP_CLASS_ALARM"
private const val PREVIEW_CHANNEL = "upcoming_class_alarms"
private const val PREVIEW_LEAD = 10 * 60_000L
internal const val STOP_ALARM = "com.chow.pomegranate.STOP_CLASS_ALARM"
private val lock = Mutex()

private fun Context.exactAllowed() = Build.VERSION.SDK_INT < 31 ||
    checkNotNull(getSystemService(AlarmManager::class.java)).canScheduleExactAlarms()

@Composable
internal actual fun rememberReminderAccess(): ReminderAccess {
    val context = LocalContext.current
    var exact by remember { mutableStateOf(context.exactAllowed()) }
    LifecycleResumeEffect(context) {
        exact = context.exactAllowed()
        onPauseOrDispose {}
    }
    return ReminderAccess(rememberNotificationAccess(CHANNEL), exactSettings = if (exact) null else ({
        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri()))
    }))
}

internal actual suspend fun scheduleReminders(plan: ReminderPlan) {
    val context = KoinPlatform.getKoin().get<Context>().applicationContext
    withContext(Dispatchers.IO) { lock.withLock { context.reconcile(plan) } }
}

// Only the next class and its optional silent heads-up are armed.
@SuppressLint("ScheduleExactAlarm")
private fun Context.reconcile(plan: ReminderPlan) {
    val alarms = checkNotNull(getSystemService(AlarmManager::class.java))
    val manager = checkNotNull(getSystemService(NotificationManager::class.java))
    val notifications = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    val exact = notifications && exactAllowed()
    ClassAlarmService.cancelObsolete(this, plan, exact)
    // A ringing service needs its visible Stop action. Re-arm on resume after a grant.
    val next = if (notifications) plan.alerts.firstOrNull { it.fire > System.currentTimeMillis() } else null
    val intent = Intent(this, ClassReminderReceiver::class.java).setAction(FIRE)
        .putExtra("token", plan.settings.token).putExtra("start", next?.start ?: 0)
        .putExtra("fire", next?.fire ?: 0)
    val operation = PendingIntent.getBroadcast(
        this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    var ringing = false
    if (next == null) alarms.cancel(operation)
    else {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, plan.channel, NotificationManager.IMPORTANCE_DEFAULT))
        try {
            when {
                next.ring && plan.useAlarm(exact) -> {
                    alarms.setAlarmClock(AlarmManager.AlarmClockInfo(next.fire, launchTimetable()), operation)
                    ringing = true
                }
                exact -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fire, operation)
                else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fire, operation)
            }
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fire, operation)
        }
    }
    updatePreview(alarms, manager, plan, next.takeIf { ringing })
    // Remove only obsolete class notifications, including when another account is activated.
    manager.activeNotifications.filter { it.notification.channelId == CHANNEL }.forEach { posted ->
        val extras = posted.notification.extras
        if (extras.getString("token") != plan.settings.token || plan.alerts.none {
                it.start == extras.getLong("start") && it.title == extras.getString(Notification.EXTRA_TITLE) &&
                    it.body == extras.getString(Notification.EXTRA_TEXT)
            }) manager.cancel(posted.tag, posted.id)
    }
}

@SuppressLint("MissingPermission", "ScheduleExactAlarm")
private fun Context.updatePreview(
    alarms: AlarmManager, manager: NotificationManager, plan: ReminderPlan, next: ClassAlert?,
) {
    val preview = PendingIntent.getBroadcast(
        this, 0, Intent(this, ClassReminderReceiver::class.java).setAction(PREVIEW), PendingIntent.FLAG_IMMUTABLE,
    )
    val remaining = (next?.fire ?: 0) - System.currentTimeMillis()
    alarms.cancel(preview)
    if (next == null || remaining <= 0 || !manager.areNotificationsEnabled() ||
        manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE ||
        manager.getNotificationChannel(PREVIEW_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    ) {
        manager.cancel(PREVIEW_CHANNEL, 1)
        return
    }
    if (remaining > PREVIEW_LEAD) {
        manager.cancel(PREVIEW_CHANNEL, 1)
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fire - PREVIEW_LEAD, preview)
        } catch (_: SecurityException) {
            // Permission changed during scheduling. The primary reminder has its own fallback.
        }
        return
    }
    manager.createNotificationChannel(
        NotificationChannel(PREVIEW_CHANNEL, plan.previewLabel, NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
        }
    )
    // A stale button must not be retargeted to the next alarm by FLAG_UPDATE_CURRENT.
    val skip = PendingIntent.getBroadcast(
        this, 0, Intent(this, ClassReminderReceiver::class.java).setAction(SKIP)
            .setData("pomegranate://class-alarm/${plan.settings.token}/${next.start}/${next.fire}".toUri())
            .putExtra("token", plan.settings.token).putExtra("start", next.start).putExtra("fire", next.fire),
        PendingIntent.FLAG_IMMUTABLE,
    )
    val time = timeFormat.format(Instant.fromEpochMilliseconds(next.fire).toLocalDateTime(campusZone).time)
    val text = "${next.title} · ${next.body}"
    val notice = Notification.Builder(this, PREVIEW_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle("$time  ${plan.previewLabel}").setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setTimeoutAfter(remaining)
        .setContentIntent(launchTimetable())
        .addAction(Notification.Action.Builder(null, plan.skipLabel, skip).build())
        .build()
    manager.notify(PREVIEW_CHANNEL, 1, notice)
}

class ClassReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == STOP_ALARM) {
            ClassAlarmService.dismiss(context, intent.getLongExtra("fire", 0))
            return
        }
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                lock.withLock {
                    val running = runCatching { KoinPlatform.getKoin().getOrNull<ClassReminders>() }.getOrNull()
                    if (running != null) {
                        app.handleReminder(intent, running)
                        return@withLock
                    }
                    val db = Room.databaseBuilder<AppDatabase>(
                        context = app, name = app.getDatabasePath("pomegranate.db").absolutePath,
                    ).openDatabase()
                    try {
                        app.handleReminder(intent, ClassReminders(db))
                    } finally {
                        db.close()
                    }
                }
            } catch (_: Exception) {
                android.util.Log.w("ClassReminder", "Could not refresh class reminders")
            } finally {
                pending.finish()
            }
        }
    }
}

private suspend fun Context.handleReminder(intent: Intent, reminders: ClassReminders) {
    val plans = reminders.plans(currentLocalDate())
    val plan = plans.first()
    val alert = plan.alerts.firstOrNull {
        intent.getStringExtra("token") == plan.settings.token &&
            it.start == intent.getLongExtra("start", 0) && it.fire == intent.getLongExtra("fire", 0)
    }
    if (intent.action == SKIP && alert != null && plan.useAlarm(exactAllowed())) {
        reminders.skipAlarm(plan, alert, System.currentTimeMillis())
        reconcile(plans.first())
    } else {
        reconcile(plan)
        if (intent.action == FIRE && alert != null) post(plan, alert)
    }
}

private fun Context.launchTimetable(): PendingIntent? {
    val launch = packageManager.getLaunchIntentForPackage(packageName)
        ?.setAction("com.chow.pomegranate.OPEN_TODAY")
        ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP) ?: return null
    return PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
}

@SuppressLint("MissingPermission")
private fun Context.post(plan: ReminderPlan, alert: ClassAlert) {
    val manager = checkNotNull(getSystemService(NotificationManager::class.java))
    if (!manager.areNotificationsEnabled() ||
        manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
    val history = getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
    val key = plan.settings.token
    val now = System.currentTimeMillis()
    if (!alert.due(now) || history.getLong("fire.$key", 0) >= alert.fire) return
    val notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle(alert.title).setContentText(alert.body)
        .setStyle(Notification.BigTextStyle().bigText(alert.body))
        .setCategory(Notification.CATEGORY_REMINDER)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setAutoCancel(true).setOnlyAlertOnce(true).setTimeoutAfter(alert.start - now)
        .apply {
            extras.putString("token", key)
            extras.putLong("start", alert.start)
            launchTimetable()?.let { setContentIntent(it) }
        }.build()
    if (!alert.ring || !plan.useAlarm(exactAllowed()) || !ClassAlarmService.ring(this, plan, alert, notification)) {
        manager.notify(CHANNEL, alert.fire.hashCode(), notification)
    }
    history.edit().putLong("fire.$key", alert.fire).apply()
}
