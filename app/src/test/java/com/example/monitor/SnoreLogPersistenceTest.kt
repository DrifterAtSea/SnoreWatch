package com.example.monitor

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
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

    @Test
    fun `alert playback uses full device alarm headroom and restores original global alarm volume on stop`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioManager = context.getSystemService(AudioManager::class.java)
        val maxAlarmVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val halfAlarmVolume = (maxAlarmVolume / 2).coerceAtLeast(1)

        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, halfAlarmVolume, 0)
        assertEquals(halfAlarmVolume, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))

        // Trigger alert at 100 -> STREAM_ALARM is temporarily raised to max so 100 reaches true device maximum
        SnoreAlertController.startLoopingAlert(context, alertVolumePercent = 100)
        assertEquals(maxAlarmVolume, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))

        // Stop Alert -> STREAM_ALARM is immediately restored to user's original 50% setting
        SnoreAlertController.stopAlert(context, notifyDismissed = false)
        assertEquals(halfAlarmVolume, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    @Test
    fun `snore log persists explicit yyyy-MM-dd date and time and exports overwriting snoring-log csv`() {
        val tempDir = Files.createTempDirectory("snore_csv_test_").toFile()
        try {
            val repo = SnoreLogRepository(tempDir)
            val clipFile = File(repo.clipsDir, "snore_alert_2.wav")
            WavFileWriter.writePcm16Wav(
                outputFile = clipFile,
                pcmSamples = shortArrayOf(120, 240, 360),
                sampleRate = 16_000,
                channels = 1,
            )
            val entries = listOf(
                DetectedSound(
                    id = 2L,
                    label = "Snoring",
                    confidence = 0.91f,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = 1_798_600_522_000L,
                    date = "2026-12-30",
                    time = "03:15:22",
                    triggeredAlert = true,
                    audioFilePath = clipFile.absolutePath,
                    audioDurationSeconds = 10,
                    averageSoundLevelPercent = 72,
                ),
                DetectedSound(
                    id = 1L,
                    label = "Breathing",
                    confidence = 0.83f,
                    isSnoring = true,
                    isUnknown = false,
                    timestampMs = 1_798_600_500_000L,
                    date = "2026-12-30",
                    time = "03:15:00",
                    triggeredAlert = false,
                    averageSoundLevelPercent = 56,
                ),
            )

            repo.save(
                SnoreLogRepository.PersistedSnoreLog(
                    detections = entries,
                    totalSnoresDetected = 2,
                    totalAlertsTriggered = 1,
                ),
            )

            val reloaded = SnoreLogRepository(tempDir).load()
            assertEquals("2026-12-30", reloaded.detections[0].date)
            assertEquals("03:15:22", reloaded.detections[0].time)
            assertEquals("2026-12-30", reloaded.detections[1].date)
            assertEquals("03:15:00", reloaded.detections[1].time)

            val targetCsv = File(tempDir, SnoreLogCsvExporter.EXPORT_FILE_NAME)
            val firstExport = SnoreLogCsvExporter.exportToFile(targetCsv, reloaded.detections)
            assertTrue(firstExport.success)
            assertEquals(2, firstExport.entryCount)

            val firstLines = targetCsv.readLines()
            assertEquals(3, firstLines.size)
            assertEquals(
                "date_time,sound,confidence_percent,average_sound_level_percent,alert_triggered,audio_clip",
                firstLines[0],
            )
            // Sorted chronologically (oldest first) with combined date_time and average sound level
            assertEquals("2026-12-30 03:15:00,Breathing,83,56,false,", firstLines[1])
            assertEquals("2026-12-30 03:15:22,Snoring,91,72,true,snore_alert_2.wav", firstLines[2])

            // Export again with fewer rows -> must cleanly overwrite without trailing stale lines
            val secondExport = SnoreLogCsvExporter.exportToFile(
                targetCsv,
                listOf(reloaded.detections[1]),
            )
            assertTrue(secondExport.success)
            val overwrittenLines = targetCsv.readLines()
            assertEquals(2, overwrittenLines.size)
            assertEquals(SnoreLogCsvExporter.CSV_HEADER, overwrittenLines[0])
            assertEquals("2026-12-30 03:15:00,Breathing,83,56,false,", overwrittenLines[1])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `exportToDownloads writes and overwrites snoring-log csv without errors`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val firstBatch = listOf(
            DetectedSound(
                id = 1L,
                label = "Snoring",
                confidence = 0.88f,
                isSnoring = true,
                isUnknown = false,
                timestampMs = 1_798_600_500_000L,
                date = "2026-12-30",
                time = "01:05:00",
                triggeredAlert = true,
                averageSoundLevelPercent = 65,
            ),
        )

        val result1 = SnoreLogCsvExporter.exportToDownloads(context, firstBatch)
        assertTrue("First export should succeed: ${result1.errorMessage}", result1.success)
        assertEquals(1, result1.entryCount)

        val secondBatch = firstBatch + DetectedSound(
            id = 2L,
            label = "Breathing",
            confidence = 0.82f,
            isSnoring = true,
            isUnknown = false,
            timestampMs = 1_798_600_510_000L,
            date = "2026-12-30",
            time = "01:05:10",
            triggeredAlert = false,
            averageSoundLevelPercent = 55,
        )

        val result2 = SnoreLogCsvExporter.exportToDownloads(context, secondBatch)
        assertTrue("Overwrite export should succeed: ${result2.errorMessage}", result2.success)
        assertEquals(2, result2.entryCount)
    }

    @Test
    fun `disabling notifications keeps snore counting and silent logging without alerting`() {
        SnoreMonitorStateHolder.clearRecentDetections()
        SnoreMonitorStateHolder.setLoggingEnabled(true)
        val silentConfig = MonitorConfig(
            consecutiveSnoresRequired = 2,
            timeWindowSeconds = 10,
            minSnoreConfidencePercent = 80,
            minSoundLevelPercent = 50,
            notificationsEnabled = false,
        )
        SnoreMonitorStateHolder.updateConfig(silentConfig)

        val engine = SnoreAlertEngine()
        // Episode 1: valid snore
        engine.evaluate("Snoring", 0.88f, true, false, 65f, 1_000L, silentConfig)
        val eval1 = engine.evaluate("Silence", 0.90f, false, false, 10f, 1_500L, silentConfig)
        assertTrue(eval1.isNewSnoreEvent)
        assertFalse(eval1.shouldTriggerAlert)

        // Episode 2: valid breathing within window reaches trigger count
        engine.evaluate("Breathing", 0.86f, true, false, 62f, 3_500L, silentConfig)
        val eval2 = engine.evaluate("Silence", 0.90f, false, false, 10f, 4_000L, silentConfig)
        assertTrue(eval2.isNewSnoreEvent)
        assertTrue(eval2.shouldTriggerAlert)

        // Because notificationsEnabled == false, alertNotificationTriggered is false
        val alertNotificationTriggered = eval2.shouldTriggerAlert && silentConfig.notificationsEnabled
        assertFalse(alertNotificationTriggered)

        SnoreMonitorStateHolder.onClassificationResult(
            label = eval2.eventLabel,
            confidence = eval2.eventConfidence,
            isSnoring = true,
            isNewSnoreEvent = eval2.isNewSnoreEvent,
            isUnknown = false,
            secondary = emptyList(),
            audioLevel = 0.6f,
            soundLevelPercent = 62,
            consecutiveSnoreCount = eval2.currentStreak,
            triggeredAlert = alertNotificationTriggered,
            cooldownRemainingMs = eval2.cooldownRemainingMs,
            timestampMs = 4_000L,
            audioFilePath = "/tmp/silent_clip.wav",
            audioDurationSeconds = 10,
            eventLabel = eval2.eventLabel,
            eventConfidence = eval2.eventConfidence,
            eventAverageSoundLevelPercent = eval2.eventAverageSoundLevelPercent,
            eventTimestampMs = eval2.eventTimestampMs,
        )

        val state = SnoreMonitorStateHolder.state.value
        assertEquals(1, state.totalSnoresDetected)
        assertEquals(0, state.totalAlertsTriggered)
        assertEquals(1, state.recentDetections.size)
        assertFalse(state.recentDetections.first().triggeredAlert)
        assertEquals("/tmp/silent_clip.wav", state.recentDetections.first().audioFilePath)
        assertTrue(
            "Date should use yyyy-MM-dd format",
            Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(state.recentDetections.first().date),
        )
        assertTrue(
            "Time should use HH:mm:ss format",
            Regex("^\\d{2}:\\d{2}:\\d{2}$").matches(state.recentDetections.first().time),
        )
    }
}
