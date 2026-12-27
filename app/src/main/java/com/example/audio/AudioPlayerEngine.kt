package com.example.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class PlaybackState(
    val loadedRecordingId: Long? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val errorMessage: String? = null
)

class AudioPlayerEngine {

    private var player: MediaPlayer? = null
    private var loadedFilePath: String? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun loadAndPlay(recordingId: Long, filePath: String, autoPlay: Boolean = true) {
        if (_state.value.loadedRecordingId == recordingId && loadedFilePath == filePath && player != null) {
            if (autoPlay && !_state.value.isPlaying) {
                resume()
            }
            return
        }

        release()
        val file = File(filePath)
        if (!file.exists()) {
            _state.value = PlaybackState(
                loadedRecordingId = recordingId,
                errorMessage = "File audio tidak ditemukan di perangkat."
            )
            return
        }

        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(filePath)
                prepare()
                setOnCompletionListener {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = duration.toLong()
                    )
                }
            }
            player = mp
            loadedFilePath = filePath
            val dur = mp.duration.toLong().coerceAtLeast(1L)
            if (autoPlay) {
                mp.start()
            }
            _state.value = PlaybackState(
                loadedRecordingId = recordingId,
                isPlaying = autoPlay,
                positionMs = 0L,
                durationMs = dur,
                playbackSpeed = 1.0f,
                errorMessage = null
            )
        }.onFailure { err ->
            release()
            _state.value = PlaybackState(
                loadedRecordingId = recordingId,
                errorMessage = err.localizedMessage ?: "Gagal memuat audio."
            )
        }
    }

    fun togglePlayPause() {
        val mp = player ?: return
        if (mp.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun pause() {
        val mp = player ?: return
        if (mp.isPlaying) {
            runCatching { mp.pause() }
            _state.value = _state.value.copy(
                isPlaying = false,
                positionMs = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
            )
        }
    }

    fun resume() {
        val mp = player ?: return
        runCatching {
            if (_state.value.positionMs >= _state.value.durationMs - 100L) {
                mp.seekTo(0)
            }
            mp.start()
            _state.value = _state.value.copy(isPlaying = true)
        }
    }

    fun seekTo(ms: Long) {
        val mp = player ?: return
        val clamped = ms.coerceIn(0L, _state.value.durationMs.coerceAtLeast(1L))
        runCatching {
            mp.seekTo(clamped.toInt())
            _state.value = _state.value.copy(positionMs = clamped)
        }
    }

    fun skipBy(deltaMs: Long) {
        val current = pollPosition()
        seekTo(current + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        val mp = player
        if (mp != null) {
            runCatching {
                val wasPlaying = mp.isPlaying
                val params = PlaybackParams().setSpeed(clamped)
                mp.playbackParams = params
                if (!wasPlaying && mp.isPlaying) {
                    mp.pause()
                }
            }
        }
        _state.value = _state.value.copy(playbackSpeed = clamped)
    }

    fun pollPosition(): Long {
        val mp = player ?: return _state.value.positionMs
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
        val playing = runCatching { mp.isPlaying }.getOrDefault(false)
        if (pos != _state.value.positionMs || playing != _state.value.isPlaying) {
            _state.value = _state.value.copy(positionMs = pos, isPlaying = playing)
        }
        return pos
    }

    fun release() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        loadedFilePath = null
        _state.value = PlaybackState()
    }
}
