package com.example.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Foreground service keeping offline 2K/4K video rendering alive when the user
 * switches apps or turns the screen off. Displays live progress, ETA, and a Cancel action.
 */
class VideoExportForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationManager: NotificationManager? = null
    private var isForegroundActive = false

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Rendering video..."
                val stage = intent.getStringExtra(EXTRA_STAGE) ?: "Preparing offline pipeline"
                val progress = intent.getIntExtra(EXTRA_PROGRESS, 0).coerceIn(0, 100)
                acquireWakeLockIfNeeded()
                val notif = buildProgressNotification(title, stage, progress)
                startForegroundSafely(notif)
            }

            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Rendering video..."
                val stage = intent.getStringExtra(EXTRA_STAGE) ?: "Processing frames"
                val progress = intent.getIntExtra(EXTRA_PROGRESS, 0).coerceIn(0, 100)
                val notif = buildProgressNotification(title, stage, progress)
                if (!isForegroundActive) {
                    startForegroundSafely(notif)
                } else {
                    runCatching { notificationManager?.notify(PROGRESS_NOTIFICATION_ID, notif) }
                }
            }

            ACTION_COMPLETE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Video Export Complete"
                val message = intent.getStringExtra(EXTRA_STAGE) ?: "Saved to project history."
                releaseWakeLock()
                stopForegroundSafely(removeNotification = true)
                postResultNotification(title = title, message = message, isError = false)
                stopSelf()
            }

            ACTION_ERROR -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Video Export Stopped"
                val message = intent.getStringExtra(EXTRA_STAGE) ?: "Check app for details."
                releaseWakeLock()
                stopForegroundSafely(removeNotification = true)
                postResultNotification(title = title, message = message, isError = true)
                stopSelf()
            }

            ACTION_CANCEL_FROM_NOTIFICATION -> {
                cancelHandler?.invoke()
                releaseWakeLock()
                stopForegroundSafely(removeNotification = true)
                stopSelf()
            }

            ACTION_STOP -> {
                releaseWakeLock()
                stopForegroundSafely(removeNotification = true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        isForegroundActive = false
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelHandler?.invoke()
        releaseWakeLock()
        stopForegroundSafely(removeNotification = true)
        stopSelf(startId)
    }

    private fun startForegroundSafely(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                startForeground(
                    PROGRESS_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                )
            } else {
                startForeground(PROGRESS_NOTIFICATION_ID, notification)
            }
            isForegroundActive = true
        }.onFailure {
            isForegroundActive = false
        }
    }

    private fun stopForegroundSafely(removeNotification: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(
                    if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH
                )
            } else {
                @Suppress("DEPRECATION")
                stopForeground(removeNotification)
            }
        }
        isForegroundActive = false
    }

    private fun acquireWakeLockIfNeeded() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UltraEnhance::BackgroundRender")
            wl.setReferenceCounted(false)
            wl.acquire(WAKE_LOCK_TIMEOUT_MS)
            wakeLock = wl
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = notificationManager ?: return

        val progressChannel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            "Background Video Rendering",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows live 2K/4K rendering progress while running in the background."
            setShowBadge(false)
        }

        val resultChannel = NotificationChannel(
            RESULT_CHANNEL_ID,
            "Export Results",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when background video rendering finishes or fails."
        }

        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(resultChannel)
    }

    private fun buildContentPendingIntent(): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(this, 1001, openIntent, flags)
    }

    private fun buildCancelPendingIntent(): PendingIntent {
        val cancelIntent = Intent(this, VideoExportForegroundService::class.java).apply {
            action = ACTION_CANCEL_FROM_NOTIFICATION
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, 1002, cancelIntent, flags)
    }

    private fun buildProgressNotification(
        title: String,
        stage: String,
        progress: Int
    ): Notification {
        val iconRes = R.mipmap.ic_launcher
        return NotificationCompat.Builder(this, PROGRESS_CHANNEL_ID)
            .setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(stage)
            .setSubText("$progress%")
            .setProgress(100, progress, progress <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(buildContentPendingIntent())
            .addAction(0, "Cancel", buildCancelPendingIntent())
            .build()
    }

    private fun postResultNotification(
        title: String,
        message: String,
        isError: Boolean
    ) {
        runCatching {
            val iconRes = R.mipmap.ic_launcher
            val notif = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
                .setSmallIcon(iconRes)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .setPriority(
                    if (isError) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_DEFAULT
                )
                .setContentIntent(buildContentPendingIntent())
                .build()
            notificationManager?.notify(RESULT_NOTIFICATION_ID, notif)
        }
    }

    companion object {
        const val PROGRESS_CHANNEL_ID = "video_export_progress_channel"
        const val RESULT_CHANNEL_ID = "video_export_result_channel"
        private const val PROGRESS_NOTIFICATION_ID = 4101
        private const val RESULT_NOTIFICATION_ID = 4102
        private const val WAKE_LOCK_TIMEOUT_MS = 60L * 60L * 1000L

        const val ACTION_START = "com.example.action.EXPORT_START"
        const val ACTION_UPDATE = "com.example.action.EXPORT_UPDATE"
        const val ACTION_COMPLETE = "com.example.action.EXPORT_COMPLETE"
        const val ACTION_ERROR = "com.example.action.EXPORT_ERROR"
        const val ACTION_STOP = "com.example.action.EXPORT_STOP"
        const val ACTION_CANCEL_FROM_NOTIFICATION = "com.example.action.EXPORT_CANCEL_NOTIF"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_STAGE = "extra_stage"
        const val EXTRA_PROGRESS = "extra_progress"

        @Volatile
        private var cancelHandler: (() -> Unit)? = null

        fun setCancelHandler(handler: (() -> Unit)?) {
            cancelHandler = handler
        }

        fun start(context: Context, title: String, stage: String) {
            val intent = Intent(context, VideoExportForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STAGE, stage)
                putExtra(EXTRA_PROGRESS, 0)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun updateProgress(context: Context, title: String, stage: String, progress: Int) {
            val intent = Intent(context, VideoExportForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STAGE, stage)
                putExtra(EXTRA_PROGRESS, progress.coerceIn(0, 100))
            }
            runCatching {
                context.startService(intent)
            }
        }

        fun complete(context: Context, title: String, message: String) {
            val intent = Intent(context, VideoExportForegroundService::class.java).apply {
                action = ACTION_COMPLETE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STAGE, message)
            }
            runCatching {
                context.startService(intent)
            }
        }

        fun error(context: Context, title: String, message: String) {
            val intent = Intent(context, VideoExportForegroundService::class.java).apply {
                action = ACTION_ERROR
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STAGE, message)
            }
            runCatching {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, VideoExportForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.startService(intent)
            }
        }
    }
}
