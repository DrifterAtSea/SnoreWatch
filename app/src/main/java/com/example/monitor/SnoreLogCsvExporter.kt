package com.example.monitor

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Exports all retained snore/breathing detection log entries to `snoring-log.csv` in RFC-4180 CSV
 * format with a header row. On Android 10+ (API 29+), writes directly to Android's public Download
 * folder via MediaStore.Downloads (zero storage permissions required) and overwrites any existing
 * `snoring-log.csv` file in place.
 */
object SnoreLogCsvExporter {
    private const val TAG = "SnoreLogCsvExporter"
    const val EXPORT_FILE_NAME = "snoring-log.csv"
    const val CSV_MIME_TYPE = "text/csv"
    const val CSV_HEADER =
        "date_time,sound,confidence_percent,average_sound_level_percent,alert_triggered,audio_clip"

    data class ExportResult(
        val success: Boolean,
        val entryCount: Int,
        val destinationDescription: String,
        val filePathOrUri: String? = null,
        val errorMessage: String? = null,
    )

    fun buildCsvContent(detections: List<DetectedSound>): String {
        val chronological = detections.sortedWith(
            compareBy<DetectedSound>({ it.timestampMs }, { it.id }),
        )
        return buildString {
            append(CSV_HEADER)
            append('\n')
            chronological.forEach { entry ->
                val date = entry.date.ifBlank {
                    SnoreLogTimeFormatter.formatDate(entry.timestampMs)
                }
                val time = entry.time.ifBlank {
                    SnoreLogTimeFormatter.formatTime(entry.timestampMs)
                }
                val dateTime = "$date $time"
                val confidencePercent = (entry.confidence * 100f).roundToInt().coerceIn(0, 100)
                val avgSoundLevel = entry.averageSoundLevelPercent?.toString().orEmpty()
                val clipName = entry.audioFilePath?.let { File(it).name }.orEmpty()

                append(escapeCsvField(dateTime))
                append(',')
                append(escapeCsvField(entry.label))
                append(',')
                append(confidencePercent)
                append(',')
                append(avgSoundLevel)
                append(',')
                append(entry.triggeredAlert)
                append(',')
                append(escapeCsvField(clipName))
                append('\n')
            }
        }
    }

    fun exportToDownloads(
        context: Context,
        detections: List<DetectedSound>,
    ): ExportResult {
        val csvBytes = buildCsvContent(detections).toByteArray(Charsets.UTF_8)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val mediaStoreResult = exportViaMediaStoreDownloads(context, csvBytes, detections.size)
            if (mediaStoreResult != null) {
                return mediaStoreResult
            }
        } else {
            val legacyPublicResult = exportViaLegacyPublicDownloads(csvBytes, detections.size)
            if (legacyPublicResult != null) {
                return legacyPublicResult
            }
        }

        return exportToAppDownloadsFallback(context, csvBytes, detections.size)
    }

    fun exportToFile(
        targetFile: File,
        detections: List<DetectedSound>,
    ): ExportResult {
        return try {
            targetFile.parentFile?.mkdirs()
            val csvBytes = buildCsvContent(detections).toByteArray(Charsets.UTF_8)
            targetFile.writeBytes(csvBytes)
            ExportResult(
                success = true,
                entryCount = detections.size,
                destinationDescription = targetFile.absolutePath,
                filePathOrUri = targetFile.absolutePath,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export CSV to ${targetFile.absolutePath}", e)
            ExportResult(
                success = false,
                entryCount = detections.size,
                destinationDescription = targetFile.absolutePath,
                errorMessage = e.localizedMessage ?: "Failed to write $EXPORT_FILE_NAME",
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun exportViaMediaStoreDownloads(
        context: Context,
        csvBytes: ByteArray,
        entryCount: Int,
    ): ExportResult? {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        return try {
            val existingUri = findExistingDownloadUri(context, collection)
            if (existingUri != null) {
                val overwritten = runCatching {
                    openTruncatingOutputStream(resolver, existingUri)?.use { out ->
                        out.write(csvBytes)
                        out.flush()
                    } ?: throw IllegalStateException("Null OutputStream for existing download URI")
                }.isSuccess

                if (overwritten) {
                    runCatching {
                        val updateValues = ContentValues().apply {
                            put(MediaStore.MediaColumns.MIME_TYPE, CSV_MIME_TYPE)
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        resolver.update(existingUri, updateValues, null, null)
                    }
                    return ExportResult(
                        success = true,
                        entryCount = entryCount,
                        destinationDescription = "Download/$EXPORT_FILE_NAME",
                        filePathOrUri = existingUri.toString(),
                    )
                }

                // If in-place overwrite wasn't allowed (e.g., stale entry), attempt to delete before inserting fresh
                runCatching { resolver.delete(existingUri, null, null) }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, EXPORT_FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, CSV_MIME_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val insertedUri = resolver.insert(collection, values) ?: return null
            try {
                openTruncatingOutputStream(resolver, insertedUri)?.use { out ->
                    out.write(csvBytes)
                    out.flush()
                } ?: throw IllegalStateException("Null OutputStream for inserted download URI")

                val publishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, publishValues, null, null)

                ExportResult(
                    success = true,
                    entryCount = entryCount,
                    destinationDescription = "Download/$EXPORT_FILE_NAME",
                    filePathOrUri = insertedUri.toString(),
                )
            } catch (e: Exception) {
                runCatching { resolver.delete(insertedUri, null, null) }
                Log.w(TAG, "MediaStore download write failed, falling back to app downloads directory", e)
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore Downloads export failed, falling back to app downloads directory", e)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun findExistingDownloadUri(context: Context, collection: Uri): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection =
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (" +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        val selectionArgs = arrayOf(
            EXPORT_FILE_NAME,
            "${Environment.DIRECTORY_DOWNLOADS}/",
            Environment.DIRECTORY_DOWNLOADS,
        )
        return runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    if (idIdx >= 0) {
                        ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun openTruncatingOutputStream(
        resolver: android.content.ContentResolver,
        uri: Uri,
    ): OutputStream? {
        return try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        }
    }

    @Suppress("DEPRECATION")
    private fun exportViaLegacyPublicDownloads(
        csvBytes: ByteArray,
        entryCount: Int,
    ): ExportResult? {
        return try {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS,
            )
            if (publicDownloads != null && (publicDownloads.exists() || publicDownloads.mkdirs())) {
                val targetFile = File(publicDownloads, EXPORT_FILE_NAME)
                targetFile.writeBytes(csvBytes)
                ExportResult(
                    success = true,
                    entryCount = entryCount,
                    destinationDescription = "Download/$EXPORT_FILE_NAME",
                    filePathOrUri = targetFile.absolutePath,
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Legacy public Downloads export unavailable; using app downloads folder", e)
            null
        }
    }

    private fun exportToAppDownloadsFallback(
        context: Context,
        csvBytes: ByteArray,
        entryCount: Int,
    ): ExportResult {
        return try {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            dir.mkdirs()
            val targetFile = File(dir, EXPORT_FILE_NAME)
            targetFile.writeBytes(csvBytes)
            ExportResult(
                success = true,
                entryCount = entryCount,
                destinationDescription = "${dir.name}/$EXPORT_FILE_NAME",
                filePathOrUri = targetFile.absolutePath,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export snoring-log.csv", e)
            ExportResult(
                success = false,
                entryCount = entryCount,
                destinationDescription = EXPORT_FILE_NAME,
                errorMessage = e.localizedMessage ?: "Unable to export $EXPORT_FILE_NAME",
            )
        }
    }

    internal fun escapeCsvField(value: String): String {
        val needsQuotes = value.contains(',') ||
            value.contains('"') ||
            value.contains('\n') ||
            value.contains('\r')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
