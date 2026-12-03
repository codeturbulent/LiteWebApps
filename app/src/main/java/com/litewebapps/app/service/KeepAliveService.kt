package com.litewebapps.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.litewebapps.app.R
import com.litewebapps.app.data.AppPreferences
import com.litewebapps.app.ui.MainActivity
import com.litewebapps.app.util.ShortcutHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground service holding a partial wake lock and media/microphone foreground types
 * so backgrounded web apps and voice/WebRTC calls stay connected and awake.
 */
class KeepAliveService : Service() {

    private data class ActiveSession(
        val name: String,
        val hasMic: Boolean,
        val hasMedia: Boolean
    )

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        when (intent?.action) {
            ACTION_START -> {
                val appId = intent.getStringExtra(EXTRA_APP_ID)
                val appName = intent.getStringExtra(EXTRA_APP_NAME) ?: "Web App"
                val hasMic = intent.getBooleanExtra(EXTRA_HAS_MIC, false)
                val hasMedia = intent.getBooleanExtra(EXTRA_HAS_MEDIA, false)
                if (!appId.isNullOrBlank()) {
                    activeApps[appId] = ActiveSession(appName, hasMic, hasMedia)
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
        val notification = buildNotification()
        val fgsType = computeForegroundServiceType()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (_: SecurityException) {
            val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            runCatching {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fallbackType)
            }
        }
    }

    private fun computeForegroundServiceType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        val sessions = activeApps.values
        val anyMedia = sessions.any { it.hasMedia }
        val anyMic = sessions.any { it.hasMic }
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var type = 0
        if (anyMedia) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && anyMic && hasMicPerm) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        return type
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
        val sessions = activeApps.values.toList()
        val anyCallOrMedia = sessions.any { it.hasMic || it.hasMedia }
        val contentText = when {
            sessions.isEmpty() -> "Keeping web app active in background"
            sessions.size == 1 && sessions.first().hasMic ->
                "${sessions.first().name} voice call active in background"
            sessions.size == 1 -> "${sessions.first().name} is running in background"
            anyCallOrMedia ->
                "${sessions.size} apps active (call/media): ${sessions.joinToString(", ") { it.name }}"
            else -> "${sessions.size} web apps active: ${sessions.joinToString(", ") { it.name }}"
        }

        val openIntent = if (activeApps.size == 1) {
            val onlyId = activeApps.keys.first()
            val separate = AppPreferences(this).separateWindows
            Intent(this, com.litewebapps.app.ui.WebAppActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = android.net.Uri.parse("${ShortcutHelper.SCHEME}://${ShortcutHelper.HOST_APP}/$onlyId")
                putExtra(ShortcutHelper.EXTRA_APP_ID, onlyId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (separate) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                }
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
                description = "Keeps selected enclosed web apps and voice calls active in background"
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
        private const val EXTRA_HAS_MIC = "extra_has_mic"
        private const val EXTRA_HAS_MEDIA = "extra_has_media"

        private val activeApps = ConcurrentHashMap<String, ActiveSession>()

        fun start(
            context: Context,
            appId: String,
            appName: String,
            hasMic: Boolean = false,
            hasMedia: Boolean = false
        ) {
            val existing = activeApps[appId]
            if (existing != null &&
                existing.name == appName &&
                existing.hasMic == hasMic &&
                existing.hasMedia == hasMedia
            ) {
                return
            }
            val intent = Intent(context, KeepAliveService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_APP_NAME, appName)
                putExtra(EXTRA_HAS_MIC, hasMic)
                putExtra(EXTRA_HAS_MEDIA, hasMedia)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context, appId: String) {
            if (!activeApps.containsKey(appId)) return
            val intent = Intent(context, KeepAliveService::class.java).apply {
                action = ACTION_STOP_APP
                putExtra(EXTRA_APP_ID, appId)
            }
            runCatching { context.startService(intent) }
        }

        fun isActive(appId: String): Boolean = activeApps.containsKey(appId)
    }
}
