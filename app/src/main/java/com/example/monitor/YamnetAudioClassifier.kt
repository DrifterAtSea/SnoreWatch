package com.example.monitor

import android.content.Context
import android.media.AudioRecord
import android.util.Log
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.task.audio.classifier.AudioClassifier
import org.tensorflow.lite.task.core.BaseOptions
import java.io.File
import kotlin.math.sqrt

/**
 * Real-time YAMNet audio classifier powered by TensorFlow Lite Audio Task Library.
 * Also maintains a rolling PCM ring buffer of the exact microphone samples read for
 * YAMNet so triggered snore alerts can export the Detection Window audio to a WAV file.
 */
class YamnetAudioClassifier(private val context: Context) {

    companion object {
        private const val TAG = "YamnetAudioClassifier"
        const val MODEL_ASSET_NAME = "yamnet.tflite"
        private const val MAX_RESULTS = 3
        private const val SCORE_THRESHOLD = 0.25f
        private const val NUM_THREADS = 2
        private const val DEFAULT_SAMPLE_RATE = 16_000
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
    private var sampleRate: Int = DEFAULT_SAMPLE_RATE
    private var channelCount: Int = 1
    private var audioRingBuffer: RollingAudioRingBuffer? = null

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

        val format = inputTensor.format
        val resolvedSampleRate = format.sampleRate.takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE
        val resolvedChannels = format.channels.takeIf { it > 0 } ?: 1
        val maxBufferSamples =
            SnoreMonitorDefaults.MAX_TIME_WINDOW_SECONDS * resolvedSampleRate * resolvedChannels

        sampleRate = resolvedSampleRate
        channelCount = resolvedChannels
        audioRingBuffer = RollingAudioRingBuffer(maxBufferSamples)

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

        val loadedValues = activeTensor.load(activeRecorder)
        val bufferSamples = readTensorSamples(activeTensor)
        if (loadedValues > 0 && bufferSamples.isNotEmpty()) {
            val newSampleCount = loadedValues.coerceAtMost(bufferSamples.size)
            val startIndex = bufferSamples.size - newSampleCount
            audioRingBuffer?.appendFloatSamples(
                samples = bufferSamples,
                startIndex = startIndex,
                count = newSampleCount,
            )
        }

        val audioLevel = computeNormalizedRms(bufferSamples)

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

        val primary = labeled.first()
        val secondary = labeled.drop(1).take(2)
        val isTargetSound = isSnoringOrBreathingLabel(primary.first)

        return ClassificationSample(
            label = primary.first,
            confidence = primary.second,
            isSnoring = isTargetSound,
            isUnknown = false,
            secondary = secondary,
            audioLevel = audioLevel,
        )
    }

    /**
     * Exports the audio sampled over the last [windowSeconds] into a 16-bit PCM WAV file.
     * Returns the actual recorded duration in seconds (at least 1s), or 0 if no audio was saved.
     */
    fun saveRecentAudioToWav(windowSeconds: Int, outputFile: File): Int {
        val ringBuffer = audioRingBuffer ?: return 0
        val pcmSamples = ringBuffer.snapshotLastSeconds(
            seconds = windowSeconds,
            sampleRate = sampleRate,
            channels = channelCount,
        )
        if (pcmSamples.isEmpty()) return 0

        return try {
            val written = WavFileWriter.writePcm16Wav(
                outputFile = outputFile,
                pcmSamples = pcmSamples,
                sampleRate = sampleRate,
                channels = channelCount,
            )
            if (!written) return 0
            val actualSeconds =
                (pcmSamples.size.toFloat() / (sampleRate * channelCount)).coerceAtLeast(1f)
            actualSeconds.toInt().coerceIn(1, windowSeconds.coerceAtLeast(1))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save snore audio WAV to ${outputFile.absolutePath}", e)
            0
        }
    }

    fun clearAudioBuffer() {
        audioRingBuffer?.clear()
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
            audioRingBuffer?.clear()
            audioRingBuffer = null
        }
    }

    private fun isSnoringOrBreathingLabel(label: String): Boolean {
        return label.equals("Snoring", ignoreCase = true) ||
            label.contains("snoring", ignoreCase = true) ||
            label.equals("Breathing", ignoreCase = true)
    }

    private fun readTensorSamples(tensorAudio: TensorAudio): FloatArray {
        return try {
            tensorAudio.tensorBuffer.floatArray
        } catch (e: Exception) {
            FloatArray(0)
        }
    }

    private fun computeNormalizedRms(samples: FloatArray): Float {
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
        return (rms * 6.5f).coerceIn(0.06f, 1f)
    }
}
