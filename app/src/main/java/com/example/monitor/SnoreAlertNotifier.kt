package com.example.monitor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.AlertActivity
import com.example.MainActivity
import com.example.R

/**
 * Handles Android notification channels, foreground service notifications,
 * and snore alerts (looping app-volume alert sound + looping vibration +
 * overwriting high-priority Android status bar notification + full-screen Alert Screen).
 */
class SnoreAlertNotifier(private val context: Context) {

    companion object {
        private const val TAG = "SnoreAlertNotifier"
        const val CHANNEL_MONITORING_ID = "snorewatch_monitoring_channel"
        const val CHANNEL_ALERTS_ID = "snorewatch_alerts_channel"
        const val FOREGROUND_NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_ID = 2001
    }

    fun ensureChannelsCreated() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val monitoringChannel = NotificationChannel(
            CHANNEL_MONITORING_ID,
            context.getString(R.string.notification_service_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notification_service_channel_desc)
            setShowBadge(false)
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS_ID,
            context.getString(R.string.notification_alert_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notification_alert_channel_desc)
            // Looping sound and vibration are managed by SnoreAlertController so app-only volume
            // and Stop Alert dismissal work reliably across all Android versions.
            setSound(null, null)
            enableVibration(false)
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(monitoringChannel)
        manager.createNotificationChannel(alertChannel)
    }

    fun buildMonitoringNotification(statusDetail: String? = null): Notification {
        ensureChannelsCreated()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, SnoreMonitorService::class.java).apply {
            action = SnoreMonitorService.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = statusDetail ?: context.getString(R.string.notification_service_text)

        return NotificationCompat.Builder(context, CHANNEL_MONITORING_ID)
            .setSmallIcon(R.drawable.ic_stat_snorewatch)
            .setContentTitle(context.getString(R.string.notification_service_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                context.getString(R.string.stop_monitoring),
                stopPendingIntent,
            )
            .build()
    }

    fun triggerSnoreAlert(
        consecutiveSnores: Int,
        windowSeconds: Int,
        alertVolumePercent: Int = SnoreMonitorDefaults.DEFAULT_ALERT_VOLUME_PERCENT,
    ) {
        ensureChannelsCreated()
        SnoreAlertController.startLoopingAlert(context, alertVolumePercent)
        postStatusBarAlertNotification(consecutiveSnores, windowSeconds)
        launchAlertScreen()
    }

    fun stopActiveAlert(notifyDismissed: Boolean = false) {
        SnoreAlertController.stopAlert(context, notifyDismissed = notifyDismissed)
    }

    private fun buildAlertActivityIntent(): Intent {
        return Intent(context, AlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
    }

    private fun launchAlertScreen() {
        try {
            context.startActivity(buildAlertActivityIntent())
        } catch (e: Exception) {
            // When backgrounded on Android 10+, the notification's fullScreenIntent handles launch.
            Log.w(TAG, "Direct AlertActivity launch deferred to fullScreenIntent", e)
        }
    }

    private fun postStatusBarAlertNotification(consecutiveSnores: Int, windowSeconds: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "POST_NOTIFICATIONS not granted; skipping status bar notification")
                return
            }
        }

        val alertIntent = buildAlertActivityIntent()
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            ALERT_NOTIFICATION_ID,
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val soundWord = if (consecutiveSnores == 1) {
            "snore/breathing sound"
        } else {
            "consecutive snore/breathing sounds"
        }
        val body = "$consecutiveSnores $soundWord detected within ${windowSeconds}s. Tap Stop Alert to silence."

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS_ID)
            .setSmallIcon(R.drawable.ic_stat_snorewatch)
            .setContentTitle(context.getString(R.string.notification_alert_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .build()

        try {
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(ALERT_NOTIFICATION_ID)
            manager.notify(ALERT_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to post alert notification due to missing permission", e)
        }
    }
}
