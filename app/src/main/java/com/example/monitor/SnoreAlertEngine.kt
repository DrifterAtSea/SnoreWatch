package com.example.monitor

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure Kotlin state machine that tracks distinct consecutive valid snore/breathing episodes
 * within a rolling time window and enforces a strict post-alert cooldown period.
 *
 * Each detected snoring or breathing episode accumulates frame sound levels (1%..100%) strictly
 * during the active snoring/breathing period (excluding quiet pauses between events). When the
 * episode completes (or reaches [continuousSnorePeriodMs]), it is valid if and only if:
 * 1. Its peak YAMNet confidence meets or exceeds [MonitorConfig.minSnoreConfidence] (default 80%).
 * 2. Its average sound level during the episode meets or exceeds [MonitorConfig.minSoundLevelPercent] (default 50%).
 *
 * If a distinct snoring/breathing episode fails either condition, or if a non-target active sound
 * occurs, the consecutive counter resets to zero.
 */
class SnoreAlertEngine(
    private val cooldownDurationMs: Long = SnoreMonitorDefaults.COOLDOWN_DURATION_MS,
    private val minSnoreSeparationMs: Long = DEFAULT_MIN_SNORE_SEPARATION_MS,
    private val continuousSnorePeriodMs: Long = DEFAULT_CONTINUOUS_SNORE_PERIOD_MS,
) {
    companion object {
        const val DEFAULT_MIN_SNORE_SEPARATION_MS = 1_400L
        const val DEFAULT_CONTINUOUS_SNORE_PERIOD_MS = 3_500L
    }

    data class EvaluationResult(
        val inCooldown: Boolean,
        val cooldownRemainingMs: Long,
        val currentStreak: Int,
        val shouldTriggerAlert: Boolean,
        val isNewSnoreEvent: Boolean,
        val eventLabel: String = "",
        val eventConfidence: Float = 0f,
        val eventAverageSoundLevelPercent: Int? = null,
        val eventTimestampMs: Long = 0L,
        val activeEpisodeAverageSoundLevelPercent: Int? = null,
    )

    private data class ActiveEpisode(
        val startMs: Long,
        var lastFrameMs: Long,
        var label: String,
        var peakConfidence: Float,
        var soundLevelSum: Double,
        var soundLevelCount: Int,
    ) {
        val averageSoundLevelPercent: Int
            get() = if (soundLevelCount <= 0) {
                SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT
            } else {
                (soundLevelSum / soundLevelCount).roundToInt().coerceIn(
                    SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
                    SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
                )
            }
    }

    private val snoreTimestamps = ArrayDeque<Long>()
    private var cooldownUntilMs: Long = 0L
    private var activeEpisode: ActiveEpisode? = null
    private var lastValidSnoreCountedMs: Long = Long.MIN_VALUE

    fun evaluate(
        label: String,
        confidence: Float,
        isSnoring: Boolean,
        isUnknown: Boolean,
        soundLevelPercent: Float,
        nowMs: Long,
        config: MonitorConfig,
    ): EvaluationResult {
        val safeConfig = config.clamped()
        val clampedLevel = soundLevelPercent.coerceIn(
            SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT.toFloat(),
            SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT.toFloat(),
        )

        if (nowMs < cooldownUntilMs) {
            activeEpisode = null
            return EvaluationResult(
                inCooldown = true,
                cooldownRemainingMs = cooldownUntilMs - nowMs,
                currentStreak = 0,
                shouldTriggerAlert = false,
                isNewSnoreEvent = false,
            )
        }

        val windowMs = safeConfig.timeWindowSeconds * 1_000L
        pruneExpired(nowMs, windowMs)

        if (isSnoring) {
            val currentEpisode = activeEpisode
            if (currentEpisode == null) {
                val created = ActiveEpisode(
                    startMs = nowMs,
                    lastFrameMs = nowMs,
                    label = label,
                    peakConfidence = confidence,
                    soundLevelSum = clampedLevel.toDouble(),
                    soundLevelCount = 1,
                )
                activeEpisode = created
                return EvaluationResult(
                    inCooldown = false,
                    cooldownRemainingMs = 0L,
                    currentStreak = snoreTimestamps.size,
                    shouldTriggerAlert = false,
                    isNewSnoreEvent = false,
                    activeEpisodeAverageSoundLevelPercent = created.averageSoundLevelPercent,
                )
            }

            // Continue accumulating frames strictly within this active snore/breathing period
            if (confidence >= currentEpisode.peakConfidence) {
                currentEpisode.peakConfidence = confidence
                currentEpisode.label = label
            }
            currentEpisode.lastFrameMs = nowMs
            currentEpisode.soundLevelSum += clampedLevel.toDouble()
            currentEpisode.soundLevelCount += 1

            // If continuous snoring/breathing spans a full continuous period, finalize it now
            // so sustained events still count and trigger alerts without waiting for silence.
            if ((nowMs - currentEpisode.startMs) >= continuousSnorePeriodMs) {
                activeEpisode = null
                return finalizeEpisode(
                    episode = currentEpisode,
                    nowMs = nowMs,
                    windowMs = windowMs,
                    config = safeConfig,
                    endedByInterruptingSound = false,
                )
            }

            return EvaluationResult(
                inCooldown = false,
                cooldownRemainingMs = 0L,
                currentStreak = snoreTimestamps.size,
                shouldTriggerAlert = false,
                isNewSnoreEvent = false,
                activeEpisodeAverageSoundLevelPercent = currentEpisode.averageSoundLevelPercent,
            )
        }

        // Non-snoring frame (quiet period or other sound).
        val interruptingSound = !isPassivePause(label, isUnknown)
        val finishedEpisode = activeEpisode
        if (finishedEpisode != null) {
            activeEpisode = null
            return finalizeEpisode(
                episode = finishedEpisode,
                nowMs = nowMs,
                windowMs = windowMs,
                config = safeConfig,
                endedByInterruptingSound = interruptingSound,
            )
        }

        // Preserve streak during quiet pauses between snores/breaths,
        // while resetting if another distinct recognized sound interrupts.
        if (interruptingSound) {
            snoreTimestamps.clear()
        }

        return EvaluationResult(
            inCooldown = false,
            cooldownRemainingMs = 0L,
            currentStreak = snoreTimestamps.size,
            shouldTriggerAlert = false,
            isNewSnoreEvent = false,
        )
    }

    private fun finalizeEpisode(
        episode: ActiveEpisode,
        nowMs: Long,
        windowMs: Long,
        config: MonitorConfig,
        endedByInterruptingSound: Boolean,
    ): EvaluationResult {
        val elapsedFromLastValidStart = if (lastValidSnoreCountedMs == Long.MIN_VALUE) {
            Long.MAX_VALUE
        } else {
            episode.startMs - lastValidSnoreCountedMs
        }
        val elapsedFromLastValidEnd = if (lastValidSnoreCountedMs == Long.MIN_VALUE) {
            Long.MAX_VALUE
        } else {
            episode.lastFrameMs - lastValidSnoreCountedMs
        }

        // Ignore a brief stutter/echo immediately after a just-counted valid snore/breath
        // without double-counting or self-resetting.
        val isRefractoryEcho = elapsedFromLastValidStart < minSnoreSeparationMs &&
            elapsedFromLastValidEnd < continuousSnorePeriodMs
        if (isRefractoryEcho) {
            if (endedByInterruptingSound) {
                snoreTimestamps.clear()
            }
            return EvaluationResult(
                inCooldown = false,
                cooldownRemainingMs = 0L,
                currentStreak = snoreTimestamps.size,
                shouldTriggerAlert = false,
                isNewSnoreEvent = false,
            )
        }

        val averageLevelPercent = episode.averageSoundLevelPercent
        val confidenceMet = episode.peakConfidence >= config.minSnoreConfidence
        val soundLevelMet = averageLevelPercent >= config.minSoundLevelPercent

        if (!confidenceMet || !soundLevelMet) {
            // A distinct snore/breathing episode below either confidence or average sound level
            // threshold is not valid and resets the consecutive counter to 0.
            snoreTimestamps.clear()
            return EvaluationResult(
                inCooldown = false,
                cooldownRemainingMs = 0L,
                currentStreak = 0,
                shouldTriggerAlert = false,
                isNewSnoreEvent = false,
            )
        }

        // Prune older events relative to when this valid episode actually occurred
        pruneExpired(episode.lastFrameMs, windowMs)
        lastValidSnoreCountedMs = episode.lastFrameMs
        snoreTimestamps.addLast(episode.lastFrameMs)

        if (snoreTimestamps.size >= config.consecutiveSnoresRequired) {
            snoreTimestamps.clear()
            lastValidSnoreCountedMs = Long.MIN_VALUE
            cooldownUntilMs = nowMs + cooldownDurationMs
            return EvaluationResult(
                inCooldown = true,
                cooldownRemainingMs = cooldownDurationMs,
                currentStreak = 0,
                shouldTriggerAlert = true,
                isNewSnoreEvent = true,
                eventLabel = episode.label,
                eventConfidence = episode.peakConfidence,
                eventAverageSoundLevelPercent = averageLevelPercent,
                eventTimestampMs = episode.lastFrameMs,
            )
        }

        // If a distinct non-target sound immediately ended this valid episode, count/log the
        // episode that just completed and then clear the streak for the interrupting sound.
        if (endedByInterruptingSound) {
            snoreTimestamps.clear()
        }

        return EvaluationResult(
            inCooldown = false,
            cooldownRemainingMs = 0L,
            currentStreak = snoreTimestamps.size,
            shouldTriggerAlert = false,
            isNewSnoreEvent = true,
            eventLabel = episode.label,
            eventConfidence = episode.peakConfidence,
            eventAverageSoundLevelPercent = averageLevelPercent,
            eventTimestampMs = episode.lastFrameMs,
        )
    }

    fun cooldownRemainingMs(nowMs: Long): Long = (cooldownUntilMs - nowMs).coerceAtLeast(0L)

    fun cooldownRemainingSeconds(nowMs: Long): Int {
        val remaining = cooldownRemainingMs(nowMs)
        return if (remaining <= 0L) 0 else ceil(remaining / 1000.0).toInt()
    }

    fun isInCooldown(nowMs: Long): Boolean = nowMs < cooldownUntilMs

    fun startCooldown(nowMs: Long) {
        snoreTimestamps.clear()
        activeEpisode = null
        lastValidSnoreCountedMs = Long.MIN_VALUE
        cooldownUntilMs = nowMs + cooldownDurationMs
    }

    fun reset() {
        snoreTimestamps.clear()
        cooldownUntilMs = 0L
        activeEpisode = null
        lastValidSnoreCountedMs = Long.MIN_VALUE
    }

    private fun pruneExpired(referenceMs: Long, windowMs: Long) {
        while (snoreTimestamps.isNotEmpty() && (referenceMs - snoreTimestamps.first()) > windowMs) {
            snoreTimestamps.removeFirst()
        }
    }

    private fun isPassivePause(label: String, isUnknown: Boolean): Boolean {
        if (isUnknown) return true
        val normalized = label.trim().lowercase()
        return normalized == "silence" ||
            normalized == "inside, small room" ||
            normalized == "white noise"
    }
}
