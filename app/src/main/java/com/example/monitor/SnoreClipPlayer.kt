package com.example.monitor

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Manages playback of saved snore alert WAV recordings via Android MediaPlayer.
 *
 * Uses both MediaPlayer.OnCompletionListener and a Main-Looper completion watchdog so
 * the Play/Stop UI state is guaranteed to revert to idle when playback finishes even on
 * Android audio pipelines where OnCompletionListener is delayed or missed for short WAV files.
 */
class SnoreClipPlayer {
    companion object {
        private const val TAG = "SnoreClipPlayer"
        private const val WATCHDOG_INTERVAL_MS = 150L
        private const val COMPLETION_GRACE_MS = 450L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _playingAudioPath = MutableStateFlow<String?>(null)
    val playingAudioPath: StateFlow<String?> = _playingAudioPath.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var watchdogRunnable: Runnable? = null

    fun togglePlay(filePath: String) {
        if (_playingAudioPath.value == filePath) {
            stop()
            return
        }
        play(filePath)
    }

    fun play(filePath: String) {
        runOnMainThread {
            stopInternal()
            val file = File(filePath)
            if (!file.exists() || file.length() <= 44L) {
                Log.w(TAG, "Audio clip missing or empty: $filePath")
                return@runOnMainThread
            }

            try {
                val player = MediaPlayer().apply {
                    isLooping = false
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    setDataSource(file.absolutePath)
                    setOnCompletionListener { completedPlayer ->
                        mainHandler.post {
                            if (mediaPlayer === completedPlayer) {
                                stopInternal()
                            }
                        }
                    }
                    setOnErrorListener { erroredPlayer, what, extra ->
                        Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                        mainHandler.post {
                            if (mediaPlayer === erroredPlayer) {
                                stopInternal()
                            }
                        }
                        true
                    }
                    prepare()
                }

                val durationMs = player.duration.coerceAtLeast(250).toLong()
                mediaPlayer = player
                _playingAudioPath.value = filePath
                player.start()

                startCompletionWatchdog(
                    activePlayer = player,
                    startedAtMs = System.currentTimeMillis(),
                    expectedDurationMs = durationMs,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to play snore clip: $filePath", e)
                stopInternal()
            }
        }
    }

    fun stop() {
        runOnMainThread {
            stopInternal()
        }
    }

    fun release() {
        stop()
    }

    private fun startCompletionWatchdog(
        activePlayer: MediaPlayer,
        startedAtMs: Long,
        expectedDurationMs: Long,
    ) {
        cancelWatchdog()
        val runnable = object : Runnable {
            override fun run() {
                if (mediaPlayer !== activePlayer) return
                val elapsedMs = System.currentTimeMillis() - startedAtMs
                val stillPlaying = try {
                    activePlayer.isPlaying
                } catch (_: IllegalStateException) {
                    false
                }
                val positionMs = try {
                    activePlayer.currentPosition.toLong()
                } catch (_: IllegalStateException) {
                    expectedDurationMs
                }

                val reachedEnd = !stillPlaying ||
                    (elapsedMs >= expectedDurationMs && positionMs >= expectedDurationMs - 50L) ||
                    elapsedMs >= expectedDurationMs + COMPLETION_GRACE_MS

                if (reachedEnd) {
                    stopInternal()
                } else {
                    mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
                }
            }
        }
        watchdogRunnable = runnable
        mainHandler.postDelayed(runnable, WATCHDOG_INTERVAL_MS)
    }

    private fun cancelWatchdog() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
    }

    private fun stopInternal() {
        cancelWatchdog()
        val current = mediaPlayer
        mediaPlayer = null
        _playingAudioPath.value = null
        if (current != null) {
            try {
                current.setOnCompletionListener(null)
                current.setOnErrorListener(null)
                if (current.isPlaying) {
                    current.stop()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping MediaPlayer", e)
            } finally {
                try {
                    current.release()
                } catch (e: Exception) {
                    Log.w(TAG, "Error releasing MediaPlayer", e)
                }
            }
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
