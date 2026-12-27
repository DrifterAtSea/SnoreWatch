package com.example.monitor

import android.content.Context
import android.media.AudioRecord
import android.util.Log
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.task.audio.classifier.AudioClassifier
import org.tensorflow.lite.task.core.BaseOptions
import kotlin.math.sqrt

/**
 * Real-time YAMNet audio classifier powered by TensorFlow Lite Audio Task Library.
 */
class YamnetAudioClassifier(private val context: Context) {

    companion object {
        private const val TAG = "YamnetAudioClassifier"
        const val MODEL_ASSET_NAME = "yamnet.tflite"
        private const val MAX_RESULTS = 3
        private const val SCORE_THRESHOLD = 0.25f
        private const val SNORE_PROMOTION_THRESHOLD = 0.28f
        private const val NUM_THREADS = 2
    }

    data class ClassificationSample(
        val label: String,
        val confidence: Float,
        val isSnoring: Boolean,
        val isUnknown: Boolean,
        val secondary: List<Pair<String, Float>>,
        val audioLevel: Float,
    )

    private var classifier: AudioClassifier? = null
    private var tensorAudio: TensorAudio? = null
    private var audioRecord: AudioRecord? = null

    fun start() {
        stop()

        val baseOptions = BaseOptions.builder()
            .setNumThreads(NUM_THREADS)
            .build()

        val options = AudioClassifier.AudioClassifierOptions.builder()
            .setBaseOptions(baseOptions)
            .setMaxResults(MAX_RESULTS)
            .setScoreThreshold(SCORE_THRESHOLD)
            .build()

        val audioClassifier = AudioClassifier.createFromFileAndOptions(
            context,
            MODEL_ASSET_NAME,
            options,
        )

        val inputTensor = audioClassifier.createInputTensorAudio()
        val recorder = audioClassifier.createAudioRecord()
        recorder.startRecording()

        classifier = audioClassifier
        tensorAudio = inputTensor
        audioRecord = recorder
    }

    fun classifyLatest(): ClassificationSample {
        val activeClassifier = classifier
            ?: error("YamnetAudioClassifier is not started")
        val activeTensor = tensorAudio
            ?: error("TensorAudio buffer is not initialized")
        val activeRecorder = audioRecord
            ?: error("AudioRecord is not initialized")

        activeTensor.load(activeRecorder)
        val audioLevel = computeNormalizedRms(activeTensor)

        val outputs = activeClassifier.classify(activeTensor)
        val categories = outputs
            .firstOrNull()
            ?.categories
            .orEmpty()
            .filter { it.score >= SCORE_THRESHOLD }
            .sortedByDescending { it.score }

        if (categories.isEmpty()) {
            return ClassificationSample(
                label = SnoreMonitorDefaults.UNKNOWN_SOUND_LABEL,
                confidence = 0f,
                isSnoring = false,
                isUnknown = true,
                secondary = emptyList(),
                audioLevel = audioLevel,
            )
        }

        val labeled = categories.map { category ->
            val resolvedName = category.displayName.takeIf { !it.isNullOrBlank() }
                ?: category.label.orEmpty()
            resolvedName to category.score
        }.filter { it.first.isNotBlank() }

        if (labeled.isEmpty()) {
            return ClassificationSample(
                label = SnoreMonitorDefaults.UNKNOWN_SOUND_LABEL,
                confidence = 0f,
                isSnoring = false,
                isUnknown = true,
                secondary = emptyList(),
                audioLevel = audioLevel,
            )
        }

        // If YAMNet recognizes "Snoring" strongly in top candidates, prioritize it so
        // snoring overlapping with ambient breathing is reliably caught.
        val snoreCandidate = labeled.firstOrNull { (name, score) ->
            isSnoringLabel(name) && score >= SNORE_PROMOTION_THRESHOLD
        }

        val primary = snoreCandidate ?: labeled.first()
        val secondary = labeled.filter { it.first != primary.first }.take(2)
        val isSnoring = isSnoringLabel(primary.first)

        return ClassificationSample(
            label = primary.first,
            confidence = primary.second,
            isSnoring = isSnoring,
            isUnknown = false,
            secondary = secondary,
            audioLevel = audioLevel,
        )
    }

    fun stop() {
        try {
            audioRecord?.let { record ->
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
                record.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping AudioRecord", e)
        } finally {
            audioRecord = null
        }

        try {
            classifier?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing AudioClassifier", e)
        } finally {
            classifier = null
            tensorAudio = null
        }
    }

    private fun isSnoringLabel(label: String): Boolean {
        return label.equals("Snoring", ignoreCase = true) ||
            label.contains("snoring", ignoreCase = true)
    }

    private fun computeNormalizedRms(tensorAudio: TensorAudio): Float {
        return try {
            val samples = tensorAudio.tensorBuffer.floatArray
            if (samples.isEmpty()) return 0.05f
            var sumSq = 0.0
            val step = (samples.size / 512).coerceAtLeast(1)
            var count = 0
            var i = 0
            while (i < samples.size) {
                val sample = samples[i].toDouble()
                sumSq += sample * sample
                count++
                i += step
            }
            val rms = sqrt(sumSq / count.coerceAtLeast(1)).toFloat()
            // Boost subtle room audio into an expressive 0.06..1.0 visual range
            (rms * 6.5f).coerceIn(0.06f, 1f)
        } catch (e: Exception) {
            0.08f
        }
    }
}
