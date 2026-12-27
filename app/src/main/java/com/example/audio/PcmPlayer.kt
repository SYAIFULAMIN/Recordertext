package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.max

/** Memutar sebagian [PcmClip], dengan equalizer yang bisa diubah saat suara berjalan. */
class PcmPlayer(private val scope: CoroutineScope) {
    private val _positionMs = MutableStateFlow<Long?>(null)

    /** Posisi putar, atau null bila sedang berhenti. */
    val positionMs: StateFlow<Long?> = _positionMs.asStateFlow()

    @Volatile
    private var settings = EqSettings.FLAT
    private var job: Job? = null

    fun setEqualizer(value: EqSettings) {
        settings = value
    }

    fun play(clip: PcmClip, from: Long, to: Long, loop: Boolean = false) {
        stop()
        if (to <= from) return
        _positionMs.value = from * 1000 / clip.sampleRate
        val previous = job
        job = scope.launch(Dispatchers.IO) {
            previous?.join()
            try {
                stream(clip, from, to, loop)
            } catch (e: IOException) {
                // File sementara sudah dihapus, cukup berhenti
            } finally {
                if (job === coroutineContext.job) _positionMs.value = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        _positionMs.value = null
    }

    private suspend fun CoroutineScope.stream(clip: PcmClip, from: Long, to: Long, loop: Boolean) {
        val rate = clip.sampleRate
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(max(minimum, CHUNK * 4))
            .build()
        try {
            var active = settings
            val equalizer = VoiceEqualizer(rate, active)
            track.play()
            val length = to - from
            fun report() {
                val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                val offset = if (loop) played % length else played.coerceAtMost(length)
                if (isActive) _positionMs.value = (from + offset) * 1000 / rate
            }
            var written = 0L
            var position = from
            while (isActive) {
                if (position >= to) {
                    if (!loop) break
                    position = from
                }
                val chunk = clip.read(position, minOf(position + CHUNK, to))
                if (chunk.isEmpty()) break
                position += chunk.size
                if (settings != active) {
                    active = settings
                    equalizer.update(active)
                    equalizer.outputGain = 1f
                }
                equalizer.process(chunk, chunk.size, autoProtect = true)
                if (track.write(chunk, 0, chunk.size) < 0) break
                written += chunk.size
                report()
            }
            // Tunggu sampai potongan terakhir benar-benar terdengar
            track.stop()
            val deadline = System.currentTimeMillis() + 1500
            while (isActive && System.currentTimeMillis() < deadline) {
                val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                if (played >= written || played == 0L) break
                report()
                delay(20)
            }
        } finally {
            runCatching {
                track.pause()
                track.flush()
            }
            track.release()
        }
    }

    private companion object {
        const val CHUNK = 2048
    }
}
