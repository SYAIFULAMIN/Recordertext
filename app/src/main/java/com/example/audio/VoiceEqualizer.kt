package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Pita equalizer untuk suara orang. Pita pertama dan terakhir berbentuk "shelf". */
enum class EqBand(val label: String, val frequencyLabel: String, val frequency: Double) {
    BASS("Bass", "100 Hz", 100.0),
    WARMTH("Hangat", "250 Hz", 250.0),
    MID("Tengah", "800 Hz", 800.0),
    CLARITY("Jelas", "2,5 kHz", 2500.0),
    PRESENCE("Tajam", "5 kHz", 5000.0),
    AIR("Terang", "10 kHz", 10000.0)
}

/** Setelan equalizer: satu nilai dB untuk tiap [EqBand]. */
data class EqSettings(val gains: List<Int>) {
    val isFlat: Boolean get() = gains.all { it == 0 }

    fun with(band: EqBand, gain: Int) =
        EqSettings(gains.mapIndexed { i, g -> if (i == band.ordinal) gain.coerceIn(-MAX_GAIN, MAX_GAIN) else g })

    fun encode(): String = gains.joinToString(",")

    companion object {
        const val MAX_GAIN = 12
        val FLAT = EqSettings(List(EqBand.entries.size) { 0 })

        fun decode(text: String?): EqSettings? {
            val gains = text?.split(",")?.map { it.trim().toIntOrNull() ?: return null } ?: return null
            if (gains.size != EqBand.entries.size) return null
            return EqSettings(gains.map { it.coerceIn(-MAX_GAIN, MAX_GAIN) })
        }
    }
}

data class EqPreset(val name: String, val settings: EqSettings, val isBuiltIn: Boolean = false) {
    companion object {
        val BUILT_IN = listOf(
            EqPreset("Datar", EqSettings.FLAT, true),
            EqPreset("Vokal jernih", EqSettings(listOf(-4, -2, 0, 3, 2, 1)), true),
            EqPreset("Hangat", EqSettings(listOf(2, 3, 0, 0, -1, -2)), true),
            EqPreset("Podcast", EqSettings(listOf(3, -2, -1, 2, 2, 0)), true),
            EqPreset("Kurangi dengung", EqSettings(listOf(-9, -5, 0, 1, 0, 0)), true)
        )
    }
}

/** Menerapkan [EqSettings] ke aliran suara. Setelan boleh diganti saat suara sedang berjalan. */
class VoiceEqualizer(private val sampleRate: Int, settings: EqSettings) {
    private val filters = EqBand.entries.map { Biquad() }

    /** Puncak sinyal setelah equalizer. Bisa melebihi 32767, dipakai untuk mencegah suara pecah. */
    var peak = 0f
        private set

    /** Pengali volume hasil, supaya puncaknya tidak pecah. */
    var outputGain = 1f

    init {
        update(settings)
    }

    fun update(settings: EqSettings) {
        EqBand.entries.forEachIndexed { i, band -> filters[i].configure(band, settings.gains[i].toDouble(), sampleRate) }
    }

    /** [autoProtect] menurunkan volume seketika bila akan pecah, untuk pratinjau langsung. */
    fun process(samples: ShortArray, count: Int, autoProtect: Boolean = false) {
        val work = FloatArray(count) { samples[it].toFloat() }
        for (filter in filters) filter.process(work)
        var blockPeak = 0f
        for (v in work) blockPeak = max(blockPeak, abs(v))
        peak = max(peak, blockPeak)
        if (autoProtect && blockPeak * outputGain > SAFE_PEAK) outputGain = SAFE_PEAK / blockPeak
        for (i in 0 until count) {
            samples[i] = (work[i] * outputGain).coerceIn(-32768f, 32767f).toInt().toShort()
        }
    }

    private class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var z1 = 0.0
        private var z2 = 0.0
        private var active = false

        fun configure(band: EqBand, gainDb: Double, sampleRate: Int) {
            active = gainDb != 0.0 && band.frequency < sampleRate * 0.45
            val a = 10.0.pow(gainDb / 40)
            val w = 2 * PI * band.frequency / sampleRate
            val c = cos(w)
            val a0: Double
            if (band == EqBand.BASS || band == EqBand.AIR) {
                // Rumus shelf RBJ, s = +1 untuk nada rendah dan -1 untuk nada tinggi
                val s = if (band == EqBand.BASS) 1.0 else -1.0
                val beta = 2 * sqrt(a) * sin(w) / 2 * sqrt(2.0)
                a0 = (a + 1) + s * (a - 1) * c + beta
                b0 = a * ((a + 1) - s * (a - 1) * c + beta) / a0
                b1 = s * 2 * a * ((a - 1) - s * (a + 1) * c) / a0
                b2 = a * ((a + 1) - s * (a - 1) * c - beta) / a0
                a1 = -s * 2 * ((a - 1) + s * (a + 1) * c) / a0
                a2 = ((a + 1) + s * (a - 1) * c - beta) / a0
            } else {
                val alpha = sin(w) / (2 * Q)
                a0 = 1 + alpha / a
                b0 = (1 + alpha * a) / a0
                b1 = -2 * c / a0
                b2 = (1 - alpha * a) / a0
                a1 = -2 * c / a0
                a2 = (1 - alpha / a) / a0
            }
        }

        fun process(x: FloatArray) {
            if (!active) return
            for (i in x.indices) {
                val input = x[i].toDouble()
                val y = b0 * input + z1
                z1 = b1 * input - a1 * y + z2
                z2 = b2 * input - a2 * y
                x[i] = y.toFloat()
            }
        }
    }

    companion object {
        private const val Q = 1.0
        const val SAFE_PEAK = 32000f
    }
}
