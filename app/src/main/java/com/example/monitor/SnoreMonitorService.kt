package com.example.monitor

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/**
 * Foreground microphone service that runs YAMNet audio classification continuously and
 * holds a PARTIAL_WAKE_LOCK so the device does not sleep while monitoring, even when
 * the screen is turned off.
 */
class SnoreMonitorService : Service() {

    companion object {
        private const val TAG = "SnoreMonitorService"
        const val ACTION_START = "com.example.monitor.action.START"
        const val ACTION_STOP = "com.example.monitor.action.STOP"

        // Poll every 500ms for responsive live display; SnoreAlertEngine deduplicates each snore event
        private const val CLASSIFICATION_INTERVAL_MS = 500L
        private const val COOLDOWN_TICK_INTERVAL_MS = 250L
        private const val WAKE_LOCK_TAG = "SnoreWatch::MonitoringWakeLock"
        private const val CLIPS_DIR_NAME = "snore_clips"

        fun startMonitoring(context: Context) {
            val intent = Intent(context, SnoreMonitorService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopMonitoring(context: Context) {
            val intent = Intent(context, SnoreMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var notifier: SnoreAlertNotifier
    private lateinit var yamnetClassifier: YamnetAudioClassifier
    private lateinit var logRepository: SnoreLogRepository
    private val alertEngine = SnoreAlertEngine()

    private var wakeLock: PowerManager.WakeLock? = null
    private var monitorJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        notifier = SnoreAlertNotifier(applicationContext)
        yamnetClassifier = YamnetAudioClassifier(applicationContext)
        logRepository = SnoreLogRepository(applicationContext)
        SnoreMonitorStateHolder.hydrateFromDiskIfNeeded(logRepository.load())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMonitoringAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                startMonitoringPipeline()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cleanupResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startMonitoringPipeline() {
        if (monitorJob?.isActive == true) return

        val notification = notifier.buildMonitoringNotification()
        try {
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                SnoreAlertNotifier.FOREGROUND_NOTIFICATION_ID,
                notification,
                serviceType,
            )
        } catch (e: SecurityException) {
            Log.e(TAG, "Cannot start microphone foreground service without RECORD_AUDIO permission", e)
            SnoreMonitorStateHolder.onError(getString(R.string.permission_mic_required))
            stopSelf()
            return
        }

        val wakeLockHeld = acquirePartialWakeLock()
        alertEngine.reset()
        SnoreAlertController.onAlertDismissed = {
            val now = System.currentTimeMillis()
            alertEngine.startCooldown(now)
            SnoreMonitorStateHolder.onCooldownTick(SnoreMonitorDefaults.COOLDOWN_DURATION_MS)
        }

        monitorJob = serviceScope.launch {
            try {
                yamnetClassifier.start()
                SnoreMonitorStateHolder.onMonitoringStarted(wakeLockHeld = wakeLockHeld)

                // Wait briefly for the first full audio buffer to fill before initial inference
                delay(CLASSIFICATION_INTERVAL_MS)

                while (isActive) {
                    // While the Alert Screen and looping alarm sound are active, pause YAMNet
                    // so the app does not classify its own alarm speaker output.
                    if (SnoreAlertController.isAlertActive.value) {
                        delay(COOLDOWN_TICK_INTERVAL_MS)
                        continue
                    }

                    val nowMs = System.currentTimeMillis()
                    if (alertEngine.isInCooldown(nowMs)) {
                        val remainingMs = alertEngine.cooldownRemainingMs(nowMs)
                        SnoreMonitorStateHolder.onCooldownTick(remainingMs)
                        delay(COOLDOWN_TICK_INTERVAL_MS.coerceAtMost(remainingMs.coerceAtLeast(50L)))
                        continue
                    }

                    // Ensure UI leaves cooldown phase immediately when the 10-second wait completes
                    if (SnoreMonitorStateHolder.state.value.phase == MonitorPhase.COOLDOWN) {
                        SnoreMonitorStateHolder.onCooldownTick(0L)
                    }

                    val sample = yamnetClassifier.classifyLatest()
                    val config = SnoreMonitorStateHolder.state.value.config
                    val evalNowMs = System.currentTimeMillis()
                    val evaluation = alertEngine.evaluate(
                        label = sample.label,
                        confidence = sample.confidence,
                        isSnoring = sample.isSnoring,
                        isUnknown = sample.isUnknown,
                        soundLevelPercent = sample.soundLevelPercent,
                        nowMs = evalNowMs,
                        config = config,
                    )

                    var savedClipPath: String? = null
                    var savedClipDurationSeconds = 0
                    val alertNotificationTriggered =
                        evaluation.shouldTriggerAlert && config.notificationsEnabled

                    if (evaluation.shouldTriggerAlert) {
                        // Snapshot and save the sampled audio window BEFORE playing the alert sound
                        // so the saved recording captures clean snoring audio without the alert tone.
                        val clipFile = File(
                            File(filesDir, CLIPS_DIR_NAME),
                            "snore_alert_${evalNowMs}.wav",
                        )
                        val recordedSeconds = yamnetClassifier.saveRecentAudioToWav(
                            windowSeconds = config.timeWindowSeconds,
                            outputFile = clipFile,
                        )
                        if (recordedSeconds > 0) {
                            savedClipPath = clipFile.absolutePath
                            savedClipDurationSeconds = recordedSeconds
                        }
                        yamnetClassifier.clearAudioBuffer()

                        if (alertNotificationTriggered) {
                            notifier.triggerSnoreAlert(
                                consecutiveSnores = config.consecutiveSnoresRequired,
                                windowSeconds = config.timeWindowSeconds,
                                alertVolumePercent = config.alertVolumePercent,
                            )
                        }
                    }

                    SnoreMonitorStateHolder.onClassificationResult(
                        label = sample.label,
                        confidence = sample.confidence,
                        isSnoring = sample.isSnoring,
                        isNewSnoreEvent = evaluation.isNewSnoreEvent,
                        isUnknown = sample.isUnknown,
                        secondary = sample.secondary,
                        audioLevel = sample.audioLevel,
                        soundLevelPercent = sample.soundLevelPercent.roundToInt().coerceIn(
                            SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
                            SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
                        ),
                        consecutiveSnoreCount = evaluation.currentStreak,
                        triggeredAlert = alertNotificationTriggered,
                        cooldownRemainingMs = evaluation.cooldownRemainingMs,
                        timestampMs = evalNowMs,
                        audioFilePath = savedClipPath,
                        audioDurationSeconds = savedClipDurationSeconds,
                        eventLabel = evaluation.eventLabel,
                        eventConfidence = evaluation.eventConfidence,
                        eventAverageSoundLevelPercent = evaluation.eventAverageSoundLevelPercent,
                        eventTimestampMs = evaluation.eventTimestampMs,
                    )

                    if (evaluation.isNewSnoreEvent || evaluation.shouldTriggerAlert) {
                        logRepository.save(SnoreMonitorStateHolder.currentLogSnapshot())
                    }

                    if (evaluation.inCooldown) {
                        delay(COOLDOWN_TICK_INTERVAL_MS)
                    } else {
                        delay(CLASSIFICATION_INTERVAL_MS)
                    }
                }
            } catch (e: SecurityException) {
                Log.e(TAG, "Audio recording permission lost during monitoring", e)
                SnoreMonitorStateHolder.onError(getString(R.string.permission_mic_required))
                stopMonitoringAndSelf(preserveError = true)
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "YAMNet monitoring pipeline error", e)
                    SnoreMonitorStateHolder.onError(
                        e.localizedMessage ?: getString(R.string.error_model_load),
                    )
                    stopMonitoringAndSelf(preserveError = true)
                }
            }
        }
    }

    private fun acquirePartialWakeLock(): Boolean {
        return try {
            val powerManager = getSystemService(PowerManager::class.java)
            val lock = wakeLock ?: powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                WAKE_LOCK_TAG,
            )?.apply {
                setReferenceCounted(false)
            }
            wakeLock = lock
            if (lock != null && !lock.isHeld) {
                lock.acquire()
            }
            lock?.isHeld == true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to acquire PARTIAL_WAKE_LOCK", e)
            false
        }
    }

    private fun releasePartialWakeLock() {
        try {
            wakeLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing PARTIAL_WAKE_LOCK", e)
        } finally {
            wakeLock = null
        }
    }

    private fun cleanupResources(preserveError: Boolean = false) {
        SnoreAlertController.onAlertDismissed = null
        monitorJob?.cancel()
        monitorJob = null
        yamnetClassifier.stop()
        notifier.stopActiveAlert(notifyDismissed = false)
        releasePartialWakeLock()
        alertEngine.reset()
        if (!preserveError) {
            SnoreMonitorStateHolder.onMonitoringStopped()
        }
    }

    private fun stopMonitoringAndSelf(preserveError: Boolean = false) {
        cleanupResources(preserveError = preserveError)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
}
