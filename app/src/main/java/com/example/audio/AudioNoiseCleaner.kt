package com.example.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Membuat salinan bersih dari file rekaman: buka .m4a menjadi sampel mentah (PCM), pelajari noise,
 * redam, lalu simpan lagi sebagai .m4a. File asli tidak pernah diubah.
 */
class AudioNoiseCleaner(private val cacheDir: File) {

    suspend fun clean(
        source: File,
        target: File,
        level: NoiseReductionLevel,
        onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.Default) {
        val pcm = File.createTempFile("denoise_", ".pcm", cacheDir)
        try {
            val profiler = NoiseProfiler()
            val sampleRate = pcm.outputStream().buffered().use { out ->
                M4aCodec.decode(source, { ensureActive() }, { onProgress(it * 0.4f) }) {
                    profiler.feed(it, it.size)
                    out.write(it.toBytes())
                }
            }
            val profile = profiler.buildProfile() ?: throw IOException("Rekaman terlalu pendek atau hening")
            val clip = PcmClip(pcm, sampleRate)
            M4aCodec.encode(
                target, sampleRate, clip.sampleCount, BIT_RATE, { ensureActive() },
                { onProgress(0.4f + it * 0.6f) }, NoiseReducer(profile, level).wrap(clip.reader())
            )
        } catch (t: Throwable) {
            target.delete()
            throw t
        } finally {
            pcm.delete()
        }
    }

    companion object {
        /** Lebih tinggi dari rekaman awal (128 kbps), supaya simpan ulang tidak terdengar menurun. */
        const val BIT_RATE = 192_000

        /** Untuk rekaman ulang yang pendek. Bila noise tidak bisa dipelajari, suara dikembalikan apa adanya. */
        fun cleanSamples(samples: ShortArray, level: NoiseReductionLevel): ShortArray {
            val profile = NoiseProfiler().apply { feed(samples, samples.size) }.buildProfile() ?: return samples
            val result = ShortArray(samples.size)
            var position = 0
            val collect = { part: ShortArray, count: Int ->
                part.copyInto(result, position, 0, count)
                position += count
            }
            NoiseReducer(profile, level).apply {
                feed(samples, samples.size, collect)
                finish(collect)
            }
            return result
        }

        private fun NoiseReducer.wrap(next: () -> ShortArray?): () -> ShortArray? {
            var ended = false
            return result@{
                while (!ended) {
                    val chunk = ArrayList<ShortArray>()
                    val collect = { part: ShortArray, count: Int -> chunk.add(part.copyOf(count)); Unit }
                    val input = next()
                    if (input != null) {
                        feed(input, input.size, collect)
                    } else {
                        finish(collect)
                        ended = true
                    }
                    if (chunk.isNotEmpty()) return@result chunk.reduce { a, b -> a + b }
                }
                null
            }
        }
    }
}
