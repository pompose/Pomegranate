package com.chow.pomegranate.reminder

import androidx.compose.runtime.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.service.electricity.MeterAccess
import com.chow.pomegranate.service.electricity.PermissionRequest
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import org.koin.compose.koinInject

internal data class ReminderAccess(
    val permission: MeterAccess,
    val exactSettings: (() -> Unit)? = null,
    val requestAlarm: PermissionRequest? = null,
    val alarmSettings: (() -> Unit)? = null,
)

@Composable
internal expect fun rememberReminderAccess(): ReminderAccess

internal expect val supportsClassAlarm: Boolean

internal expect suspend fun scheduleReminders(plan: ReminderPlan)

@Composable
internal fun ScheduleClassReminders() {
    val repository = koinInject<ClassReminders>()
    val demo = koinInject<DemoModeRepository>()
    var resume by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(repository) {
        resume++
        onPauseOrDispose {}
    }
    LaunchedEffect(repository, demo, resume) {
        flow {
            while (true) {
                emit(currentLocalDate())
                delay(60_000)
            }
        }.distinctUntilChanged().collectLatest { date ->
            repository.plans(date, demo).retryWhen { _, _ ->
                repository.current.value = null
                repository.failed.value = true
                runSuspendCatching { scheduleReminders(ReminderPlan()) }
                delay(30_000)
                true
            }.collectLatest { plan ->
                repository.current.value = plan
                repository.failed.value = false
                while (runSuspendCatching { scheduleReminders(plan) }.isFailure) {
                    repository.failed.value = true
                    delay(30_000)
                    repository.failed.value = false
                }
            }
        }
    }
}
