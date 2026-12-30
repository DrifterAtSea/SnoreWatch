package com.example.monitor

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object SnoreLogTimeFormatter {
    const val DATE_PATTERN = "yyyy-MM-dd"
    const val TIME_PATTERN = "HH:mm:ss"

    fun formatDate(
        timestampMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val formatter = SimpleDateFormat(DATE_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
        }
        return formatter.format(Date(timestampMs))
    }

    fun formatTime(
        timestampMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val formatter = SimpleDateFormat(TIME_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
        }
        return formatter.format(Date(timestampMs))
    }
}

object SnoreMonitorDefaults {
    const val MIN_CONSECUTIVE_SNORES = 1
    const val MAX_CONSECUTIVE_SNORES = 5
    const val DEFAULT_CONSECUTIVE_SNORES = 2

    const val MIN_TIME_WINDOW_SECONDS = 1
    const val MAX_TIME_WINDOW_SECONDS = 30
    const val DEFAULT_TIME_WINDOW_SECONDS = 10

    const val MIN_SNORE_CONFIDENCE_PERCENT = 70
    const val MAX_SNORE_CONFIDENCE_PERCENT = 100
    const val DEFAULT_SNORE_CONFIDENCE_PERCENT = 80

    const val MIN_SOUND_LEVEL_PERCENT = 1
    const val MAX_SOUND_LEVEL_PERCENT = 100
    const val DEFAULT_SOUND_LEVEL_PERCENT = 50

    const val MIN_ALERT_VOLUME_PERCENT = 1
    const val MAX_ALERT_VOLUME_PERCENT = 100
    const val DEFAULT_ALERT_VOLUME_PERCENT = 80

    const val DEFAULT_NOTIFICATIONS_ENABLED = true

    const val COOLDOWN_DURATION_MS = 10_000L
    const val UNKNOWN_SOUND_LABEL = "Unknown sound"
}

enum class MonitorPhase {
    IDLE,
    LISTENING,
    COOLDOWN,
    ERROR,
}

data class MonitorConfig(
    val consecutiveSnoresRequired: Int = SnoreMonitorDefaults.DEFAULT_CONSECUTIVE_SNORES,
    val timeWindowSeconds: Int = SnoreMonitorDefaults.DEFAULT_TIME_WINDOW_SECONDS,
    val minSnoreConfidencePercent: Int = SnoreMonitorDefaults.DEFAULT_SNORE_CONFIDENCE_PERCENT,
    val minSoundLevelPercent: Int = SnoreMonitorDefaults.DEFAULT_SOUND_LEVEL_PERCENT,
    val alertVolumePercent: Int = SnoreMonitorDefaults.DEFAULT_ALERT_VOLUME_PERCENT,
    val notificationsEnabled: Boolean = SnoreMonitorDefaults.DEFAULT_NOTIFICATIONS_ENABLED,
) {
    val minSnoreConfidence: Float
        get() = minSnoreConfidencePercent / 100f

    fun clamped(): MonitorConfig = MonitorConfig(
        consecutiveSnoresRequired = consecutiveSnoresRequired.coerceIn(
            SnoreMonitorDefaults.MIN_CONSECUTIVE_SNORES,
            SnoreMonitorDefaults.MAX_CONSECUTIVE_SNORES,
        ),
        timeWindowSeconds = timeWindowSeconds.coerceIn(
            SnoreMonitorDefaults.MIN_TIME_WINDOW_SECONDS,
            SnoreMonitorDefaults.MAX_TIME_WINDOW_SECONDS,
        ),
        minSnoreConfidencePercent = minSnoreConfidencePercent.coerceIn(
            SnoreMonitorDefaults.MIN_SNORE_CONFIDENCE_PERCENT,
            SnoreMonitorDefaults.MAX_SNORE_CONFIDENCE_PERCENT,
        ),
        minSoundLevelPercent = minSoundLevelPercent.coerceIn(
            SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
            SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
        ),
        alertVolumePercent = alertVolumePercent.coerceIn(
            SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT,
            SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT,
        ),
        notificationsEnabled = notificationsEnabled,
    )
}

data class DetectedSound(
    val id: Long,
    val label: String,
    val confidence: Float,
    val isSnoring: Boolean,
    val isUnknown: Boolean,
    val timestampMs: Long,
    val date: String = SnoreLogTimeFormatter.formatDate(timestampMs),
    val time: String = SnoreLogTimeFormatter.formatTime(timestampMs),
    val triggeredAlert: Boolean = false,
    val audioFilePath: String? = null,
    val audioDurationSeconds: Int = 0,
    val averageSoundLevelPercent: Int? = null,
)

data class MonitorUiState(
    val phase: MonitorPhase = MonitorPhase.IDLE,
    val isMonitoring: Boolean = false,
    val isWakeLockHeld: Boolean = false,
    val isLoggingEnabled: Boolean = true,
    val config: MonitorConfig = MonitorConfig(),
    val currentClassification: String = "",
    val currentConfidence: Float = 0f,
    val currentSoundLevelPercent: Int = 0,
    val currentIsSnoring: Boolean = false,
    val currentIsUnknown: Boolean = false,
    val secondaryDetections: List<Pair<String, Float>> = emptyList(),
    val consecutiveSnoreCount: Int = 0,
    val cooldownRemainingSeconds: Int = 0,
    val cooldownProgress: Float = 0f,
    val audioLevel: Float = 0f,
    val waveformHistory: List<Float> = List(28) { 0.08f },
    val totalSnoresDetected: Int = 0,
    val totalAlertsTriggered: Int = 0,
    val lastAlertTimestampMs: Long? = null,
    val lastAlertAudioPath: String? = null,
    val lastAlertAudioDurationSeconds: Int = 0,
    val recentDetections: List<DetectedSound> = emptyList(),
    val errorMessage: String? = null,
)
