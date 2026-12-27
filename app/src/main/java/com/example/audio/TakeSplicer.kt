package com.example.audio

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Rekaman utuh setelah satu bagian diganti. [newLength] = panjang bagian baru dalam sampel. */
class SpliceResult(val clip: PcmClip, val start: Long, val newLength: Long)

/**
 * Mengganti satu bagian rekaman dengan rekaman ulang:
 * 1. jeda di awal/akhir rekaman ulang disamakan dengan bagian lama,
 * 2. volumenya disamakan dengan suara di sekitarnya,
 * 3. sambungannya dibuat memudar 15 ms supaya tidak terdengar "klik".
 */
object TakeSplicer {

    fun splice(base: PcmClip, start: Long, end: Long, take: ShortArray, output: File): SpliceResult {
        val rate = base.sampleRate
        val old = base.read(start, end)
        val fitted = fit(old, take, surroundings(base, start, end), rate)
        val fade = min(rate * FADE_MS / 1000, min(fitted.size / 2, old.size / 2))

        for (i in 0 until fade) {
            val angle = (i + 0.5) / fade * PI / 2
            fitted[i] = mix(old[i], cos(angle), fitted[i], sin(angle))
            val f = fitted.size - fade + i
            fitted[f] = mix(fitted[f], cos(angle), old[old.size - fade + i], sin(angle))
        }

        output.outputStream().buffered().use { out ->
            fun copy(from: Long, to: Long) {
                var position = from
                while (position < to) {
                    val part = base.read(position, min(position + COPY_CHUNK, to))
                    out.write(part.toBytes())
                    position += part.size
                }
            }
            copy(0, start)
            out.write(fitted.toBytes())
            copy(end, base.sampleCount)
        }
        return SpliceResult(PcmClip(output, rate), start, fitted.size.toLong())
    }

    fun hasSpeech(take: ShortArray, sampleRate: Int): Boolean = speechRange(take, sampleRate) != null

    /** Titik paling hening di sekitar [ms], agar potongan tidak jatuh di tengah kata. */
    fun quietPointNear(envelope: FloatArray, ms: Long, reachMs: Long): Long {
        if (envelope.isEmpty()) return ms
        val step = PcmClip.ENVELOPE_MS
        val from = ((ms - reachMs) / step).toInt().coerceIn(0, envelope.lastIndex)
        val to = ((ms + reachMs) / step).toInt().coerceIn(from, envelope.lastIndex)
        fun level(i: Int): Float {
            var sum = 0f
            for (j in i - 2..i + 2) sum += envelope[j.coerceIn(0, envelope.lastIndex)]
            return sum / 5
        }
        val quietest = (from..to).minOf { level(it) }
        // Semua titik yang hampir sama heningnya setara, jadi pilih yang terdekat
        val best = (from..to).filter { level(it) <= quietest * 1.6f + 0.002f }
            .minBy { abs(it * step + step / 2 - ms) }
        return if (level((ms / step).toInt().coerceIn(0, envelope.lastIndex)) <= level(best) * 1.05f) ms
        else (best * step + step / 2).toLong()
    }

    private fun fit(old: ShortArray, take: ShortArray, around: ShortArray, rate: Int): ShortArray {
        val newSpeech = speechRange(take, rate) ?: return take.copyOf()
        val oldSpeech = speechRange(old, rate)
        val minPad = rate * MIN_PAD_MS / 1000
        val maxPad = rate * MAX_PAD_MS / 1000
        val lead = (oldSpeech?.first ?: minPad).coerceIn(minPad, maxPad)
        val trail = (oldSpeech?.let { old.size - 1 - it.last } ?: minPad).coerceIn(minPad, maxPad)
        val from = max(0, newSpeech.first - lead)
        val to = min(take.size, newSpeech.last + 1 + trail)
        val part = take.copyOfRange(from, to)

        val reference = speechLevel(around, rate)
        val level = speechLevel(part, rate)
        var gain = if (reference > 0 && level > 0) (reference / level).coerceIn(0.35, 2.8) else 1.0
        val peak = part.maxOf { abs(it.toInt()) }
        if (peak * gain > 32000) gain = 32000.0 / peak
        for (i in part.indices) part[i] = (part[i] * gain).toInt().toShort()
        return part
    }

    private fun surroundings(base: PcmClip, start: Long, end: Long): ShortArray {
        val reach = base.sampleRate * 8L
        return base.read(start - reach, start) + base.read(end, end + reach) + base.read(start, end)
    }

    /** Dari awal kata pertama sampai akhir kata terakhir, atau null bila tidak ada suara. */
    private fun speechRange(x: ShortArray, rate: Int): IntRange? {
        val frame = rate / 100
        val levels = frameLevels(x, frame)
        val threshold = speechThreshold(levels) ?: return null
        // Butuh 3 frame (30 ms) berturut-turut, supaya bunyi klik tombol tidak dianggap ucapan
        val first = (0..levels.size - 3).firstOrNull { i -> (i..i + 2).all { levels[it] > threshold } } ?: return null
        val last = (levels.size - 1 downTo 2).first { i -> (i - 2..i).all { levels[it] > threshold } }
        return first * frame..min(x.size, (last + 1) * frame) - 1
    }

    private fun speechLevel(x: ShortArray, rate: Int): Double {
        val levels = frameLevels(x, rate / 100)
        val threshold = speechThreshold(levels) ?: return 0.0
        val active = levels.filter { it > threshold }
        return if (active.isEmpty()) 0.0 else sqrt(active.sumOf { it * it } / active.size)
    }

    private fun speechThreshold(levels: DoubleArray): Double? {
        if (levels.size < 5) return null
        val sorted = levels.sortedArray()
        val loud = sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.lastIndex)]
        if (loud < 60) return null
        val quiet = sorted[(sorted.size * 0.1).toInt()]
        return max(loud * 0.07, min(quiet * 2.5, loud * 0.3))
    }

    private fun frameLevels(x: ShortArray, frame: Int) = DoubleArray(x.size / frame) { f ->
        var sum = 0.0
        for (i in f * frame until (f + 1) * frame) sum += x[i].toDouble() * x[i]
        sqrt(sum / frame)
    }

    private fun mix(a: Short, gainA: Double, b: Short, gainB: Double): Short =
        (a * gainA + b * gainB).coerceIn(-32768.0, 32767.0).toInt().toShort()

    private const val FADE_MS = 15
    private const val MIN_PAD_MS = 60
    private const val MAX_PAD_MS = 1000
    private const val COPY_CHUNK = 65536
}
