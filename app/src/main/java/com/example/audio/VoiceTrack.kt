package com.example.audio

import com.example.data.model.VideoPart
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Menaruh rekaman tiap bagian di waktunya masing-masing, menjadi satu WAV sepanjang video. */
object VoiceTrack {
    private const val RATE = 44_100

    // shortcut: seluruh suara ada di memori (26 MB untuk 5 menit), tulis per potongan bila batas durasi dinaikkan
    fun write(parts: List<VideoPart>, durationMs: Long, noise: NoiseReductionLevel?, target: File) {
        val track = ShortArray((durationMs * RATE / 1000).toInt())
        for (part in parts) {
            val (raw, rate) = M4aCodec.decodeAll(File(part.clipPath ?: continue))
            val take = if (noise == null) raw else AudioNoiseCleaner.cleanSamples(raw, noise)
            val from = part.startMs * rate / 1000
            val at = part.atMs * RATE / 1000
            for (i in 0 until part.clipMs * RATE / 1000) {
                val source = (from + i * rate / RATE).toInt()
                val slot = (at + i).toInt()
                if (source >= take.size || slot >= track.size) break
                track[slot] = (track[slot] + take[source]).coerceIn(-32768, 32767).toShort()
            }
        }
        target.parentFile?.mkdirs()
        target.outputStream().use {
            it.write(header(track.size * 2))
            it.write(track.toBytes())
        }
    }

    /** WAV 16-bit mono. */
    private fun header(bytes: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(bytes).array()
}
