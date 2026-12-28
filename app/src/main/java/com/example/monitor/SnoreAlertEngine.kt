package com.example.monitor

import kotlin.math.ceil

/**
 * Pure Kotlin state machine that tracks distinct consecutive valid snore events within a
 * rolling time window and enforces a strict post-alert cooldown period.
 *
 * A snoring classification is only valid when its confidence meets or exceeds
 * [MonitorConfig.minSnoreConfidence] (default 80%). If a distinct snore is detected below
 * this threshold, or if a non-snoring active sound occurs, the consecutive snore counter
 * resets to zero.
 *
 * Rising-edge + refractory deduplication ensures a single physical snore spanning multiple
 * overlapping YAMNet inference buffers (including its trailing decay tail) is counted
 * exactly once and does not self-reset.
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
    )

    private val snoreTimestamps = ArrayDeque<Long>()
    private var cooldownUntilMs: Long = 0L
    private var inActiveValidSnore: Boolean = false
    private var lastValidSnoreCountedMs: Long = Long.MIN_VALUE

    fun evaluate(
        label: String,
        confidence: Float,
        isSnoring: Boolean,
        isUnknown: Boolean,
        nowMs: Long,
        config: MonitorConfig,
    ): EvaluationResult {
        val safeConfig = config.clamped()

        if (nowMs < cooldownUntilMs) {
            inActiveValidSnore = false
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
            val elapsedSinceLastValid = if (lastValidSnoreCountedMs == Long.MIN_VALUE) {
                Long.MAX_VALUE
            } else {
                nowMs - lastValidSnoreCountedMs
            }

            val meetsThreshold = confidence >= safeConfig.minSnoreConfidence

            if (!meetsThreshold) {
                // Allow the trailing decay frame(s) of a valid snore that was just counted
                // to pass without self-resetting that snore.
                if (inActiveValidSnore && elapsedSinceLastValid < minSnoreSeparationMs) {
                    return EvaluationResult(
                        inCooldown = false,
                        cooldownRemainingMs = 0L,
                        currentStreak = snoreTimestamps.size,
                        shouldTriggerAlert = false,
                        isNewSnoreEvent = false,
                    )
                }

                // Any distinct snore detected below the confidence threshold resets the streak to 0.
                inActiveValidSnore = false
                snoreTimestamps.clear()
                return EvaluationResult(
                    inCooldown = false,
                    cooldownRemainingMs = 0L,
                    currentStreak = 0,
                    shouldTriggerAlert = false,
                    isNewSnoreEvent = false,
                )
            }

            val isNewSnore = (!inActiveValidSnore && elapsedSinceLastValid >= minSnoreSeparationMs) ||
                (inActiveValidSnore && elapsedSinceLastValid >= continuousSnorePeriodMs)

            inActiveValidSnore = true

            if (!isNewSnore) {
                // Ongoing frame of the same valid snore — do not double-count
                return EvaluationResult(
                    inCooldown = false,
                    cooldownRemainingMs = 0L,
                    currentStreak = snoreTimestamps.size,
                    shouldTriggerAlert = false,
                    isNewSnoreEvent = false,
                )
            }

            lastValidSnoreCountedMs = nowMs
            snoreTimestamps.addLast(nowMs)

            if (snoreTimestamps.size >= safeConfig.consecutiveSnoresRequired) {
                snoreTimestamps.clear()
                inActiveValidSnore = false
                lastValidSnoreCountedMs = Long.MIN_VALUE
                cooldownUntilMs = nowMs + cooldownDurationMs
                return EvaluationResult(
                    inCooldown = true,
                    cooldownRemainingMs = cooldownDurationMs,
                    currentStreak = 0,
                    shouldTriggerAlert = true,
                    isNewSnoreEvent = true,
                )
            }

            return EvaluationResult(
                inCooldown = false,
                cooldownRemainingMs = 0L,
                currentStreak = snoreTimestamps.size,
                shouldTriggerAlert = false,
                isNewSnoreEvent = true,
            )
        }

        inActiveValidSnore = false

        // Preserve streak during natural quiet breathing pauses between snores,
        // while resetting if another distinct recognized sound interrupts.
        if (!isPassivePause(label, isUnknown)) {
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

    fun cooldownRemainingMs(nowMs: Long): Long = (cooldownUntilMs - nowMs).coerceAtLeast(0L)

    fun cooldownRemainingSeconds(nowMs: Long): Int {
        val remaining = cooldownRemainingMs(nowMs)
        return if (remaining <= 0L) 0 else ceil(remaining / 1000.0).toInt()
    }

    fun isInCooldown(nowMs: Long): Boolean = nowMs < cooldownUntilMs

    fun reset() {
        snoreTimestamps.clear()
        cooldownUntilMs = 0L
        inActiveValidSnore = false
        lastValidSnoreCountedMs = Long.MIN_VALUE
    }

    private fun pruneExpired(nowMs: Long, windowMs: Long) {
        while (snoreTimestamps.isNotEmpty() && (nowMs - snoreTimestamps.first()) > windowMs) {
            snoreTimestamps.removeFirst()
        }
    }

    private fun isPassivePause(label: String, isUnknown: Boolean): Boolean {
        if (isUnknown) return true
        val normalized = label.trim().lowercase()
        return normalized == "silence" ||
            normalized == "breathing" ||
            normalized == "inside, small room" ||
            normalized == "white noise"
    }
}
