package com.example.monitor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.ceil

/**
 * Process-scoped state holder synchronized between SnoreMonitorService and the Compose UI.
 */
object SnoreMonitorStateHolder {
    private const val WAVEFORM_BAR_COUNT = 28

    private val _state = MutableStateFlow(MonitorUiState())
    val state: StateFlow<MonitorUiState> = _state.asStateFlow()

    private var nextEventId = 1L
    private var hydratedFromDisk = false

    fun hydrateFromDiskIfNeeded(persisted: SnoreLogRepository.PersistedSnoreLog) {
        if (hydratedFromDisk) return
        hydratedFromDisk = true

        val maxId = persisted.detections.maxOfOrNull { it.id } ?: 0L
        if (maxId >= nextEventId) {
            nextEventId = maxId + 1L
        }

        _state.update { current ->
            if (current.recentDetections.isNotEmpty() || current.totalSnoresDetected > 0) {
                current
            } else {
                val restoredDetections = persisted.detections
                current.copy(
                    totalSnoresDetected = restoredDetections.size,
                    totalAlertsTriggered = restoredDetections.count { it.triggeredAlert },
                    lastAlertTimestampMs = persisted.lastAlertTimestampMs,
                    lastAlertAudioPath = persisted.lastAlertAudioPath,
                    lastAlertAudioDurationSeconds = persisted.lastAlertAudioDurationSeconds,
                    recentDetections = restoredDetections,
                )
            }
        }
    }

    fun currentLogSnapshot(): SnoreLogRepository.PersistedSnoreLog {
        val current = _state.value
        return SnoreLogRepository.PersistedSnoreLog(
            detections = current.recentDetections,
            totalSnoresDetected = current.totalSnoresDetected,
            totalAlertsTriggered = current.totalAlertsTriggered,
            lastAlertTimestampMs = current.lastAlertTimestampMs,
            lastAlertAudioPath = current.lastAlertAudioPath,
            lastAlertAudioDurationSeconds = current.lastAlertAudioDurationSeconds,
        )
    }

    fun updateConfig(config: MonitorConfig) {
        val clamped = config.clamped()
        _state.update { it.copy(config = clamped) }
    }

    fun setLoggingEnabled(enabled: Boolean) {
        _state.update { it.copy(isLoggingEnabled = enabled) }
    }

    fun onMonitoringStarted(wakeLockHeld: Boolean) {
        _state.update { current ->
            current.copy(
                phase = MonitorPhase.LISTENING,
                isMonitoring = true,
                isWakeLockHeld = wakeLockHeld,
                consecutiveSnoreCount = 0,
                cooldownRemainingSeconds = 0,
                cooldownProgress = 0f,
                errorMessage = null,
            )
        }
    }

    fun onMonitoringStopped() {
        _state.update { current ->
            current.copy(
                phase = MonitorPhase.IDLE,
                isMonitoring = false,
                isWakeLockHeld = false,
                consecutiveSnoreCount = 0,
                cooldownRemainingSeconds = 0,
                cooldownProgress = 0f,
                currentSoundLevelPercent = 0,
                audioLevel = 0f,
                waveformHistory = List(WAVEFORM_BAR_COUNT) { 0.08f },
            )
        }
    }

    fun onError(message: String) {
        _state.update { current ->
            current.copy(
                phase = MonitorPhase.ERROR,
                isMonitoring = false,
                isWakeLockHeld = false,
                cooldownRemainingSeconds = 0,
                cooldownProgress = 0f,
                currentSoundLevelPercent = 0,
                audioLevel = 0f,
                errorMessage = message,
            )
        }
    }

    fun onClassificationResult(
        label: String,
        confidence: Float,
        isSnoring: Boolean,
        isNewSnoreEvent: Boolean,
        isUnknown: Boolean,
        secondary: List<Pair<String, Float>>,
        audioLevel: Float,
        soundLevelPercent: Int = 0,
        consecutiveSnoreCount: Int,
        triggeredAlert: Boolean,
        cooldownRemainingMs: Long,
        timestampMs: Long,
        audioFilePath: String? = null,
        audioDurationSeconds: Int = 0,
        eventLabel: String = label,
        eventConfidence: Float = confidence,
        eventAverageSoundLevelPercent: Int? = null,
        eventTimestampMs: Long = timestampMs,
    ) {
        _state.update { current ->
            val updatedWave = (current.waveformHistory.drop(1) + audioLevel.coerceIn(0.06f, 1f))

            // Retain ALL logged snoring/breathing events until manually cleared.
            val updatedLog = if (isNewSnoreEvent && current.isLoggingEnabled) {
                val resolvedTimestampMs = if (eventTimestampMs > 0L) eventTimestampMs else timestampMs
                val entry = DetectedSound(
                    id = nextEventId++,
                    label = eventLabel.ifBlank { label },
                    confidence = if (eventConfidence > 0f) eventConfidence else confidence,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = resolvedTimestampMs,
                    date = SnoreLogTimeFormatter.formatDate(resolvedTimestampMs),
                    time = SnoreLogTimeFormatter.formatTime(resolvedTimestampMs),
                    triggeredAlert = triggeredAlert,
                    audioFilePath = audioFilePath,
                    audioDurationSeconds = if (audioFilePath != null) audioDurationSeconds else 0,
                    averageSoundLevelPercent = eventAverageSoundLevelPercent
                        ?: soundLevelPercent.takeIf { it > 0 }?.coerceIn(
                            SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
                            SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
                        ),
                )
                listOf(entry) + current.recentDetections
            } else {
                current.recentDetections
            }

            val inCooldown = cooldownRemainingMs > 0L
            val cooldownSec = if (inCooldown) {
                ceil(cooldownRemainingMs / 1000.0).toInt()
            } else {
                0
            }
            val cooldownProgress = if (inCooldown) {
                (cooldownRemainingMs.toFloat() / SnoreMonitorDefaults.COOLDOWN_DURATION_MS)
                    .coerceIn(0f, 1f)
            } else {
                0f
            }

            current.copy(
                phase = if (inCooldown) MonitorPhase.COOLDOWN else MonitorPhase.LISTENING,
                currentClassification = label,
                currentConfidence = confidence,
                currentSoundLevelPercent = soundLevelPercent.coerceIn(0, 100),
                currentIsSnoring = isSnoring,
                currentIsUnknown = isUnknown,
                secondaryDetections = secondary,
                consecutiveSnoreCount = consecutiveSnoreCount,
                cooldownRemainingSeconds = cooldownSec,
                cooldownProgress = cooldownProgress,
                audioLevel = audioLevel,
                waveformHistory = updatedWave,
                totalSnoresDetected = updatedLog.size,
                totalAlertsTriggered = updatedLog.count { it.triggeredAlert },
                lastAlertTimestampMs = if (triggeredAlert) timestampMs else current.lastAlertTimestampMs,
                lastAlertAudioPath = if (audioFilePath != null) {
                    audioFilePath
                } else {
                    current.lastAlertAudioPath
                },
                lastAlertAudioDurationSeconds = if (audioFilePath != null) {
                    audioDurationSeconds
                } else {
                    current.lastAlertAudioDurationSeconds
                },
                recentDetections = updatedLog,
                errorMessage = null,
            )
        }
    }

    fun onCooldownTick(cooldownRemainingMs: Long) {
        val inCooldown = cooldownRemainingMs > 0L
        val cooldownSec = if (inCooldown) {
            ceil(cooldownRemainingMs / 1000.0).toInt()
        } else {
            0
        }
        val cooldownProgress = if (inCooldown) {
            (cooldownRemainingMs.toFloat() / SnoreMonitorDefaults.COOLDOWN_DURATION_MS)
                .coerceIn(0f, 1f)
        } else {
            0f
        }
        _state.update { current ->
            if (!current.isMonitoring) {
                current
            } else {
                current.copy(
                    phase = if (inCooldown) MonitorPhase.COOLDOWN else MonitorPhase.LISTENING,
                    cooldownRemainingSeconds = cooldownSec,
                    cooldownProgress = cooldownProgress,
                    audioLevel = if (inCooldown) 0.06f else current.audioLevel,
                )
            }
        }
    }

    fun clearRecentDetections() {
        hydratedFromDisk = true
        _state.update {
            it.copy(
                recentDetections = emptyList(),
                totalSnoresDetected = 0,
                totalAlertsTriggered = 0,
                lastAlertTimestampMs = null,
                lastAlertAudioPath = null,
                lastAlertAudioDurationSeconds = 0,
            )
        }
    }
}
