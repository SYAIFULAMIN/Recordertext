package com.example.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Suara mentah (16-bit, mono) di file sementara, supaya rekaman panjang tidak memenuhi memori. */
class PcmClip(val file: File, val sampleRate: Int) {
    val sampleCount: Long get() = file.length() / 2
    val durationMs: Long get() = sampleCount * 1000 / sampleRate

    fun sampleAt(ms: Long): Long = (ms * sampleRate / 1000).coerceIn(0L, sampleCount)

    /** Membaca sampel [from] sampai sebelum [to]. */
    fun read(from: Long, to: Long): ShortArray {
        val start = from.coerceIn(0L, sampleCount)
        val end = to.coerceIn(start, sampleCount)
        val bytes = ByteArray(((end - start) * 2).toInt())
        RandomAccessFile(file, "r").use {
            it.seek(start * 2)
            it.readFully(bytes)
        }
        return bytes.toSamples(bytes.size)
    }

    /** Membaca berurutan per potongan. Fungsi yang dikembalikan memberi null bila sudah habis. */
    fun reader(chunk: Int = 4096): () -> ShortArray? {
        var position = 0L
        return {
            val part = read(position, position + chunk)
            position += part.size
            part.takeIf { it.isNotEmpty() }
        }
    }

    /** Puncak suara tiap [ENVELOPE_MS] milidetik, untuk gambar gelombang dan mencari jeda. */
    fun envelope(): FloatArray {
        val step = sampleRate * ENVELOPE_MS / 1000
        val result = FloatArray((sampleCount / step).toInt() + 1)
        val next = reader(step * 64)
        var index = 0L
        while (true) {
            val part = next() ?: break
            for (s in part) {
                val slot = (index++ / step).toInt()
                val v = kotlin.math.abs(s.toInt()) / 32768f
                if (v > result[slot]) result[slot] = v
            }
        }
        return result
    }

    companion object {
        const val ENVELOPE_MS = 20
    }
}

internal fun ByteArray.toSamples(byteCount: Int): ShortArray {
    val samples = ShortArray(byteCount / 2)
    ByteBuffer.wrap(this, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
    return samples
}

internal fun ShortArray.toBytes(count: Int = size): ByteArray {
    val bytes = ByteArray(count * 2)
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(this, 0, count)
    return bytes
}
