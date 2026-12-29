package com.example.monitor

import android.content.Context
import android.media.AudioRecord
import android.util.Log
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.task.audio.classifier.AudioClassifier
import org.tensorflow.lite.task.core.BaseOptions
import java.io.File
import kotlin.math.log10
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
        private const val MIN_DBFS = -60.0
        private const val MAX_DBFS = 0.0

        /**
         * Maps normalized PCM float samples ([-1.0, 1.0]) to a 1%..100% sound level using a
         * logarithmic dBFS scale where 1% corresponds to the lowest measurable level (-60 dBFS
         * or quieter) and 100% corresponds to maximum full-scale digital level (0 dBFS).
         */
        fun computeSoundLevelPercent(
            samples: FloatArray,
            startIndex: Int = 0,
            count: Int = samples.size - startIndex,
        ): Float {
            if (samples.isEmpty() || count <= 0) return 1f
            val safeStart = startIndex.coerceIn(0, samples.size)
            val safeEnd = (safeStart + count).coerceAtMost(samples.size)
            val sampleCount = safeEnd - safeStart
            if (sampleCount <= 0) return 1f

            var sumSq = 0.0
            var i = safeStart
            while (i < safeEnd) {
                val sample = samples[i].toDouble()
                sumSq += sample * sample
                i++
            }
            val rms = sqrt(sumSq / sampleCount)
            if (rms <= 1e-6) return 1f

            val dbfs = (20.0 * log10(rms)).coerceIn(MIN_DBFS, MAX_DBFS)
            val normalized = ((dbfs - MIN_DBFS) / (MAX_DBFS - MIN_DBFS)).coerceIn(0.0, 1.0)
            return (1.0 + normalized * 99.0).toFloat().coerceIn(1f, 100f)
        }
    }

    data class ClassificationSample(
        val label: String,
        val confidence: Float,
        val isSnoring: Boolean,
        val isUnknown: Boolean,
        val secondary: List<Pair<String, Float>>,
        val audioLevel: Float,
        val soundLevelPercent: Float,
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
        val soundLevelPercent = if (loadedValues > 0 && bufferSamples.isNotEmpty()) {
            val newSampleCount = loadedValues.coerceAtMost(bufferSamples.size)
            val startIndex = bufferSamples.size - newSampleCount
            audioRingBuffer?.appendFloatSamples(
                samples = bufferSamples,
                startIndex = startIndex,
                count = newSampleCount,
            )
            computeSoundLevelPercent(
                samples = bufferSamples,
                startIndex = startIndex,
                count = newSampleCount,
            )
        } else {
            computeSoundLevelPercent(bufferSamples)
        }

        val audioLevel = (soundLevelPercent / 100f).coerceIn(0.06f, 1f)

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
                soundLevelPercent = soundLevelPercent,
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
                soundLevelPercent = soundLevelPercent,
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
            soundLevelPercent = soundLevelPercent,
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
}
