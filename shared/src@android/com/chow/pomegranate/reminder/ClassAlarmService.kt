package com.chow.pomegranate.reminder

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicReference

/** Only an explicitly enabled, exact class alarm can start this non-exported service. */
internal class ClassAlarmService : Service() {
    private data class Request(
        val token: String, val alert: ClassAlert, val notification: Notification, val stopLabel: String,
    )

    companion object {
        // Keep course details in-process. A killed process must never replay a stale alarm.
        private val current = AtomicReference<Request?>()

        fun ring(context: Context, plan: ReminderPlan, alert: ClassAlert, notification: Notification): Boolean {
            val request = Request(plan.settings.token, alert, notification, plan.stopLabel)
            current.set(request)
            return try {
                context.startForegroundService(Intent(context, ClassAlarmService::class.java))
                true
            } catch (_: RuntimeException) {
                current.compareAndSet(request, null)
                false
            }
        }

        fun cancelObsolete(context: Context, plan: ReminderPlan, exact: Boolean) {
            val request = current.get() ?: return
            if (!plan.useAlarm(exact) || request.token != plan.settings.token || request.alert !in plan.alerts) {
                dismiss(context, request.alert.fire)
            }
        }

        fun dismiss(context: Context, fire: Long) {
            val request = current.get() ?: return
            if (request.alert.fire == fire && current.compareAndSet(request, null)) {
                context.stopService(Intent(context, ClassAlarmService::class.java))
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { checkNotNull(getSystemService(AudioManager::class.java)) }
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS) stopSelf()
        }.build()
    private var ringtone: Ringtone? = null
    private var playing: Request? = null

    override fun onBind(intent: Intent?) = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = current.get()
        val now = System.currentTimeMillis()
        if (request == null || !request.alert.due(now)) {
            current.compareAndSet(request, null)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (playing === request) return START_NOT_STICKY
        stopSound()
        playing = request
        val id = request.alert.fire.hashCode() or 1
        val stop = PendingIntent.getBroadcast(
            this, id, Intent(this, ClassReminderReceiver::class.java).setAction(STOP_ALARM)
                .putExtra("fire", request.alert.fire),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // recoverBuilder mutates the supplied notification. Preserve the ordinary reminder for timeout.
        val notification = Notification.Builder.recoverBuilder(this, request.notification.clone())
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true).setAutoCancel(false).setDeleteIntent(stop)
            // The alarm stream supplies the sound, so avoid playing a second notification tone.
            .setGroup("class_alarm").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            .addAction(Notification.Action.Builder(null, request.stopLabel, stop).build())
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }.build()
        try {
            startForeground(id, notification)
            // The audio service may still see a background UID during the foreground transition.
            handler.postDelayed({
                if (current.get() !== request) return@postDelayed
                try {
                    check(audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    val sound = checkNotNull(RingtoneManager.getRingtone(this, uri))
                    ringtone = sound
                    sound.audioAttributes = attributes
                    sound.isLooping = true
                    sound.play()
                } catch (_: RuntimeException) {
                    finishAlarm(request, id, startId)
                }
            }, 500)
            handler.postDelayed({
                finishAlarm(request, id, startId)
            }, minOf(30_000L, request.alert.start - now))
        } catch (_: RuntimeException) {
            stopSound()
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (current.compareAndSet(request, null)) {
                getSystemService(NotificationManager::class.java)?.notify(id, request.notification)
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun finishAlarm(request: Request, id: Int, startId: Int) {
        if (!current.compareAndSet(request, null)) return
        stopSound()
        stopForeground(STOP_FOREGROUND_DETACH)
        val remaining = request.alert.start - System.currentTimeMillis()
        val manager = getSystemService(NotificationManager::class.java)
        if (remaining > 0) {
            val notice = Notification.Builder.recoverBuilder(this, request.notification).setTimeoutAfter(remaining).build()
            manager?.notify(id, notice)
        } else manager?.cancel(id)
        stopSelf(startId)
    }

    private fun stopSound() {
        handler.removeCallbacksAndMessages(null)
        ringtone?.stop()
        ringtone = null
        if (playing != null) {
            audio.abandonAudioFocusRequest(focus)
            playing = null
        }
    }

    override fun onDestroy() {
        current.compareAndSet(playing, null)
        stopSound()
        super.onDestroy()
    }
}
