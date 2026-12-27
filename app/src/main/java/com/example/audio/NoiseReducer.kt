package com.example.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tingkat peredaman noise.
 * [floorDb] = seberapa pelan noise ditekan, [overSubtraction] = seberapa agresif membedakan noise dari suara.
 */
enum class NoiseReductionLevel(
    val label: String,
    val description: String,
    val floorDb: Float,
    val overSubtraction: Float
) {
    LIGHT("Ringan", "Suara paling alami, noise hanya dikurangi", -10f, 1.0f),
    MEDIUM("Sedang", "Cocok untuk kipas, AC, dan desis mikrofon", -18f, 1.2f),
    STRONG("Kuat", "Untuk noise keras, suara bisa sedikit berubah", -26f, 1.7f)
}

private const val FRAME = 1024
private const val HOP = FRAME / 4
private const val BINS = FRAME / 2 + 1

/** Jendela akar-Hann: dipakai saat analisis dan sintesis, jumlah tumpang tindihnya tepat 2. */
private val WINDOW = FloatArray(FRAME) { sqrt(0.5 - 0.5 * cos(2.0 * PI * it / FRAME)).toFloat() }

/**
 * Tahap 1: mempelajari karakter noise dari seluruh rekaman.
 *
 * Noise tetap (kipas, AC, desis) selalu ada, sedangkan suara datang dan pergi. Jadi untuk tiap
 * frekuensi, tingkat energi yang rendah (persentil 20) mewakili noise. Dihitung dengan histogram
 * supaya hemat memori untuk rekaman panjang.
 */
class NoiseProfiler {
    private val fft = Fft(FRAME)
    private val framer = Framer()
    private val re = FloatArray(FRAME)
    private val im = FloatArray(FRAME)
    private val histogram = Array(BINS) { IntArray(BUCKETS) }
    private var frames = 0

    fun feed(samples: ShortArray, count: Int) = framer.feed(samples, count) { frame ->
        var energy = 0f
        for (i in 0 until FRAME) {
            energy += frame[i] * frame[i]
            re[i] = frame[i] * WINDOW[i]
            im[i] = 0f
        }
        // Lewati hening digital (mis. awal file), karena itu bukan noise ruangan
        if (energy >= FRAME * 0.25f) {
            fft.transform(re, im)
            for (k in 0 until BINS) {
                val power = re[k] * re[k] + im[k] * im[k]
                val bucket = (ln(power + 1f) * BUCKETS_PER_NEPER).toInt().coerceIn(0, BUCKETS - 1)
                histogram[k][bucket]++
            }
            frames++
        }
    }

    /** Perkiraan energi noise per frekuensi, atau null bila rekaman terlalu pendek atau hening. */
    fun buildProfile(): FloatArray? {
        if (frames < MIN_FRAMES) return null
        val target = max(1, (frames * QUANTILE).toInt())
        val raw = FloatArray(BINS) { k ->
            var seen = 0
            var bucket = 0
            while (bucket < BUCKETS - 1) {
                seen += histogram[k][bucket]
                if (seen >= target) break
                bucket++
            }
            (exp((bucket + 0.5f) / BUCKETS_PER_NEPER) - 1f) * QUANTILE_TO_MEAN
        }
        return FloatArray(BINS) { k ->
            val from = max(0, k - 1)
            val to = minOf(BINS - 1, k + 1)
            var sum = 0f
            for (j in from..to) sum += raw[j]
            max(sum / (to - from + 1), 1f)
        }
    }

    private companion object {
        const val BUCKETS = 320
        const val BUCKETS_PER_NEPER = 10f
        const val MIN_FRAMES = 40
        const val QUANTILE = 0.2f

        /** Untuk noise acak, rata-rata energi = persentil 20 dibagi -ln(1 - 0.2). */
        const val QUANTILE_TO_MEAN = 4.48f
    }
}

/**
 * Tahap 2: menekan noise frame demi frame (filter Wiener dengan estimasi "decision-directed",
 * yang mencegah bunyi gemericik khas peredam noise sederhana).
 * Jumlah sampel keluar selalu sama dengan jumlah sampel masuk, jadi waktu teks tidak bergeser.
 */
class NoiseReducer(profile: FloatArray, level: NoiseReductionLevel) {
    private val fft = Fft(FRAME)
    private val framer = Framer()
    private val re = FloatArray(FRAME)
    private val im = FloatArray(FRAME)
    private val noise = FloatArray(BINS) { profile[it] * level.overSubtraction }
    private val floor = 10f.pow(level.floorDb / 20f)
    private val previousSnr = FloatArray(BINS)
    private val gain = FloatArray(BINS)
    private val overlap = FloatArray(FRAME)
    private val out = ShortArray(HOP)
    private var toSkip = FRAME - HOP
    private var totalIn = 0L
    private var totalOut = 0L

    fun feed(samples: ShortArray, count: Int, emit: (ShortArray, Int) -> Unit) {
        totalIn += count
        framer.feed(samples, count) { processFrame(it, emit) }
    }

    /** Dorong sisa suara yang masih tertahan di dalam filter. Panggil sekali di akhir. */
    fun finish(emit: (ShortArray, Int) -> Unit) {
        val silence = ShortArray(HOP)
        while (totalOut < totalIn) framer.feed(silence, HOP) { processFrame(it, emit) }
    }

    private fun processFrame(frame: FloatArray, emit: (ShortArray, Int) -> Unit) {
        for (i in 0 until FRAME) {
            re[i] = frame[i] * WINDOW[i]
            im[i] = 0f
        }
        fft.transform(re, im)

        for (k in 0 until BINS) {
            val posterior = (re[k] * re[k] + im[k] * im[k]) / noise[k]
            val prior = SMOOTHING * previousSnr[k] + (1f - SMOOTHING) * max(posterior - 1f, 0f)
            val g = prior / (1f + prior)
            previousSnr[k] = g * g * posterior
            // Dua pita terbawah (di bawah ~65 Hz) hanya berisi gemuruh, bukan suara orang
            gain[k] = if (k < 2) floor else max(g, floor)
        }
        for (k in 0 until BINS) {
            val g = if (k == 0 || k == BINS - 1) gain[k]
            else 0.25f * gain[k - 1] + 0.5f * gain[k] + 0.25f * gain[k + 1]
            re[k] *= g
            im[k] *= g
            if (k in 1 until FRAME / 2) {
                re[FRAME - k] = re[k]
                im[FRAME - k] = -im[k]
            }
        }

        // FFT balik: konjugat -> FFT -> dibagi FRAME (bagian imajiner hasilnya nol)
        for (i in 0 until FRAME) im[i] = -im[i]
        fft.transform(re, im)
        for (i in 0 until FRAME) overlap[i] += re[i] / FRAME * WINDOW[i] * 0.5f

        if (toSkip > 0) {
            toSkip -= HOP
        } else {
            val n = minOf(HOP.toLong(), totalIn - totalOut).toInt()
            for (i in 0 until n) {
                out[i] = overlap[i].coerceIn(-32768f, 32767f).toInt().toShort()
            }
            if (n > 0) emit(out, n)
            totalOut += n
        }
        System.arraycopy(overlap, HOP, overlap, 0, FRAME - HOP)
        overlap.fill(0f, FRAME - HOP, FRAME)
    }

    private companion object {
        const val SMOOTHING = 0.96f
    }
}

/** Memotong aliran suara menjadi frame 1024 sampel yang saling tumpang tindih 75%. */
private class Framer {
    private val frame = FloatArray(FRAME)
    private var fresh = 0

    fun feed(samples: ShortArray, count: Int, onFrame: (FloatArray) -> Unit) {
        for (i in 0 until count) {
            frame[FRAME - HOP + fresh] = samples[i].toFloat()
            fresh++
            if (fresh == HOP) {
                onFrame(frame)
                System.arraycopy(frame, HOP, frame, 0, FRAME - HOP)
                fresh = 0
            }
        }
    }
}

/** FFT radix-2 di tempat. */
private class Fft(private val n: Int) {
    private val cosTable = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val sinTable = FloatArray(n / 2) { -sin(2.0 * PI * it / n).toFloat() }

    fun transform(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val r = re[i]; re[i] = re[j]; re[j] = r
                val m = im[i]; im[i] = im[j]; im[j] = m
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var t = 0
                for (a in start until start + half) {
                    val b = a + half
                    val wr = cosTable[t]
                    val wi = sinTable[t]
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    t += step
                }
                start += size
            }
            size *= 2
        }
    }
}
