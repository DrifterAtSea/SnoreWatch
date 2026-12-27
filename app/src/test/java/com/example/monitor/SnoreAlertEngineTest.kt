package com.example.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnoreAlertEngineTest {

    @Test
    fun `single snore spanning multiple overlapping frames counts once and does not trigger when slider is 2`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        // Single physical snore spanning 3 consecutive 500ms frames
        val f1 = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 500L, config = config)
        val f2 = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        val f3 = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_500L, config = config)

        assertTrue(f1.isNewSnoreEvent)
        assertEquals(1, f1.currentStreak)
        assertFalse(f1.shouldTriggerAlert)

        assertFalse(f2.isNewSnoreEvent)
        assertEquals(1, f2.currentStreak)
        assertFalse(f2.shouldTriggerAlert)

        assertFalse(f3.isNewSnoreEvent)
        assertEquals(1, f3.currentStreak)
        assertFalse(f3.shouldTriggerAlert)

        // Silence between snores
        val pause = engine.evaluate("Silence", isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)
        assertFalse(pause.isNewSnoreEvent)
        assertEquals(1, pause.currentStreak)

        // Second distinct snore triggers notification
        val snore2 = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 3_500L, config = config)
        assertTrue(snore2.isNewSnoreEvent)
        assertTrue(snore2.shouldTriggerAlert)
        assertTrue(snore2.inCooldown)
        assertEquals(10_000L, snore2.cooldownRemainingMs)
    }

    @Test
    fun `slider set to 3 requires exactly 3 distinct snores and not 2`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 3, timeWindowSeconds = 15)

        // Snore 1 (two frames)
        val s1a = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        val s1b = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_500L, config = config)
        assertEquals(1, s1a.currentStreak)
        assertEquals(1, s1b.currentStreak)
        assertFalse(s1b.shouldTriggerAlert)

        engine.evaluate("Silence", isSnoring = false, isUnknown = false, nowMs = 2_500L, config = config)

        // Snore 2 (two frames) -> must NOT trigger when threshold is 3
        val s2a = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 4_000L, config = config)
        val s2b = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 4_500L, config = config)
        assertTrue(s2a.isNewSnoreEvent)
        assertEquals(2, s2a.currentStreak)
        assertFalse(s2a.shouldTriggerAlert)
        assertFalse(s2b.isNewSnoreEvent)
        assertEquals(2, s2b.currentStreak)
        assertFalse(s2b.shouldTriggerAlert)

        engine.evaluate("Silence", isSnoring = false, isUnknown = false, nowMs = 5_500L, config = config)

        // Snore 3 -> triggers alert!
        val s3 = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 7_000L, config = config)
        assertTrue(s3.isNewSnoreEvent)
        assertTrue(s3.shouldTriggerAlert)
        assertTrue(s3.inCooldown)
    }

    @Test
    fun `cooldown ignores snores for 10 seconds before resuming detection`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", isSnoring = false, isUnknown = false, nowMs = 2_500L, config = config)
        val alert = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 4_000L, config = config)
        assertTrue(alert.shouldTriggerAlert)

        val duringCooldown = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 10_000L, config = config)
        assertFalse(duringCooldown.shouldTriggerAlert)
        assertFalse(duringCooldown.isNewSnoreEvent)
        assertTrue(duringCooldown.inCooldown)
        assertEquals(4_000L, duringCooldown.cooldownRemainingMs)

        val afterCooldown = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 14_000L, config = config)
        assertFalse(afterCooldown.inCooldown)
        assertTrue(afterCooldown.isNewSnoreEvent)
        assertEquals(1, afterCooldown.currentStreak)
    }

    @Test
    fun `snore outside configured time window expires prior snore`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)
        val late = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 12_000L, config = config)

        assertFalse(late.shouldTriggerAlert)
        assertEquals(1, late.currentStreak)
    }

    @Test
    fun `distinct non-snoring sound breaks consecutive snore streak`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        val speech = engine.evaluate("Speech", isSnoring = false, isUnknown = false, nowMs = 3_000L, config = config)
        assertEquals(0, speech.currentStreak)

        val nextSnore = engine.evaluate("Snoring", isSnoring = true, isUnknown = false, nowMs = 5_000L, config = config)
        assertFalse(nextSnore.shouldTriggerAlert)
        assertEquals(1, nextSnore.currentStreak)
    }

    @Test
    fun `state holder logs only new snore events and respects logging toggle`() {
        SnoreMonitorStateHolder.clearRecentDetections()
        SnoreMonitorStateHolder.setLoggingEnabled(true)

        // Non-snoring sounds must NOT be logged
        SnoreMonitorStateHolder.onClassificationResult(
            label = "Speech",
            confidence = 0.85f,
            isSnoring = false,
            isNewSnoreEvent = false,
            isUnknown = false,
            secondary = emptyList(),
            audioLevel = 0.4f,
            consecutiveSnoreCount = 0,
            triggeredAlert = false,
            cooldownRemainingMs = 0L,
            timestampMs = 1_000L,
        )
        assertTrue(SnoreMonitorStateHolder.state.value.recentDetections.isEmpty())

        // New snore event IS logged when logging is enabled
        SnoreMonitorStateHolder.onClassificationResult(
            label = "Snoring",
            confidence = 0.78f,
            isSnoring = true,
            isNewSnoreEvent = true,
            isUnknown = false,
            secondary = emptyList(),
            audioLevel = 0.6f,
            consecutiveSnoreCount = 1,
            triggeredAlert = false,
            cooldownRemainingMs = 0L,
            timestampMs = 2_000L,
        )
        assertEquals(1, SnoreMonitorStateHolder.state.value.recentDetections.size)
        assertEquals("Snoring", SnoreMonitorStateHolder.state.value.recentDetections.first().label)

        // Disable logging -> subsequent new snore is NOT added to log
        SnoreMonitorStateHolder.setLoggingEnabled(false)
        SnoreMonitorStateHolder.onClassificationResult(
            label = "Snoring",
            confidence = 0.82f,
            isSnoring = true,
            isNewSnoreEvent = true,
            isUnknown = false,
            secondary = emptyList(),
            audioLevel = 0.65f,
            consecutiveSnoreCount = 2,
            triggeredAlert = true,
            cooldownRemainingMs = 10_000L,
            timestampMs = 5_000L,
        )
        assertEquals(1, SnoreMonitorStateHolder.state.value.recentDetections.size)

        // Restore default state
        SnoreMonitorStateHolder.setLoggingEnabled(true)
        SnoreMonitorStateHolder.clearRecentDetections()
    }

    @Test
    fun `yamnet sound catalog contains all 521 sounds without dashes`() {
        assertEquals(521, YamnetSoundCatalog.sounds.size)
        assertEquals("A capella", YamnetSoundCatalog.sounds.first())
        assertEquals("Zither", YamnetSoundCatalog.sounds.last())
        assertTrue(YamnetSoundCatalog.sounds.contains("Snoring"))
        assertTrue(YamnetSoundCatalog.sounds.none { it.startsWith("-") })
    }
}
