package com.z1makoff.sport.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.z1makoff.sport.MainActivity
import com.z1makoff.sport.R
import com.z1makoff.sport.rest.RestTimer
import com.z1makoff.sport.core.formatTime

/**
 * Keeps the app alive while a workout stopwatch or rest countdown runs with the screen off
 * or another app open, and mirrors the timer in the notification shade.
 */
class TimerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_COUNTDOWN -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Отдых"
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: "Обратный отсчёт"
                val endAtMs = intent.getLongExtra(EXTRA_END_AT, System.currentTimeMillis())
                val notification = buildCountdown(title, subtitle, endAtMs)
                val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)
                val elapsed = intent?.getLongExtra(EXTRA_ELAPSED, 0L) ?: 0L
                val running = intent?.getBooleanExtra(EXTRA_RUNNING, true) ?: true
                val notification = build(title, elapsed, running)
                val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
                return START_NOT_STICKY
            }
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun ensureTimerChannel(): NotificationManager {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel_timer), NotificationManager.IMPORTANCE_LOW)
            )
        }
        return nm
    }

    private fun build(title: String, elapsedMs: Long, running: Boolean): Notification {
        ensureTimerChannel()
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(title)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            // Android 12+ may otherwise hold the notification back for up to 10 seconds.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (running) {
            b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - elapsedMs)
                .setContentText(getString(R.string.notif_running))
        } else {
            b.setUsesChronometer(false).setShowWhen(false)
                .setContentText(getString(R.string.notif_paused, formatTime(elapsedMs)))
        }
        return b.build()
    }

    private fun buildCountdown(title: String, subtitle: String, endAtMs: Long): Notification {
        ensureTimerChannel()
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setShowWhen(true)
            .setWhen(endAtMs)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL = "timer"
        private const val CHANNEL_ALERT = "rest_done"
        private const val NOTIFICATION_ID = 1
        private const val ALERT_NOTIFICATION_ID = 2
        private const val ACTION_STOP = "stop"
        private const val ACTION_COUNTDOWN = "countdown"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_ELAPSED = "elapsed"
        private const val EXTRA_RUNNING = "running"
        private const val EXTRA_END_AT = "end_at"

        fun show(context: Context, title: String, elapsedMs: Long, running: Boolean) {
            // The stopwatch takes ownership of this service and its single notification.
            RestTimer.stop(context)
            val i = Intent(context, TimerService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ELAPSED, elapsedMs)
                .putExtra(EXTRA_RUNNING, running)
            runCatching { ContextCompat.startForegroundService(context, i) }
        }

        fun showCountdown(context: Context, title: String, subtitle: String, endAtMs: Long) {
            val i = Intent(context, TimerService::class.java)
                .setAction(ACTION_COUNTDOWN)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_SUBTITLE, subtitle)
                .putExtra(EXTRA_END_AT, endAtMs)
            runCatching { ContextCompat.startForegroundService(context, i) }
        }

        fun alertRestDone(context: Context, title: String, subtitle: String) {
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL_ALERT) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ALERT, "Окончание отдыха", NotificationManager.IMPORTANCE_HIGH).apply {
                            enableVibration(true)
                        }
                    )
                }
                val open = PendingIntent.getActivity(
                    context, 1,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val notif = NotificationCompat.Builder(context, CHANNEL_ALERT)
                    .setSmallIcon(R.drawable.ic_timer)
                    .setContentTitle(title)
                    .setContentText(subtitle)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .build()
                nm.notify(ALERT_NOTIFICATION_ID, notif)
            }
        }

        fun clearRestAlert(context: Context) {
            runCatching {
                context.getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, TimerService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}
