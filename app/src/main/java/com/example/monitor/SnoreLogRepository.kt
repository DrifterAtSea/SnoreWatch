package com.example.monitor

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Durable device-local persistence for the snore detection log and recorded WAV clips.
 * Writes atomically to app-private storage so log history survives force-stops and restarts,
 * and deletes both the stored log file and all recorded WAV clip files when cleared.
 */
class SnoreLogRepository(private val filesDir: File) {

    constructor(context: Context) : this(context.filesDir)

    companion object {
        private const val TAG = "SnoreLogRepository"
        const val CLIPS_DIR_NAME = "snore_clips"
        private const val LOG_FILE_NAME = "snore_log.json"
        private const val LOG_TEMP_FILE_NAME = "snore_log.json.tmp"
    }

    data class PersistedSnoreLog(
        val detections: List<DetectedSound> = emptyList(),
        val totalSnoresDetected: Int = 0,
        val totalAlertsTriggered: Int = 0,
        val lastAlertTimestampMs: Long? = null,
        val lastAlertAudioPath: String? = null,
        val lastAlertAudioDurationSeconds: Int = 0,
    )

    private val lock = Any()

    val clipsDir: File
        get() = File(filesDir, CLIPS_DIR_NAME)

    private val logFile: File
        get() = File(filesDir, LOG_FILE_NAME)

    private val tempLogFile: File
        get() = File(filesDir, LOG_TEMP_FILE_NAME)

    fun load(): PersistedSnoreLog = synchronized(lock) {
        if (!logFile.exists()) return PersistedSnoreLog()
        return try {
            val raw = logFile.readText()
            if (raw.isBlank()) return PersistedSnoreLog()
            val root = JSONObject(raw)
            val detectionsArray = root.optJSONArray("detections") ?: JSONArray()
            val detections = buildList {
                for (i in 0 until detectionsArray.length()) {
                    val item = detectionsArray.optJSONObject(i) ?: continue
                    val rawPath = item.optString("audioFilePath", "").takeIf { it.isNotBlank() }
                    val validPath = rawPath?.takeIf { File(it).exists() }
                    val avgSoundLevel = if (item.has("averageSoundLevelPercent") &&
                        !item.isNull("averageSoundLevelPercent")
                    ) {
                        item.optInt("averageSoundLevelPercent").coerceIn(
                            SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
                            SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
                        )
                    } else {
                        null
                    }
                    val timestampMs = item.optLong("timestampMs", 0L)
                    val storedDate = item.optString("date", "").takeIf { it.isNotBlank() }
                        ?: SnoreLogTimeFormatter.formatDate(timestampMs)
                    val storedTime = item.optString("time", "").takeIf { it.isNotBlank() }
                        ?: SnoreLogTimeFormatter.formatTime(timestampMs)
                    add(
                        DetectedSound(
                            id = item.optLong("id", (i + 1).toLong()),
                            label = item.optString("label", "Snoring"),
                            confidence = item.optDouble("confidence", 0.0).toFloat(),
                            isSnoring = item.optBoolean("isSnoring", true),
                            isUnknown = item.optBoolean("isUnknown", false),
                            timestampMs = timestampMs,
                            date = storedDate,
                            time = storedTime,
                            triggeredAlert = item.optBoolean("triggeredAlert", false),
                            audioFilePath = validPath,
                            audioDurationSeconds = if (validPath != null) {
                                item.optInt("audioDurationSeconds", 0)
                            } else {
                                0
                            },
                            averageSoundLevelPercent = avgSoundLevel,
                        ),
                    )
                }
            }

            val rawLastAudioPath = root.optString("lastAlertAudioPath", "").takeIf { it.isNotBlank() }
            val validLastAudioPath = rawLastAudioPath?.takeIf { File(it).exists() }
            val lastAlertTimestamp = if (root.has("lastAlertTimestampMs") && !root.isNull("lastAlertTimestampMs")) {
                root.optLong("lastAlertTimestampMs")
            } else {
                null
            }

            PersistedSnoreLog(
                detections = detections,
                totalSnoresDetected = root.optInt("totalSnoresDetected", detections.size),
                totalAlertsTriggered = root.optInt(
                    "totalAlertsTriggered",
                    detections.count { it.triggeredAlert },
                ),
                lastAlertTimestampMs = lastAlertTimestamp,
                lastAlertAudioPath = validLastAudioPath,
                lastAlertAudioDurationSeconds = if (validLastAudioPath != null) {
                    root.optInt("lastAlertAudioDurationSeconds", 0)
                } else {
                    0
                },
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load persisted snore log", e)
            PersistedSnoreLog()
        }
    }

    fun save(snapshot: PersistedSnoreLog) = synchronized(lock) {
        try {
            filesDir.mkdirs()
            val detectionsArray = JSONArray()
            snapshot.detections.forEach { sound ->
                val obj = JSONObject().apply {
                    put("id", sound.id)
                    put("label", sound.label)
                    put("confidence", sound.confidence.toDouble())
                    put("isSnoring", sound.isSnoring)
                    put("isUnknown", sound.isUnknown)
                    put("timestampMs", sound.timestampMs)
                    put("date", sound.date)
                    put("time", sound.time)
                    put("triggeredAlert", sound.triggeredAlert)
                    if (!sound.audioFilePath.isNullOrBlank()) {
                        put("audioFilePath", sound.audioFilePath)
                        put("audioDurationSeconds", sound.audioDurationSeconds)
                    }
                    if (sound.averageSoundLevelPercent != null) {
                        put("averageSoundLevelPercent", sound.averageSoundLevelPercent)
                    }
                }
                detectionsArray.put(obj)
            }

            val root = JSONObject().apply {
                put("detections", detectionsArray)
                put("totalSnoresDetected", snapshot.totalSnoresDetected)
                put("totalAlertsTriggered", snapshot.totalAlertsTriggered)
                if (snapshot.lastAlertTimestampMs != null) {
                    put("lastAlertTimestampMs", snapshot.lastAlertTimestampMs)
                } else {
                    put("lastAlertTimestampMs", JSONObject.NULL)
                }
                if (!snapshot.lastAlertAudioPath.isNullOrBlank()) {
                    put("lastAlertAudioPath", snapshot.lastAlertAudioPath)
                    put("lastAlertAudioDurationSeconds", snapshot.lastAlertAudioDurationSeconds)
                }
            }

            tempLogFile.writeText(root.toString())
            if (logFile.exists()) {
                logFile.delete()
            }
            if (!tempLogFile.renameTo(logFile)) {
                logFile.writeText(root.toString())
                tempLogFile.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save snore log", e)
        }
    }

    /**
     * Deletes all persisted log data AND all recorded snore audio clip files from disk.
     */
    fun clearAll(referencedPaths: Collection<String> = emptyList()) = synchronized(lock) {
        try {
            // Collect any audio paths from the persisted log before deleting it
            val persistedPaths = if (logFile.exists()) {
                val loaded = load()
                buildList {
                    loaded.detections.mapNotNullTo(this) { it.audioFilePath }
                    loaded.lastAlertAudioPath?.let { add(it) }
                }
            } else {
                emptyList()
            }

            (referencedPaths + persistedPaths).forEach { path ->
                runCatching { File(path).delete() }
            }

            if (clipsDir.exists()) {
                clipsDir.listFiles()?.forEach { file ->
                    runCatching { file.delete() }
                }
            }

            if (tempLogFile.exists()) {
                tempLogFile.delete()
            }
            if (logFile.exists()) {
                logFile.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear snore log and audio files", e)
        }
    }
}
