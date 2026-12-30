package com.chow.pomegranate.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.system.ErrnoException
import android.system.Os
import com.chow.pomegranate.*
import kotlin.concurrent.thread

private const val REFRESH = "com.chow.pomegranate.vpn.REFRESH"
private const val PAUSE = "com.chow.pomegranate.vpn.PAUSE"
private const val STOP = "com.chow.pomegranate.vpn.STOP"
internal const val VPN_CHANNEL = "campus_vpn"
private const val NOTIFICATION = 1301

// All session transitions happen on Main. Credentials never enter an Intent or saved state.
internal data class VpnLabels(
    val channel: String, val connecting: String, val online: String, val cancel: String, val disconnect: String, val pause: String,
)

private class Attempt(
    val site: VpnSite, val user: ByteArray, val password: ByteArray, var labels: VpnLabels,
    val routes: Set<Ipv4Route>,
) {
    var onLabelsChanged: (() -> Unit)? = null
    var started = false
    var onlineSince = 0L
    var meter = VpnMeter()
    var speed = VpnSpeed()
    private var sampling = false
    private var command: ParcelFileDescriptor? = null
    @Volatile var stopped: VpnStatus? = null

    @Synchronized fun register(fd: Int): Boolean {
        if (stopped != null) return false
        command = ParcelFileDescriptor.fromFd(fd)
        return true
    }

    @Synchronized fun cancel(reason: VpnStatus) {
        stopped = reason
        send('x') // OC_CMD_CANCEL wakes both authentication and the packet loop.
    }

    @Synchronized fun sample() {
        if (command != null && !sampling && stopped == null) {
            sampling = true
            send('s') // OC_CMD_STATS reads the TUN counters on the OpenConnect worker.
        }
    }

    @Synchronized fun sampled() {
        sampling = false
    }

    private fun send(code: Char) {
        command?.let {
            try {
                Os.write(it.fileDescriptor, byteArrayOf(code.code.toByte()), 0, 1)
            } catch (_: ErrnoException) {
                // The worker already closed the other end.
            }
        }
    }

    @Synchronized fun clear() {
        command?.close()
        command = null
        user.fill(0)
        password.fill(0)
    }
}

internal actual fun stopNativeVpn() = CampusVpnService.stop()

internal class CampusVpnService : VpnService() {
    companion object {
        private val main = Handler(Looper.getMainLooper())
        private val current = VpnState.status
        private var active: Attempt? = null

        fun updateLabels(labels: VpnLabels) {
            val request = active ?: return
            if (request.stopped != null || request.labels == labels) return
            request.labels = labels
            request.onLabelsChanged?.invoke()
        }

        fun report(error: VpnStatus) {
            if (active == null) VpnState.transition(error)
        }

        fun connect(
            context: Context, site: VpnSite, account: String, password: String, labels: VpnLabels,
            routes: Set<Ipv4Route>,
        ) {
            if (active != null) return
            val request = Attempt(site, account.trim().encodeToByteArray(), password.encodeToByteArray(), labels, routes)
            if (request.user.size !in 1..256 || request.password.size !in 1..1024 ||
                0.toByte() in request.user || 0.toByte() in request.password
            ) {
                request.clear()
                return report(VpnStatus.Invalid)
            }
            VpnState.activeSite = site
            VpnState.records.configure = { active?.sample() }
            active = request
            VpnState.transition(VpnStatus.Connecting)
            try {
                context.startForegroundService(Intent(context, CampusVpnService::class.java))
                main.postDelayed({
                    if (active === request && current.value == VpnStatus.Connecting) stop(VpnStatus.Timeout)
                }, 35_000)
            } catch (_: Exception) {
                request.clear()
                active = null
                VpnState.activeSite = null
                report(VpnStatus.ServiceError)
            }
        }

        fun stop(reason: VpnStatus = VpnStatus.Idle) {
            val request = active ?: return
            if (request.stopped != null) return
            request.cancel(reason)
            VpnState.transition(VpnStatus.Stopping)
            if (!request.started) {
                request.clear()
                active = null
                VpnState.activeSite = null
                VpnState.transition(reason)
            }
        }
    }

    private var running: Attempt? = null

    private val tick = object : Runnable {
        override fun run() {
            val request = running ?: return
            if (request.stopped != null || current.value != VpnStatus.Online) return
            request.sample()
            main.postDelayed(this, 1000)
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            main.removeCallbacks(tick)
            val request = running ?: return
            if (intent.action == Intent.ACTION_SCREEN_ON && current.value == VpnStatus.Online) {
                request.meter = VpnMeter()
                tick.run()
                updateNotification(request)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun record(request: Attempt, now: Long, up: Long, down: Long) {
        request.sampled()
        if (running !== request || current.value != VpnStatus.Online) return
        val speed = request.meter.sample(now, up, down)
        if (speed.label == request.speed.label) return
        request.speed = speed
        VpnState.traffic.value = speed
        updateNotification(request)
    }

    private fun updateNotification(request: Attempt) {
        if (running !== request || active !== request || request.stopped != null) return
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        try {
            manager.notify(NOTIFICATION, notification(request, current.value == VpnStatus.Online))
        } catch (_: SecurityException) {
            // The user can revoke notification permission while connected.
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            REFRESH -> running?.let { request -> main.postDelayed({ updateNotification(request) }, 500) }
            STOP -> stop()
            PAUSE -> if (current.value == VpnStatus.Online) stop(VpnStatus.Paused)
        }
        if (running != null) return START_NOT_STICKY
        val request = active
        if (request == null || intent?.action != null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        running = request
        try {
            val manager = getSystemService(NotificationManager::class.java)
            fun updateChannel() = manager.createNotificationChannel(
                NotificationChannel(VPN_CHANNEL, request.labels.channel, NotificationManager.IMPORTANCE_LOW)
            )
            updateChannel()
            request.onLabelsChanged = {
                updateChannel()
                updateNotification(request)
            }
            startForeground(NOTIFICATION, notification(request, online = false))
            request.started = true
            thread(name = "CampusVPN") {
                val result = try {
                    ArrayTunnel(
                        this, request.site, request.routes, { request.stopped != null }, request::register,
                        onTraffic = { up, down ->
                            val now = SystemClock.elapsedRealtime()
                            main.post { record(request, now, up, down) }
                        },
                    ) {
                        main.post {
                            if (active === request && request.stopped == null) {
                                request.onlineSince = System.currentTimeMillis()
                                VpnState.traffic.value = request.speed
                                VpnState.transition(VpnStatus.Online)
                                updateNotification(request)
                                if (getSystemService(PowerManager::class.java).isInteractive) tick.run()
                            }
                        }
                    }.run(request.user, request.password)
                } catch (_: Exception) {
                    VpnStatus.InitError
                } catch (_: LinkageError) {
                    VpnStatus.LibraryError
                } finally {
                    request.clear()
                }
                main.post { finish(request, result) }
            }
        } catch (_: Exception) {
            request.clear()
            finish(request, VpnStatus.ServiceError)
        }
        return START_NOT_STICKY
    }

    private fun notification(request: Attempt, online: Boolean): Notification {
        val labels = request.labels
        fun pending(command: String): PendingIntent {
            val intent = Intent(this, CampusVpnService::class.java).setAction(command)
            return PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }
        fun action(command: String, label: String) = Notification.Action.Builder(null, label, pending(command)).build()
        val builder = Notification.Builder(this, VPN_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(request.site.name)
            .setContentText(if (online) request.speed.label else labels.connecting)
            .setSubText(if (online) labels.online else null)
            .setWhen(request.onlineSince)
            .setDeleteIntent(pending(REFRESH))
            .setUsesChronometer(online)
            .setShowWhen(online)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
        if (online) builder.addAction(action(PAUSE, labels.pause))
        builder.addAction(action(STOP, if (online) labels.disconnect else labels.cancel))
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    private fun finish(request: Attempt, result: VpnStatus) {
        request.onLabelsChanged = null
        main.removeCallbacks(tick)
        running = null
        if (active !== request) return
        active = null
        VpnState.activeSite = null
        VpnState.traffic.value = null
        VpnState.transition(request.stopped ?: result)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        main.post { if (running != null && active === running) stop(VpnStatus.Denied) }
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        main.removeCallbacks(tick)
        if (running != null && active === running) stop(VpnStatus.Lost)
        super.onDestroy()
    }
}
