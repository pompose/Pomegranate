package com.chow.pomegranate.service.electricity

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.room3.Room
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.openDatabase
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.MeterCalendarRepository
import com.chow.pomegranate.session.AndroidSecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

private const val CHANNEL = "dorm_electricity"
private const val JOB = 202612
private const val LAN = "android.permission.ACCESS_LOCAL_NETWORK"

internal actual fun meterDevice(): MeterDevice = AndroidMeter(KoinPlatform.getKoin().get<Context>().applicationContext)

private enum class NotificationAccess { Allowed, AppBlocked, ChannelBlocked }

private fun Context.needsNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

private fun Context.notificationAccess(channel: String = CHANNEL): NotificationAccess {
    if (needsNotificationPermission()) return NotificationAccess.AppBlocked
    val manager = checkNotNull(getSystemService(NotificationManager::class.java))
    if (!manager.areNotificationsEnabled()) return NotificationAccess.AppBlocked
    if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) {
        return NotificationAccess.ChannelBlocked
    }
    return NotificationAccess.Allowed
}

private fun Context.openNotifications(channel: String) {
    val intent = if (notificationAccess(channel) == NotificationAccess.ChannelBlocked) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, channel)
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    }.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
    runCatching { startActivity(intent) }
        .recoverCatching { startActivity(fallback) }
        .onFailure { android.util.Log.w("MeterDevice", "Notification settings unavailable") }
}

@Composable
internal actual fun rememberMeterAccess(demo: Boolean): MeterAccess? = rememberNotificationAccess(CHANNEL)

@Composable
internal fun rememberNotificationAccess(channel: String): MeterAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val history = remember(context) { context.getSharedPreferences("notification_requests", Context.MODE_PRIVATE) }
    fun canAskAgain() = activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
    var access by remember(context) { mutableStateOf(context.notificationAccess(channel)) }
    var check by remember(context) { mutableIntStateOf(0) }
    LifecycleResumeEffect(context) {
        access = context.notificationAccess(channel)
        check++
        onPauseOrDispose {}
    }
    var pendingNotification by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var pendingNetwork by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        access = context.notificationAccess(channel)
        history.edit().putBoolean("requested", true).apply()
        val result = pendingNotification
        pendingNotification = null
        result?.invoke(access == NotificationAccess.Allowed)
    }
    val network = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val result = pendingNetwork
        pendingNetwork = null
        result?.invoke(granted)
    }
    return MeterAccess(
        notificationsEnabled = access == NotificationAccess.Allowed,
        notificationCheck = check,
        channelBlocked = access == NotificationAccess.ChannelBlocked,
        notificationSettingsRequired = {
            // Rationale is false both before the first request and after permanent denial.
            !context.needsNotificationPermission() || (!canAskAgain() && history.getBoolean("requested", false))
        },
        shouldExplainNotifications = {
            context.needsNotificationPermission() && canAskAgain()
        },
        openNotificationSettings = { context.openNotifications(channel) },
        requestNotifications = { result ->
            access = context.notificationAccess(channel)
            if (context.needsNotificationPermission()) {
                pendingNotification = result
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                result(access == NotificationAccess.Allowed)
            }
        },
        requestNetwork = { result ->
            if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(LAN) != PackageManager.PERMISSION_GRANTED) {
                pendingNetwork = result
                network.launch(LAN)
            } else {
                result(true)
            }
        },
    )
}

private class AndroidMeter(private val context: Context, private val runningJob: Int? = null) : MeterDevice {
    override suspend fun isSystemDark(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    override fun schedule(delayMillis: Long?) {
        val scheduler = checkNotNull(context.getSystemService(JobScheduler::class.java))
        if (delayMillis == null) {
            scheduler.cancel(JOB)
            scheduler.cancel(JOB + 1)
            return
        }
        // 交替使用两个任务编号，避免安排下一次刷新时取消正在执行的任务。
        val id = if (runningJob == JOB) JOB + 1 else JOB
        val job = JobInfo.Builder(id, ComponentName(context, MeterJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(delayMillis)
            .setPersisted(true)
            .build()
        check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
        if (runningJob == null) scheduler.cancel(JOB + 1)
    }

    override fun connect(host: String, port: Int) = tlsMailConnection(host, port)

    override suspend fun notify(id: String, title: String, message: String): Boolean {
        val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "宿舍用电", NotificationManager.IMPORTANCE_DEFAULT))
        if (context.notificationAccess() != NotificationAccess.Allowed) return false
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .build()
        manager.notify(CHANNEL, id.hashCode(), notification)
        return true
    }
}

class MeterJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val context = applicationContext
        work = CoroutineScope(Dispatchers.IO).launch {
            val database = Room.databaseBuilder<AppDatabase>(
                context = context,
                name = context.getDatabasePath("pomegranate.db").absolutePath,
            ).openDatabase()
            try {
                val device = AndroidMeter(context, params.jobId)
                MeterAlerts(
                    AppPreferenceRepository(database), AndroidSecureStore(context), device, MeterCalendarRepository(database),
                ).refresh(background = true)
            } finally {
                database.close()
            }
        }.apply {
            val _ = invokeOnCompletion { if (!isCancelled) jobFinished(params, it != null) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }
}
