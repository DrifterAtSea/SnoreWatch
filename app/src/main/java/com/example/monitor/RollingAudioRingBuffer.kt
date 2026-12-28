package com.example.monitor

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Fixed-capacity circular buffer holding 16-bit mono/interleaved PCM audio samples
 * so the most recent N seconds (up to the Detection Window maximum of 30s) can be
 * snapshotted instantaneously when a snore alert triggers.
 */
class RollingAudioRingBuffer(private val maxSamples: Int) {
    init {
        require(maxSamples > 0) { "maxSamples must be positive" }
    }

    private val buffer = ShortArray(maxSamples)
    private var writeIndex = 0
    private var totalWritten = 0

    @Synchronized
    fun appendFloatSamples(samples: FloatArray, startIndex: Int = 0, count: Int = samples.size - startIndex) {
        if (count <= 0 || samples.isEmpty()) return
        val safeStart = startIndex.coerceIn(0, samples.size)
        val safeEnd = (safeStart + count).coerceAtMost(samples.size)

        for (i in safeStart until safeEnd) {
            val clamped = samples[i].coerceIn(-1f, 1f)
            val pcm16 = (clamped * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            buffer[writeIndex] = pcm16
            writeIndex = (writeIndex + 1) % maxSamples
            if (totalWritten < maxSamples) {
                totalWritten++
            }
        }
    }

    @Synchronized
    fun snapshotLastSamples(requestedSamples: Int): ShortArray {
        val available = totalWritten.coerceAtMost(requestedSamples.coerceAtLeast(0))
        if (available == 0) return ShortArray(0)

        val result = ShortArray(available)
        var readIndex = (writeIndex - available + maxSamples) % maxSamples
        for (i in 0 until available) {
            result[i] = buffer[readIndex]
            readIndex = (readIndex + 1) % maxSamples
        }
        return result
    }

    @Synchronized
    fun snapshotLastSeconds(seconds: Int, sampleRate: Int, channels: Int = 1): ShortArray {
        val requested = (seconds.coerceAtLeast(1).toLong() * sampleRate * channels)
            .coerceAtMost(maxSamples.toLong())
            .toInt()
        return snapshotLastSamples(requested)
    }

    @Synchronized
    fun clear() {
        writeIndex = 0
        totalWritten = 0
    }
}

/**
 * Writes standard uncompressed 16-bit PCM WAV files playable by Android MediaPlayer.
 */
object WavFileWriter {
    private const val BITS_PER_SAMPLE = 16
    private const val WAV_HEADER_SIZE = 44

    fun writePcm16Wav(
        outputFile: File,
        pcmSamples: ShortArray,
        sampleRate: Int,
        channels: Int = 1,
    ): Boolean {
        if (pcmSamples.isEmpty() || sampleRate <= 0 || channels <= 0) return false
        outputFile.parentFile?.mkdirs()

        val dataSizeBytes = pcmSamples.size * 2
        val riffChunkSize = 36 + dataSizeBytes
        val byteRate = sampleRate * channels * (BITS_PER_SAMPLE / 8)
        val blockAlign = channels * (BITS_PER_SAMPLE / 8)

        BufferedOutputStream(FileOutputStream(outputFile)).use { out ->
            // RIFF header
            out.write(byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte()))
            writeIntLE(out, riffChunkSize)
            out.write(byteArrayOf('W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte()))

            // fmt sub-chunk
            out.write(byteArrayOf('f'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte(), ' '.code.toByte()))
            writeIntLE(out, 16) // PCM sub-chunk size
            writeShortLE(out, 1) // AudioFormat = 1 (PCM)
            writeShortLE(out, channels)
            writeIntLE(out, sampleRate)
            writeIntLE(out, byteRate)
            writeShortLE(out, blockAlign)
            writeShortLE(out, BITS_PER_SAMPLE)

            // data sub-chunk
            out.write(byteArrayOf('d'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte()))
            writeIntLE(out, dataSizeBytes)

            val pcmBytes = ByteArray(dataSizeBytes)
            var byteOffset = 0
            for (sample in pcmSamples) {
                val value = sample.toInt()
                pcmBytes[byteOffset++] = (value and 0xFF).toByte()
                pcmBytes[byteOffset++] = ((value ushr 8) and 0xFF).toByte()
            }
            out.write(pcmBytes)
            out.flush()
        }
        return outputFile.exists() && outputFile.length() == (WAV_HEADER_SIZE + dataSizeBytes).toLong()
    }

    private fun writeIntLE(out: BufferedOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun writeShortLE(out: BufferedOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
