package com.example.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SnoreLogPersistenceTest {

    @Test
    fun `snore log persists across app restarts and clearAll deletes log data and wav files`() {
        val tempDir = Files.createTempDirectory("snore_repo_test_").toFile()
        try {
            val repo = SnoreLogRepository(tempDir)
            val wavFile = File(repo.clipsDir, "snore_alert_12345.wav")
            val wroteWav = WavFileWriter.writePcm16Wav(
                outputFile = wavFile,
                pcmSamples = shortArrayOf(100, 200, 300, 400),
                sampleRate = 16_000,
                channels = 1,
            )
            assertTrue(wroteWav)
            assertTrue(wavFile.exists())

            val entries = listOf(
                DetectedSound(
                    id = 2L,
                    label = "Snoring",
                    confidence = 0.89f,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = 2_000L,
                    triggeredAlert = true,
                    audioFilePath = wavFile.absolutePath,
                    audioDurationSeconds = 10,
                ),
                DetectedSound(
                    id = 1L,
                    label = "Snoring",
                    confidence = 0.84f,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = 1_000L,
                    triggeredAlert = false,
                ),
            )

            repo.save(
                SnoreLogRepository.PersistedSnoreLog(
                    detections = entries,
                    totalSnoresDetected = 2,
                    totalAlertsTriggered = 1,
                    lastAlertTimestampMs = 2_000L,
                    lastAlertAudioPath = wavFile.absolutePath,
                    lastAlertAudioDurationSeconds = 10,
                ),
            )

            // Simulate force-stop & cold restart with a fresh repository instance
            val restartedRepo = SnoreLogRepository(tempDir)
            val reloaded = restartedRepo.load()
            assertEquals(2, reloaded.detections.size)
            assertEquals(2, reloaded.totalSnoresDetected)
            assertEquals(1, reloaded.totalAlertsTriggered)
            assertEquals(wavFile.absolutePath, reloaded.detections.first().audioFilePath)
            assertEquals(10, reloaded.detections.first().audioDurationSeconds)
            assertEquals(wavFile.absolutePath, reloaded.lastAlertAudioPath)

            // Clear must delete both persisted log file and recorded WAV audio files
            restartedRepo.clearAll(listOf(wavFile.absolutePath))
            assertFalse("Recorded WAV file should be deleted on Clear", wavFile.exists())
            assertFalse("Persisted log file should be deleted on Clear", File(tempDir, "snore_log.json").exists())

            val afterClear = SnoreLogRepository(tempDir).load()
            assertTrue(afterClear.detections.isEmpty())
            assertEquals(0, afterClear.totalSnoresDetected)
            assertEquals(0, afterClear.totalAlertsTriggered)
            assertNull(afterClear.lastAlertAudioPath)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
