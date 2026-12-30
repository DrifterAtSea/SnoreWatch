package com.example.monitor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

/**
 * Process-scoped controller managing the active looping alert sound, looping vibration,
 * screen-wakeup wake lock, and active Alert Screen state.
 *
 * To make the 1..100 Alert Volume slider independent of Android's global Alarm stream level
 * (so 100 plays at the true maximum loudness the device can produce even if the system Alarm
 * slider is lowered), this controller snapshots the user's global STREAM_ALARM volume right
 * before playback, temporarily raises STREAM_ALARM to its hardware maximum (silently, with
 * no system UI), scales output purely via MediaPlayer/ToneGenerator gain, and immediately
 * restores the user's exact original global STREAM_ALARM volume when Stop Alert is pressed.
 */
object SnoreAlertController {
    private const val TAG = "SnoreAlertController"
    private const val SCREEN_WAKE_LOCK_TAG = "SnoreWatch::AlertScreenWakeLock"
    private const val FALLBACK_TONE_INTERVAL_MS = 950L

    private val lock = Any()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val _isAlertActive = MutableStateFlow(false)
    val isAlertActive: StateFlow<Boolean> = _isAlertActive.asStateFlow()

    @Volatile
    var wasScreenOffWhenTriggered: Boolean = false
        private set

    @Volatile
    var onAlertDismissed: (() -> Unit)? = null

    private var mediaPlayer: MediaPlayer? = null
    private var fallbackToneGenerator: ToneGenerator? = null
    private var fallbackToneRunnable: Runnable? = null
    private var activeVibrator: Vibrator? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var savedAlarmStreamVolume: Int? = null
    private var audioManagerRef: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    /**
     * Converts the 1..100 user slider scale into a smooth perceptual MediaPlayer gain in [0.01f, 1.0f]
     * applied over full-range STREAM_ALARM headroom while the alert is playing.
     */
    fun volumePercentToPlayerGain(volumePercent: Int): Float {
        val clamped = volumePercent.coerceIn(
            SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT,
            SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT,
        )
        if (clamped <= SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT) return 0.01f
        if (clamped >= SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT) return 1.0f
        val normalized = clamped / 100.0
        return normalized.pow(1.6).toFloat().coerceIn(0.01f, 1.0f)
    }

    fun startLoopingAlert(context: Context, alertVolumePercent: Int) {
        val appContext = context.applicationContext
        val clampedVolume = alertVolumePercent.coerceIn(
            SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT,
            SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT,
        )

        synchronized(lock) {
            // Capture whether the display was asleep BEFORE waking it up
            val powerManager = appContext.getSystemService(PowerManager::class.java)
            if (!_isAlertActive.value) {
                wasScreenOffWhenTriggered = powerManager?.isInteractive == false
            }

            stopAudioAndVibrationLocked()
            prepareFullRangeAlarmStreamLocked(appContext)
            acquireScreenWakeLockLocked(appContext)
            _isAlertActive.value = true
            startLoopingSoundLocked(appContext, clampedVolume)
            startLoopingVibrationLocked(appContext)
        }
    }

    fun updateLiveVolumeIfPlaying(alertVolumePercent: Int) {
        val clamped = alertVolumePercent.coerceIn(
            SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT,
            SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT,
        )
        val gain = volumePercentToPlayerGain(clamped)
        synchronized(lock) {
            try {
                mediaPlayer?.setVolume(gain, gain)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to update live alert MediaPlayer volume", e)
            }
        }
    }

    fun stopAlert(context: Context? = null, notifyDismissed: Boolean = true) {
        val wasActive: Boolean
        val appContext = context?.applicationContext
        synchronized(lock) {
            wasActive = _isAlertActive.value
            stopAudioAndVibrationLocked(appContext)
            restoreAlarmStreamVolumeLocked(appContext)
            releaseScreenWakeLockLocked()
            _isAlertActive.value = false
        }
        if (appContext != null) {
            runCatching {
                NotificationManagerCompat.from(appContext)
                    .cancel(SnoreAlertNotifier.ALERT_NOTIFICATION_ID)
            }
        }
        if (wasActive && notifyDismissed) {
            onAlertDismissed?.invoke()
        }
    }

    private fun startLoopingSoundLocked(appContext: Context, alertVolumePercent: Int) {
        val gain = volumePercentToPlayerGain(alertVolumePercent)
        val candidateUris = listOfNotNull(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        ).distinct()

        for (uri in candidateUris) {
            var player: MediaPlayer? = null
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    setDataSource(appContext, uri)
                    isLooping = true
                    prepare()
                    setVolume(gain, gain)
                    start()
                }
                mediaPlayer = player
                return
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer alert playback failed for $uri", e)
                runCatching { player?.release() }
            }
        }

        // Reliable looping fallback if no system alarm/notification sound URI is present
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, alertVolumePercent)
            fallbackToneGenerator = toneGen
            val runnable = object : Runnable {
                override fun run() {
                    synchronized(lock) {
                        if (!_isAlertActive.value || fallbackToneGenerator !== toneGen) return
                        try {
                            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 650)
                        } catch (e: Exception) {
                            Log.w(TAG, "Fallback ToneGenerator loop tick failed", e)
                        }
                        mainHandler.postDelayed(this, FALLBACK_TONE_INTERVAL_MS)
                    }
                }
            }
            fallbackToneRunnable = runnable
            mainHandler.post(runnable)
        } catch (e: Exception) {
            Log.w(TAG, "Fallback ToneGenerator initialization failed", e)
        }
    }

    private fun startLoopingVibrationLocked(appContext: Context) {
        val pattern = longArrayOf(0L, 500L, 250L, 500L, 450L)
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            if (vibrator?.hasVibrator() == true) {
                activeVibrator = vibrator
                // repeat = 0 loops continuously from index 0 until vibrator.cancel() is called
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, 0)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Looping vibration failed", e)
        }
    }

    private fun stopAudioAndVibrationLocked(appContext: Context? = null) {
        fallbackToneRunnable?.let { mainHandler.removeCallbacks(it) }
        fallbackToneRunnable = null

        fallbackToneGenerator?.let { gen ->
            runCatching { gen.stopTone() }
            runCatching { gen.release() }
        }
        fallbackToneGenerator = null

        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
        }
        mediaPlayer = null

        val vibrator = activeVibrator ?: appContext?.let { ctx ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }
        runCatching { vibrator?.cancel() }
        activeVibrator = null
    }

    @Suppress("DEPRECATION")
    private fun acquireScreenWakeLockLocked(appContext: Context) {
        try {
            val powerManager = appContext.getSystemService(PowerManager::class.java) ?: return
            releaseScreenWakeLockLocked()
            val lock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                SCREEN_WAKE_LOCK_TAG,
            ).apply {
                setReferenceCounted(false)
            }
            // Acquire to wake the display immediately; AlertActivity's FLAG_KEEP_SCREEN_ON
            // keeps it on until the Stop Alert button is tapped.
            lock.acquire(10 * 60 * 1000L)
            screenWakeLock = lock
        } catch (e: Exception) {
            Log.w(TAG, "Unable to acquire screen wake lock for Alert Screen", e)
        }
    }

    private fun prepareFullRangeAlarmStreamLocked(appContext: Context) {
        try {
            val audioManager = appContext.getSystemService(AudioManager::class.java) ?: return
            audioManagerRef = audioManager

            // Request transient alarm audio focus so background media ducks/pauses during alert
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .build()
                audioManager.requestAudioFocus(request)
                audioFocusRequest = request
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_ALARM,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                )
            }

            if (!audioManager.isVolumeFixed) {
                // Only snapshot original global alarm volume once so re-entries never lose it
                if (savedAlarmStreamVolume == null) {
                    savedAlarmStreamVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                }
                val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                if (maxVolume > 0) {
                    audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVolume, 0)
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to override alarm stream volume under strict DND policy", e)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to prepare full-range alarm stream volume", e)
        }
    }

    private fun restoreAlarmStreamVolumeLocked(appContext: Context?) {
        val audioManager = audioManagerRef ?: appContext?.getSystemService(AudioManager::class.java)
        val originalVolume = savedAlarmStreamVolume
        savedAlarmStreamVolume = null

        if (audioManager != null) {
            if (originalVolume != null && !audioManager.isVolumeFixed) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_ALARM, originalVolume, 0)
                } catch (e: SecurityException) {
                    Log.w(TAG, "Unable to restore alarm stream volume under DND policy", e)
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to restore alarm stream volume", e)
                }
            }

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.abandonAudioFocus(null)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to abandon alarm audio focus", e)
            }
        }
        audioFocusRequest = null
        audioManagerRef = null
    }

    private fun releaseScreenWakeLockLocked() {
        try {
            screenWakeLock?.let { wl ->
                if (wl.isHeld) {
                    wl.release()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to release screen wake lock", e)
        } finally {
            screenWakeLock = null
        }
    }
}
