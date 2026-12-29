package com.example.monitor

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.example.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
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
                    averageSoundLevelPercent = 67,
                ),
                DetectedSound(
                    id = 1L,
                    label = "Breathing",
                    confidence = 0.84f,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = 1_000L,
                    triggeredAlert = false,
                    averageSoundLevelPercent = 54,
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
            assertEquals(67, reloaded.detections[0].averageSoundLevelPercent)
            assertEquals(54, reloaded.detections[1].averageSoundLevelPercent)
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

    @Test
    fun `snore log repository retains all entries beyond 100 across restarts`() {
        val tempDir = Files.createTempDirectory("snore_repo_unlimited_").toFile()
        try {
            val repo = SnoreLogRepository(tempDir)
            val entries = (1..150).map { i ->
                DetectedSound(
                    id = i.toLong(),
                    label = if (i % 2 == 0) "Breathing" else "Snoring",
                    confidence = 0.85f,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = i * 4_000L,
                    triggeredAlert = i % 5 == 0,
                    averageSoundLevelPercent = 58,
                )
            }

            repo.save(
                SnoreLogRepository.PersistedSnoreLog(
                    detections = entries,
                    totalSnoresDetected = entries.size,
                    totalAlertsTriggered = entries.count { it.triggeredAlert },
                ),
            )

            val reloaded = SnoreLogRepository(tempDir).load()
            assertEquals(150, reloaded.detections.size)
            assertEquals(150, reloaded.totalSnoresDetected)
            assertEquals(30, reloaded.totalAlertsTriggered)
            assertEquals(1L, reloaded.detections.first().id)
            assertEquals(150L, reloaded.detections.last().id)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `stopping alert deletes the alert notification from Android status bar`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadowManager = Shadows.shadowOf(notificationManager)

        SnoreAlertNotifier(context).ensureChannelsCreated()
        val alertNotification = NotificationCompat.Builder(context, SnoreAlertNotifier.CHANNEL_ALERTS_ID)
            .setSmallIcon(R.drawable.ic_stat_snorewatch)
            .setContentTitle("Snoring / Breathing Detected")
            .setContentText("Alert active")
            .build()

        notificationManager.notify(SnoreAlertNotifier.ALERT_NOTIFICATION_ID, alertNotification)
        assertTrue(
            shadowManager.allNotifications.isNotEmpty(),
        )

        SnoreAlertController.stopAlert(context, notifyDismissed = false)

        assertNull(shadowManager.getNotification(SnoreAlertNotifier.ALERT_NOTIFICATION_ID))
    }
}
