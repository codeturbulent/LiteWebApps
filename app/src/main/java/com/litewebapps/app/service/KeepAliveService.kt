package com.litewebapps.app.service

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
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.litewebapps.app.R
import com.litewebapps.app.ui.MainActivity
import com.litewebapps.app.util.ShortcutHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground service holding a partial wake lock and ongoing notification so backgrounded
 * web apps stay connected and awake when switching apps or locking the screen.
 */
class KeepAliveService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        when (intent?.action) {
            ACTION_START -> {
                val appId = intent.getStringExtra(EXTRA_APP_ID)
                val appName = intent.getStringExtra(EXTRA_APP_NAME) ?: "Web App"
                if (!appId.isNullOrBlank()) {
                    activeApps[appId] = appName
                }
                acquireWakeLockIfNeeded()
                promoteForeground()
            }
            ACTION_STOP_APP -> {
                val appId = intent.getStringExtra(EXTRA_APP_ID)
                if (!appId.isNullOrBlank()) {
                    activeApps.remove(appId)
                }
                if (activeApps.isEmpty()) {
                    stopAllAndShutdown()
                } else {
                    promoteForeground()
                }
            }
            ACTION_STOP_ALL -> stopAllAndShutdown()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        activeApps.clear()
        super.onDestroy()
    }

    private fun promoteForeground() {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), fgsType)
    }

    private fun stopAllAndShutdown() {
        activeApps.clear()
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLockIfNeeded() {
        val current = wakeLock
        if (current != null && current.isHeld) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LiteWebApps::KeepAlive").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // Safety 12h cap; released earlier on app close
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }

    private fun buildNotification(): Notification {
        val names = activeApps.values.toList()
        val contentText = when {
            names.isEmpty() -> "Keeping web app active in background"
            names.size == 1 -> "${names.first()} is running in background"
            else -> "${names.size} web apps active: ${names.joinToString(", ")}"
        }

        val openIntent = if (activeApps.size == 1) {
            val onlyId = activeApps.keys.first()
            Intent(this, com.litewebapps.app.ui.WebAppActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = android.net.Uri.parse("${ShortcutHelper.SCHEME}://${ShortcutHelper.HOST_APP}/$onlyId")
                putExtra(ShortcutHelper.EXTRA_APP_ID, onlyId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        } else {
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
        }
        val openPending = PendingIntent.getActivity(
            this,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, KeepAliveService::class.java).apply { action = ACTION_STOP_ALL }
        val stopPending = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("LiteWebApps Keep-Alive Active")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background Keep-Alive",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps selected enclosed web apps awake when switching apps"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "litewebapps_keep_alive"
        const val WEB_NOTIFY_CHANNEL_ID = "litewebapps_web_alerts"
        private const val NOTIFICATION_ID = 4001

        private const val ACTION_START = "com.litewebapps.app.action.KEEP_ALIVE_START"
        private const val ACTION_STOP_APP = "com.litewebapps.app.action.KEEP_ALIVE_STOP_APP"
        private const val ACTION_STOP_ALL = "com.litewebapps.app.action.KEEP_ALIVE_STOP_ALL"
        private const val EXTRA_APP_ID = "extra_app_id"
        private const val EXTRA_APP_NAME = "extra_app_name"

        private val activeApps = ConcurrentHashMap<String, String>()

        fun start(context: Context, appId: String, appName: String) {
            val intent = Intent(context, KeepAliveService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_APP_NAME, appName)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context, appId: String) {
            if (!activeApps.containsKey(appId)) return
            val intent = Intent(context, KeepAliveService::class.java).apply {
                action = ACTION_STOP_APP
                putExtra(EXTRA_APP_ID, appId)
            }
            context.startService(intent)
        }

        fun isActive(appId: String): Boolean = activeApps.containsKey(appId)
    }
}
