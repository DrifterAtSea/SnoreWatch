package com.example.monitor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Handles Android notification channels, foreground service notifications,
 * and snore alerts (audible alert sound + vibration + Android status bar notification).
 */
class SnoreAlertNotifier(private val context: Context) {

    companion object {
        private const val TAG = "SnoreAlertNotifier"
        const val CHANNEL_MONITORING_ID = "snorewatch_monitoring_channel"
        const val CHANNEL_ALERTS_ID = "snorewatch_alerts_channel"
        const val FOREGROUND_NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_ID = 2001
    }

    private var activeRingtone: Ringtone? = null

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
            // Sound and vibration are played directly in triggerSnoreAlert() to avoid duplicates
            // and ensure immediate audible/haptic feedback across device configurations.
            setSound(null, null)
            enableVibration(false)
            enableLights(true)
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

    fun triggerSnoreAlert(consecutiveSnores: Int, windowSeconds: Int) {
        ensureChannelsCreated()
        playAlertSound()
        vibratePhone()
        postStatusBarAlertNotification(consecutiveSnores, windowSeconds)
    }

    fun stopActiveSound() {
        try {
            activeRingtone?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop active ringtone", e)
        } finally {
            activeRingtone = null
        }
    }

    private fun playAlertSound() {
        try {
            activeRingtone?.stop()
            val alertUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

            val ringtone = alertUri?.let { RingtoneManager.getRingtone(context, it) }
            if (ringtone != null) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                ringtone.play()
                activeRingtone = ringtone
                return
            }
        } catch (e: Exception) {
            Log.w(TAG, "Ringtone playback failed, falling back to ToneGenerator", e)
        }

        // Reliable fallback tone if no default system ringtone is configured
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 95)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 650)
        } catch (e: Exception) {
            Log.w(TAG, "Fallback ToneGenerator failed", e)
        }
    }

    private fun vibratePhone() {
        val pattern = longArrayOf(0L, 350L, 160L, 450L)
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, -1)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibration failed", e)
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

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            ALERT_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val soundWord = if (consecutiveSnores == 1) {
            "snore/breathing sound"
        } else {
            "consecutive snore/breathing sounds"
        }
        val body = "$consecutiveSnores $soundWord detected within ${windowSeconds}s. Pausing detection for 10s."

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS_ID)
            .setSmallIcon(R.drawable.ic_stat_snorewatch)
            .setContentTitle(context.getString(R.string.notification_alert_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(pendingIntent)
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
