package com.example.monitor

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Manages playback of saved snore alert WAV recordings via Android MediaPlayer.
 */
class SnoreClipPlayer {
    companion object {
        private const val TAG = "SnoreClipPlayer"
    }

    private val _playingAudioPath = MutableStateFlow<String?>(null)
    val playingAudioPath: StateFlow<String?> = _playingAudioPath.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null

    fun togglePlay(filePath: String) {
        if (_playingAudioPath.value == filePath) {
            stop()
            return
        }
        play(filePath)
    }

    fun play(filePath: String) {
        stop()
        val file = File(filePath)
        if (!file.exists() || file.length() <= 44L) {
            Log.w(TAG, "Audio clip missing or empty: $filePath")
            return
        }

        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stop()
                }
                setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                    stop()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _playingAudioPath.value = filePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play snore clip: $filePath", e)
            stop()
        }
    }

    fun stop() {
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping MediaPlayer", e)
        } finally {
            mediaPlayer = null
            _playingAudioPath.value = null
        }
    }

    fun release() {
        stop()
    }
}
