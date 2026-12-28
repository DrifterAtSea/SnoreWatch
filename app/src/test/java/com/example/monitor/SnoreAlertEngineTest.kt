package com.example.monitor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SnoreAlertEngineTest {

    @Test
    fun `default confidence threshold is 80 percent and clamps between 70 and 100`() {
        val defaultConfig = MonitorConfig()
        assertEquals(80, defaultConfig.minSnoreConfidencePercent)
        assertEquals(0.80f, defaultConfig.minSnoreConfidence, 0.0001f)

        assertEquals(70, MonitorConfig(minSnoreConfidencePercent = 50).clamped().minSnoreConfidencePercent)
        assertEquals(73, MonitorConfig(minSnoreConfidencePercent = 73).clamped().minSnoreConfidencePercent)
        assertEquals(100, MonitorConfig(minSnoreConfidencePercent = 120).clamped().minSnoreConfidencePercent)
    }

    @Test
    fun `two valid snores followed by a third below threshold resets counter to zero`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 3,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 80,
        )

        // Snore 1: 88% (>= 80%) -> valid, streak = 1
        val s1 = engine.evaluate(
            label = "Snoring",
            confidence = 0.88f,
            isSnoring = true,
            isUnknown = false,
            nowMs = 1_000L,
            config = config,
        )
        assertTrue(s1.isNewSnoreEvent)
        assertEquals(1, s1.currentStreak)
        assertFalse(s1.shouldTriggerAlert)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)

        // Snore 2: 80% (exact boundary >= 80%) -> valid, streak = 2
        val s2 = engine.evaluate(
            label = "Snoring",
            confidence = 0.80f,
            isSnoring = true,
            isUnknown = false,
            nowMs = 3_500L,
            config = config,
        )
        assertTrue(s2.isNewSnoreEvent)
        assertEquals(2, s2.currentStreak)
        assertFalse(s2.shouldTriggerAlert)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 4_500L, config = config)

        // Snore 3: 79% (< 80%) -> invalid snore resets consecutive counter to 0
        val s3Weak = engine.evaluate(
            label = "Snoring",
            confidence = 0.79f,
            isSnoring = true,
            isUnknown = false,
            nowMs = 6_000L,
            config = config,
        )
        assertFalse(s3Weak.isNewSnoreEvent)
        assertFalse(s3Weak.shouldTriggerAlert)
        assertEquals(0, s3Weak.currentStreak)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 7_000L, config = config)

        // Next valid snore starts fresh at 1 (does NOT trigger alert)
        val s4 = engine.evaluate(
            label = "Snoring",
            confidence = 0.92f,
            isSnoring = true,
            isUnknown = false,
            nowMs = 8_500L,
            config = config,
        )
        assertTrue(s4.isNewSnoreEvent)
        assertFalse(s4.shouldTriggerAlert)
        assertEquals(1, s4.currentStreak)
    }

    @Test
    fun `single valid snore with overlapping frames and decay tail counts once without self-resetting`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 2,
            timeWindowSeconds = 10,
            minSnoreConfidencePercent = 80,
        )

        // Valid snore peak at 88%, followed by ongoing 82% frame and 55% fade-out tail
        val f1 = engine.evaluate("Snoring", confidence = 0.88f, isSnoring = true, isUnknown = false, nowMs = 500L, config = config)
        val f2 = engine.evaluate("Snoring", confidence = 0.82f, isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        val tail = engine.evaluate("Snoring", confidence = 0.55f, isSnoring = true, isUnknown = false, nowMs = 1_500L, config = config)

        assertTrue(f1.isNewSnoreEvent)
        assertEquals(1, f1.currentStreak)
        assertFalse(f1.shouldTriggerAlert)

        assertFalse(f2.isNewSnoreEvent)
        assertEquals(1, f2.currentStreak)
        assertFalse(f2.shouldTriggerAlert)

        // Decay tail of that same valid snore must not reset its own streak
        assertFalse(tail.isNewSnoreEvent)
        assertEquals(1, tail.currentStreak)
        assertFalse(tail.shouldTriggerAlert)

        // Silence between snores
        val pause = engine.evaluate("Silence", confidence = 0.95f, isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)
        assertFalse(pause.isNewSnoreEvent)
        assertEquals(1, pause.currentStreak)

        // Second distinct valid snore (>= 80%) triggers notification
        val snore2 = engine.evaluate("Snoring", confidence = 0.85f, isSnoring = true, isUnknown = false, nowMs = 3_500L, config = config)
        assertTrue(snore2.isNewSnoreEvent)
        assertTrue(snore2.shouldTriggerAlert)
        assertTrue(snore2.inCooldown)
        assertEquals(10_000L, snore2.cooldownRemainingMs)
    }

    @Test
    fun `slider set to 3 requires exactly 3 distinct valid snores and respects 1 percent confidence steps`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 3,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 71,
        )

        // Snore 1 at 71% (valid under 71% slider)
        val s1a = engine.evaluate("Snoring", confidence = 0.71f, isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        val s1b = engine.evaluate("Snoring", confidence = 0.74f, isSnoring = true, isUnknown = false, nowMs = 1_500L, config = config)
        assertEquals(1, s1a.currentStreak)
        assertEquals(1, s1b.currentStreak)
        assertFalse(s1b.shouldTriggerAlert)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 2_500L, config = config)

        // Snore 2 at 72% -> must NOT trigger when threshold is 3
        val s2a = engine.evaluate("Snoring", confidence = 0.72f, isSnoring = true, isUnknown = false, nowMs = 4_000L, config = config)
        val s2b = engine.evaluate("Snoring", confidence = 0.75f, isSnoring = true, isUnknown = false, nowMs = 4_500L, config = config)
        assertTrue(s2a.isNewSnoreEvent)
        assertEquals(2, s2a.currentStreak)
        assertFalse(s2a.shouldTriggerAlert)
        assertFalse(s2b.isNewSnoreEvent)
        assertEquals(2, s2b.currentStreak)
        assertFalse(s2b.shouldTriggerAlert)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 5_500L, config = config)

        // Snore 3 at 80% -> triggers alert!
        val s3 = engine.evaluate("Snoring", confidence = 0.80f, isSnoring = true, isUnknown = false, nowMs = 7_000L, config = config)
        assertTrue(s3.isNewSnoreEvent)
        assertTrue(s3.shouldTriggerAlert)
        assertTrue(s3.inCooldown)
    }

    @Test
    fun `cooldown ignores snores for 10 seconds before resuming detection`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", confidence = 0.90f, isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", confidence = 0.95f, isSnoring = false, isUnknown = false, nowMs = 2_500L, config = config)
        val alert = engine.evaluate("Snoring", confidence = 0.88f, isSnoring = true, isUnknown = false, nowMs = 4_000L, config = config)
        assertTrue(alert.shouldTriggerAlert)

        val duringCooldown = engine.evaluate("Snoring", confidence = 0.95f, isSnoring = true, isUnknown = false, nowMs = 10_000L, config = config)
        assertFalse(duringCooldown.shouldTriggerAlert)
        assertFalse(duringCooldown.isNewSnoreEvent)
        assertTrue(duringCooldown.inCooldown)
        assertEquals(4_000L, duringCooldown.cooldownRemainingMs)

        val afterCooldown = engine.evaluate("Snoring", confidence = 0.85f, isSnoring = true, isUnknown = false, nowMs = 14_000L, config = config)
        assertFalse(afterCooldown.inCooldown)
        assertTrue(afterCooldown.isNewSnoreEvent)
        assertEquals(1, afterCooldown.currentStreak)
    }

    @Test
    fun `snore outside configured time window expires prior snore`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", confidence = 0.90f, isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", confidence = 0.95f, isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)
        val late = engine.evaluate("Snoring", confidence = 0.90f, isSnoring = true, isUnknown = false, nowMs = 12_000L, config = config)

        assertFalse(late.shouldTriggerAlert)
        assertEquals(1, late.currentStreak)
    }

    @Test
    fun `distinct non-snoring sound breaks consecutive snore streak`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 3, timeWindowSeconds = 10)

        engine.evaluate("Snoring", confidence = 0.90f, isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", confidence = 0.95f, isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)
        engine.evaluate("Snoring", confidence = 0.85f, isSnoring = true, isUnknown = false, nowMs = 3_500L, config = config)

        val speech = engine.evaluate("Speech", confidence = 0.78f, isSnoring = false, isUnknown = false, nowMs = 5_000L, config = config)
        assertEquals(0, speech.currentStreak)

        val nextSnore = engine.evaluate("Snoring", confidence = 0.91f, isSnoring = true, isUnknown = false, nowMs = 7_000L, config = config)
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

        // New valid snore event IS logged when logging is enabled
        SnoreMonitorStateHolder.onClassificationResult(
            label = "Snoring",
            confidence = 0.84f,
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
            confidence = 0.88f,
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
    fun `rolling audio ring buffer wraps cleanly and writes valid 16-bit WAV file`() {
        val ringBuffer = RollingAudioRingBuffer(maxSamples = 8)
        ringBuffer.appendFloatSamples(floatArrayOf(0.0f, 0.25f, 0.5f, 0.75f, 1.0f, -0.5f))
        // Append 4 more to wrap around capacity of 8 (keeps last 8 samples)
        ringBuffer.appendFloatSamples(floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f))

        val lastFour = ringBuffer.snapshotLastSamples(4)
        assertEquals(4, lastFour.size)
        assertTrue(lastFour[0] < lastFour[1] && lastFour[1] < lastFour[2] && lastFour[2] < lastFour[3])

        val tempWav = File.createTempFile("snore_test_", ".wav")
        try {
            val ok = WavFileWriter.writePcm16Wav(
                outputFile = tempWav,
                pcmSamples = lastFour,
                sampleRate = 16_000,
                channels = 1,
            )
            assertTrue(ok)
            val bytes = tempWav.readBytes()
            assertEquals(44 + lastFour.size * 2, bytes.size)
            assertArrayEquals("RIFF".toByteArray(), bytes.copyOfRange(0, 4))
            assertArrayEquals("WAVE".toByteArray(), bytes.copyOfRange(8, 12))
            assertArrayEquals("data".toByteArray(), bytes.copyOfRange(36, 40))
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun `snoring and breathing combine toward consecutive trigger count and sub-threshold breathing resets`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 3,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 80,
        )

        // 1: Snoring at 86% -> streak 1
        val e1 = engine.evaluate("Snoring", confidence = 0.86f, isSnoring = true, isUnknown = false, nowMs = 1_000L, config = config)
        assertTrue(e1.isNewSnoreEvent)
        assertEquals(1, e1.currentStreak)
        assertFalse(e1.shouldTriggerAlert)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 2_000L, config = config)

        // 2: Breathing at 83% -> treated identically to snoring, streak 2
        val e2 = engine.evaluate("Breathing", confidence = 0.83f, isSnoring = true, isUnknown = false, nowMs = 3_500L, config = config)
        assertTrue(e2.isNewSnoreEvent)
        assertEquals(2, e2.currentStreak)
        assertFalse(e2.shouldTriggerAlert)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 4_500L, config = config)

        // 3: Breathing below threshold (74% < 80%) -> resets streak to 0
        val weakBreath = engine.evaluate("Breathing", confidence = 0.74f, isSnoring = true, isUnknown = false, nowMs = 6_000L, config = config)
        assertFalse(weakBreath.isNewSnoreEvent)
        assertFalse(weakBreath.shouldTriggerAlert)
        assertEquals(0, weakBreath.currentStreak)

        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 7_000L, config = config)

        // Fresh sequence of Breathing + Snoring + Breathing (>= 80%) triggers alert on 3rd
        val f1 = engine.evaluate("Breathing", confidence = 0.85f, isSnoring = true, isUnknown = false, nowMs = 8_500L, config = config)
        assertEquals(1, f1.currentStreak)
        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 9_500L, config = config)

        val f2 = engine.evaluate("Snoring", confidence = 0.88f, isSnoring = true, isUnknown = false, nowMs = 11_000L, config = config)
        assertEquals(2, f2.currentStreak)
        engine.evaluate("Silence", confidence = 0.90f, isSnoring = false, isUnknown = false, nowMs = 12_000L, config = config)

        val f3 = engine.evaluate("Breathing", confidence = 0.91f, isSnoring = true, isUnknown = false, nowMs = 13_500L, config = config)
        assertTrue(f3.isNewSnoreEvent)
        assertTrue(f3.shouldTriggerAlert)
        assertTrue(f3.inCooldown)
    }

    @Test
    fun `yamnet sound catalog contains all 521 sounds without dashes`() {
        assertEquals(521, YamnetSoundCatalog.sounds.size)
        assertEquals("A capella", YamnetSoundCatalog.sounds.first())
        assertEquals("Zither", YamnetSoundCatalog.sounds.last())
        assertTrue(YamnetSoundCatalog.sounds.contains("Snoring"))
        assertTrue(YamnetSoundCatalog.sounds.contains("Breathing"))
        assertTrue(YamnetSoundCatalog.sounds.none { it.startsWith("-") })
    }
}
