package com.example.monitor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SnoreAlertEngineTest {

    @Test
    fun `default thresholds clamp cleanly for confidence and sound level`() {
        val defaultConfig = MonitorConfig()
        assertEquals(80, defaultConfig.minSnoreConfidencePercent)
        assertEquals(0.80f, defaultConfig.minSnoreConfidence, 0.0001f)
        assertEquals(50, defaultConfig.minSoundLevelPercent)

        assertEquals(70, MonitorConfig(minSnoreConfidencePercent = 50).clamped().minSnoreConfidencePercent)
        assertEquals(73, MonitorConfig(minSnoreConfidencePercent = 73).clamped().minSnoreConfidencePercent)
        assertEquals(100, MonitorConfig(minSnoreConfidencePercent = 120).clamped().minSnoreConfidencePercent)

        assertEquals(1, MonitorConfig(minSoundLevelPercent = 0).clamped().minSoundLevelPercent)
        assertEquals(37, MonitorConfig(minSoundLevelPercent = 37).clamped().minSoundLevelPercent)
        assertEquals(100, MonitorConfig(minSoundLevelPercent = 150).clamped().minSoundLevelPercent)
    }

    @Test
    fun `sound level meter maps lowest amplitude to 1 percent and full scale to 100 percent`() {
        val silence = FloatArray(1024) { 0f }
        assertEquals(1f, YamnetAudioClassifier.computeSoundLevelPercent(silence), 0.01f)

        val noiseFloor = FloatArray(1024) { 0.0008f }
        assertEquals(1f, YamnetAudioClassifier.computeSoundLevelPercent(noiseFloor), 0.01f)

        // -30 dBFS (~0.03162 RMS) should sit right near the 50% midpoint
        val midLevel = FloatArray(1024) { 0.03162f }
        val midPercent = YamnetAudioClassifier.computeSoundLevelPercent(midLevel)
        assertTrue("Expected mid-level around 50%, got $midPercent", midPercent in 49f..52f)

        val fullScale = FloatArray(1024) { 1.0f }
        assertEquals(100f, YamnetAudioClassifier.computeSoundLevelPercent(fullScale), 0.01f)
    }

    @Test
    fun `average sound level excludes quiet gaps and validates each snore or breathing period`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 2,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 80,
            minSoundLevelPercent = 50,
        )

        // Quiet background before snore (level 5%) must NOT be included in snore average
        engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 5f, nowMs = 500L, config = config)

        // Snore 1 spans 2 frames: 46% + 66% -> avg = 56% (>= 50%), peak confidence = 88% (>= 80%)
        val f1 = engine.evaluate("Snoring", 0.84f, isSnoring = true, isUnknown = false, soundLevelPercent = 46f, nowMs = 1_000L, config = config)
        val f2 = engine.evaluate("Snoring", 0.88f, isSnoring = true, isUnknown = false, soundLevelPercent = 66f, nowMs = 1_500L, config = config)
        assertFalse(f1.isNewSnoreEvent)
        assertFalse(f2.isNewSnoreEvent)

        // Quiet period begins at 2_000ms (level 4%) -> Snore 1 finalizes with avg 56% (4% NOT averaged in!)
        val s1Done = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 4f, nowMs = 2_000L, config = config)
        assertTrue(s1Done.isNewSnoreEvent)
        assertFalse(s1Done.shouldTriggerAlert)
        assertEquals(1, s1Done.currentStreak)
        assertEquals("Snoring", s1Done.eventLabel)
        assertEquals(56, s1Done.eventAverageSoundLevelPercent)

        // Extended quiet gap (level 3%) preserves streak and does not affect next breathing average
        val gap = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 3f, nowMs = 2_500L, config = config)
        assertFalse(gap.isNewSnoreEvent)
        assertEquals(1, gap.currentStreak)

        // Breathing 2 spans 2 frames: 50% + 50% -> avg = 50% (exact boundary >= 50%)
        engine.evaluate("Breathing", 0.85f, isSnoring = true, isUnknown = false, soundLevelPercent = 50f, nowMs = 3_500L, config = config)
        engine.evaluate("Breathing", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 50f, nowMs = 4_000L, config = config)

        // Quiet frame ends Breathing 2 -> avg = 50%, triggers alert!
        val b2Done = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 6f, nowMs = 4_500L, config = config)
        assertTrue(b2Done.isNewSnoreEvent)
        assertTrue(b2Done.shouldTriggerAlert)
        assertTrue(b2Done.inCooldown)
        assertEquals("Breathing", b2Done.eventLabel)
        assertEquals(50, b2Done.eventAverageSoundLevelPercent)
        assertEquals(10_000L, b2Done.cooldownRemainingMs)
    }

    @Test
    fun `snore or breathing with average sound level below threshold is invalid and resets streak`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 2,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 80,
            minSoundLevelPercent = 50,
        )

        // Valid snore 1 (avg 62% >= 50%)
        engine.evaluate("Snoring", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 62f, nowMs = 1_000L, config = config)
        val s1 = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 1_500L, config = config)
        assertTrue(s1.isNewSnoreEvent)
        assertEquals(1, s1.currentStreak)

        // Breathing 2 has high confidence (91%) but avg sound level = (54 + 40) / 2 = 47% (< 50%)
        engine.evaluate("Breathing", 0.91f, isSnoring = true, isUnknown = false, soundLevelPercent = 54f, nowMs = 3_500L, config = config)
        engine.evaluate("Breathing", 0.86f, isSnoring = true, isUnknown = false, soundLevelPercent = 40f, nowMs = 4_000L, config = config)
        val tooQuiet = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 5f, nowMs = 4_500L, config = config)

        assertFalse(tooQuiet.isNewSnoreEvent)
        assertFalse(tooQuiet.shouldTriggerAlert)
        assertEquals(0, tooQuiet.currentStreak)

        // Next valid loud snore starts fresh at streak 1 (no alert yet)
        engine.evaluate("Snoring", 0.89f, isSnoring = true, isUnknown = false, soundLevelPercent = 68f, nowMs = 6_500L, config = config)
        val fresh = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 5f, nowMs = 7_000L, config = config)
        assertTrue(fresh.isNewSnoreEvent)
        assertFalse(fresh.shouldTriggerAlert)
        assertEquals(1, fresh.currentStreak)
        assertEquals(68, fresh.eventAverageSoundLevelPercent)
    }

    @Test
    fun `two valid snores followed by a third below confidence threshold resets counter to zero`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 3,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 80,
            minSoundLevelPercent = 50,
        )

        // Snore 1: 88% confidence, 65% sound level -> streak = 1
        engine.evaluate("Snoring", 0.88f, isSnoring = true, isUnknown = false, soundLevelPercent = 65f, nowMs = 1_000L, config = config)
        val s1 = engine.evaluate("Silence", 0.90f, isSnoring = false, isUnknown = false, soundLevelPercent = 10f, nowMs = 1_500L, config = config)
        assertTrue(s1.isNewSnoreEvent)
        assertEquals(1, s1.currentStreak)

        // Snore 2: 80% confidence, 55% sound level -> streak = 2
        engine.evaluate("Snoring", 0.80f, isSnoring = true, isUnknown = false, soundLevelPercent = 55f, nowMs = 3_500L, config = config)
        val s2 = engine.evaluate("Silence", 0.90f, isSnoring = false, isUnknown = false, soundLevelPercent = 10f, nowMs = 4_000L, config = config)
        assertTrue(s2.isNewSnoreEvent)
        assertEquals(2, s2.currentStreak)

        // Snore 3: 79% confidence (< 80%), even with loud 70% sound level -> resets streak to 0
        engine.evaluate("Snoring", 0.79f, isSnoring = true, isUnknown = false, soundLevelPercent = 70f, nowMs = 6_000L, config = config)
        val s3Weak = engine.evaluate("Silence", 0.90f, isSnoring = false, isUnknown = false, soundLevelPercent = 10f, nowMs = 6_500L, config = config)
        assertFalse(s3Weak.isNewSnoreEvent)
        assertFalse(s3Weak.shouldTriggerAlert)
        assertEquals(0, s3Weak.currentStreak)

        // Next valid snore starts fresh at 1
        engine.evaluate("Snoring", 0.92f, isSnoring = true, isUnknown = false, soundLevelPercent = 72f, nowMs = 8_500L, config = config)
        val s4 = engine.evaluate("Silence", 0.90f, isSnoring = false, isUnknown = false, soundLevelPercent = 10f, nowMs = 9_000L, config = config)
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
            minSoundLevelPercent = 50,
        )

        // Valid snore peak at 88% (64%), ongoing 82% (62%), fade-out tail 55% (54%) -> avg 60%
        val f1 = engine.evaluate("Snoring", 0.88f, isSnoring = true, isUnknown = false, soundLevelPercent = 64f, nowMs = 500L, config = config)
        val f2 = engine.evaluate("Snoring", 0.82f, isSnoring = true, isUnknown = false, soundLevelPercent = 62f, nowMs = 1_000L, config = config)
        val tail = engine.evaluate("Snoring", 0.55f, isSnoring = true, isUnknown = false, soundLevelPercent = 54f, nowMs = 1_500L, config = config)
        assertFalse(f1.isNewSnoreEvent)
        assertFalse(f2.isNewSnoreEvent)
        assertFalse(tail.isNewSnoreEvent)

        // Silence ends episode 1 -> counted ONCE with avg 60%
        val end1 = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 2_000L, config = config)
        assertTrue(end1.isNewSnoreEvent)
        assertEquals(1, end1.currentStreak)
        assertEquals(60, end1.eventAverageSoundLevelPercent)
        assertFalse(end1.shouldTriggerAlert)

        // Second distinct valid snore triggers notification
        engine.evaluate("Snoring", 0.85f, isSnoring = true, isUnknown = false, soundLevelPercent = 66f, nowMs = 3_500L, config = config)
        val snore2 = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 4_000L, config = config)
        assertTrue(snore2.isNewSnoreEvent)
        assertTrue(snore2.shouldTriggerAlert)
        assertTrue(snore2.inCooldown)
        assertEquals(66, snore2.eventAverageSoundLevelPercent)
        assertEquals(10_000L, snore2.cooldownRemainingMs)
    }

    @Test
    fun `continuous snoring triggers on continuous period boundary without waiting for silence`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(
            consecutiveSnoresRequired = 2,
            timeWindowSeconds = 15,
            minSnoreConfidencePercent = 80,
            minSoundLevelPercent = 50,
        )

        // Continuous snoring from 0ms to 3_500ms -> finalizes event 1 at 3_500ms
        var res = engine.evaluate("Snoring", 0.88f, isSnoring = true, isUnknown = false, soundLevelPercent = 60f, nowMs = 0L, config = config)
        assertFalse(res.isNewSnoreEvent)
        for (t in listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L)) {
            res = engine.evaluate("Snoring", 0.86f, isSnoring = true, isUnknown = false, soundLevelPercent = 60f, nowMs = t, config = config)
            assertFalse(res.isNewSnoreEvent)
        }
        val firstContinuous = engine.evaluate("Snoring", 0.87f, isSnoring = true, isUnknown = false, soundLevelPercent = 60f, nowMs = 3_500L, config = config)
        assertTrue(firstContinuous.isNewSnoreEvent)
        assertEquals(1, firstContinuous.currentStreak)
        assertEquals(60, firstContinuous.eventAverageSoundLevelPercent)
        assertFalse(firstContinuous.shouldTriggerAlert)

        // Continues from 4_000ms to 7_500ms -> finalizes event 2 and triggers alert!
        for (t in listOf(4_000L, 4_500L, 5_000L, 5_500L, 6_000L, 6_500L, 7_000L)) {
            res = engine.evaluate("Snoring", 0.89f, isSnoring = true, isUnknown = false, soundLevelPercent = 70f, nowMs = t, config = config)
            assertFalse(res.isNewSnoreEvent)
        }
        val secondContinuous = engine.evaluate("Snoring", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 70f, nowMs = 7_500L, config = config)
        assertTrue(secondContinuous.isNewSnoreEvent)
        assertTrue(secondContinuous.shouldTriggerAlert)
        assertEquals(70, secondContinuous.eventAverageSoundLevelPercent)
    }

    @Test
    fun `cooldown ignores snores for 10 seconds before resuming detection`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 65f, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 1_500L, config = config)
        engine.evaluate("Snoring", 0.88f, isSnoring = true, isUnknown = false, soundLevelPercent = 68f, nowMs = 3_500L, config = config)
        val alert = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 4_000L, config = config)
        assertTrue(alert.shouldTriggerAlert)

        val duringCooldown = engine.evaluate("Snoring", 0.95f, isSnoring = true, isUnknown = false, soundLevelPercent = 75f, nowMs = 10_000L, config = config)
        assertFalse(duringCooldown.shouldTriggerAlert)
        assertFalse(duringCooldown.isNewSnoreEvent)
        assertTrue(duringCooldown.inCooldown)
        assertEquals(4_000L, duringCooldown.cooldownRemainingMs)

        engine.evaluate("Snoring", 0.85f, isSnoring = true, isUnknown = false, soundLevelPercent = 64f, nowMs = 14_000L, config = config)
        val afterCooldown = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 14_500L, config = config)
        assertFalse(afterCooldown.inCooldown)
        assertTrue(afterCooldown.isNewSnoreEvent)
        assertEquals(1, afterCooldown.currentStreak)
    }

    @Test
    fun `snore outside configured time window expires prior snore`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 2, timeWindowSeconds = 10)

        engine.evaluate("Snoring", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 65f, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 1_500L, config = config)
        engine.evaluate("Snoring", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 65f, nowMs = 12_000L, config = config)
        val late = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 12_500L, config = config)

        assertFalse(late.shouldTriggerAlert)
        assertEquals(1, late.currentStreak)
    }

    @Test
    fun `distinct non-snoring sound breaks consecutive snore streak`() {
        val engine = SnoreAlertEngine()
        val config = MonitorConfig(consecutiveSnoresRequired = 3, timeWindowSeconds = 10)

        engine.evaluate("Snoring", 0.90f, isSnoring = true, isUnknown = false, soundLevelPercent = 65f, nowMs = 1_000L, config = config)
        engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 1_500L, config = config)
        engine.evaluate("Snoring", 0.85f, isSnoring = true, isUnknown = false, soundLevelPercent = 65f, nowMs = 3_500L, config = config)
        engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 4_000L, config = config)

        val speech = engine.evaluate("Speech", 0.78f, isSnoring = false, isUnknown = false, soundLevelPercent = 60f, nowMs = 5_000L, config = config)
        assertEquals(0, speech.currentStreak)

        engine.evaluate("Snoring", 0.91f, isSnoring = true, isUnknown = false, soundLevelPercent = 70f, nowMs = 7_000L, config = config)
        val nextSnore = engine.evaluate("Silence", 0.95f, isSnoring = false, isUnknown = false, soundLevelPercent = 8f, nowMs = 7_500L, config = config)
        assertFalse(nextSnore.shouldTriggerAlert)
        assertEquals(1, nextSnore.currentStreak)
    }

    @Test
    fun `state holder logs completed snore with average sound level and respects logging toggle`() {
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
            soundLevelPercent = 40,
            consecutiveSnoreCount = 0,
            triggeredAlert = false,
            cooldownRemainingMs = 0L,
            timestampMs = 1_000L,
        )
        assertTrue(SnoreMonitorStateHolder.state.value.recentDetections.isEmpty())

        // Completed valid snore event finalized on a Silence frame logs the snore + its avg sound level
        SnoreMonitorStateHolder.onClassificationResult(
            label = "Silence",
            confidence = 0.95f,
            isSnoring = false,
            isNewSnoreEvent = true,
            isUnknown = false,
            secondary = emptyList(),
            audioLevel = 0.1f,
            soundLevelPercent = 10,
            consecutiveSnoreCount = 1,
            triggeredAlert = false,
            cooldownRemainingMs = 0L,
            timestampMs = 2_500L,
            eventLabel = "Breathing",
            eventConfidence = 0.87f,
            eventAverageSoundLevelPercent = 63,
            eventTimestampMs = 2_000L,
        )
        assertEquals(1, SnoreMonitorStateHolder.state.value.recentDetections.size)
        val logged = SnoreMonitorStateHolder.state.value.recentDetections.first()
        assertEquals("Breathing", logged.label)
        assertEquals(0.87f, logged.confidence, 0.001f)
        assertEquals(63, logged.averageSoundLevelPercent)

        // Disable logging -> subsequent new snore is NOT added to log
        SnoreMonitorStateHolder.setLoggingEnabled(false)
        SnoreMonitorStateHolder.onClassificationResult(
            label = "Silence",
            confidence = 0.95f,
            isSnoring = false,
            isNewSnoreEvent = true,
            isUnknown = false,
            secondary = emptyList(),
            audioLevel = 0.1f,
            soundLevelPercent = 10,
            consecutiveSnoreCount = 2,
            triggeredAlert = true,
            cooldownRemainingMs = 10_000L,
            timestampMs = 5_000L,
            eventLabel = "Snoring",
            eventConfidence = 0.88f,
            eventAverageSoundLevelPercent = 71,
            eventTimestampMs = 4_500L,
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
    fun `alert volume slider clamps 1 to 100 and maps monotonically to app-only gain`() {
        assertEquals(80, MonitorConfig().alertVolumePercent)
        assertEquals(1, MonitorConfig(alertVolumePercent = 0).clamped().alertVolumePercent)
        assertEquals(42, MonitorConfig(alertVolumePercent = 42).clamped().alertVolumePercent)
        assertEquals(100, MonitorConfig(alertVolumePercent = 150).clamped().alertVolumePercent)

        val quietest = SnoreAlertController.volumePercentToPlayerGain(1)
        val mid = SnoreAlertController.volumePercentToPlayerGain(50)
        val loudest = SnoreAlertController.volumePercentToPlayerGain(100)
        assertEquals(0.01f, quietest, 0.001f)
        assertEquals(1.0f, loudest, 0.001f)
        assertTrue(quietest < mid && mid < loudest)

        var prev = 0f
        for (level in 1..100) {
            val gain = SnoreAlertController.volumePercentToPlayerGain(level)
            assertTrue("Gain must be positive and non-decreasing at $level", gain >= prev && gain in 0.01f..1.0f)
            prev = gain
        }
    }

    @Test
    fun `state holder retains unlimited log entries and keeps counters strictly synced`() {
        SnoreMonitorStateHolder.clearRecentDetections()
        SnoreMonitorStateHolder.setLoggingEnabled(true)

        val totalEvents = 145
        var expectedAlerts = 0
        for (i in 1..totalEvents) {
            val isAlert = i % 3 == 0
            if (isAlert) expectedAlerts++
            SnoreMonitorStateHolder.onClassificationResult(
                label = "Silence",
                confidence = 0.95f,
                isSnoring = false,
                isNewSnoreEvent = true,
                isUnknown = false,
                secondary = emptyList(),
                audioLevel = 0.2f,
                soundLevelPercent = 20,
                consecutiveSnoreCount = if (isAlert) 0 else i % 3,
                triggeredAlert = isAlert,
                cooldownRemainingMs = if (isAlert) 10_000L else 0L,
                timestampMs = i * 5_000L,
                eventLabel = if (i % 2 == 0) "Breathing" else "Snoring",
                eventConfidence = 0.88f,
                eventAverageSoundLevelPercent = 62,
                eventTimestampMs = i * 5_000L - 500L,
            )
        }

        val state = SnoreMonitorStateHolder.state.value
        assertEquals(totalEvents, state.recentDetections.size)
        assertEquals(totalEvents, state.totalSnoresDetected)
        assertEquals(expectedAlerts, state.totalAlertsTriggered)
        assertEquals(state.recentDetections.count { it.triggeredAlert }, state.totalAlertsTriggered)

        SnoreMonitorStateHolder.clearRecentDetections()
    }

    @Test
    fun `startCooldown resets 10 second wait after Alert Screen is dismissed`() {
        val engine = SnoreAlertEngine()
        engine.startCooldown(nowMs = 20_000L)
        assertTrue(engine.isInCooldown(nowMs = 25_000L))
        assertEquals(5_000L, engine.cooldownRemainingMs(nowMs = 25_000L))
        assertFalse(engine.isInCooldown(nowMs = 30_000L))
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
