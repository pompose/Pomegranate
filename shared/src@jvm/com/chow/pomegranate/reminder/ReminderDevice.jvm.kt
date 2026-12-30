package com.chow.pomegranate.reminder

import androidx.compose.runtime.Composable
import com.chow.pomegranate.service.electricity.notifications
import com.chow.pomegranate.service.electricity.rememberMeterAccess
import kotlinx.coroutines.delay

internal actual val supportsClassAlarm = false

@Composable
internal actual fun rememberReminderAccess() = ReminderAccess(
    checkNotNull(rememberMeterAccess(false)),
)

internal actual suspend fun scheduleReminders(plan: ReminderPlan) {
    for (alert in plan.upcoming(System.currentTimeMillis())) {
        while (true) {
            val wait = alert.fire - System.currentTimeMillis()
            if (wait <= 0) break
            delay(minOf(wait, 30_000))
        }
        // A suspended machine may wake well after class has begun.
        if (alert.due(System.currentTimeMillis())) {
            check(notifications.post("class.${alert.fire}", alert.title, alert.body))
        }
    }
}
