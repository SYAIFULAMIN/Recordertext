package com.example.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/** Memasang [NoiseReducer] di jalur suara video saat klip digabung. Satu objek hanya untuk satu klip. */
@OptIn(UnstableApi::class)
class NoiseAudioProcessor(private val profile: FloatArray, private val level: NoiseReductionLevel) : BaseAudioProcessor() {
    private var reducers = emptyList<NoiseReducer>()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() {
        reducers = List(inputAudioFormat.channelCount) { NoiseReducer(profile, level) }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val samples = ShortArray(inputBuffer.remaining() / 2)
        inputBuffer.asShortBuffer().get(samples)
        inputBuffer.position(inputBuffer.limit())
        val frames = samples.size / reducers.size
        output { channel, emit ->
            feed(ShortArray(frames) { samples[it * reducers.size + channel] }, frames, emit)
        }
    }

    override fun onQueueEndOfStream() = output { _, emit -> finish(emit) }

    /** Tiap kanal diredam sendiri, lalu dijalin lagi. */
    private fun output(run: NoiseReducer.(channel: Int, emit: (ShortArray, Int) -> Unit) -> Unit) {
        val channels = reducers.mapIndexed { channel, reducer ->
            val parts = ArrayList<ShortArray>()
            reducer.run(channel) { part, count -> parts.add(part.copyOf(count)) }
            parts
        }
        val size = channels.firstOrNull()?.sumOf { it.size } ?: return
        if (size == 0) return
        val buffer = replaceOutputBuffer(size * channels.size * 2)
        for (part in channels[0].indices) for (i in channels[0][part].indices) for (channel in channels) buffer.putShort(channel[part][i])
        buffer.flip()
    }
}
