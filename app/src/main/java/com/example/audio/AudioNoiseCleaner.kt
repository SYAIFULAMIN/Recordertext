package com.example.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
            val checkActive = { ensureActive() }
            val profiler = NoiseProfiler()
            val sampleRate = decodeToMonoPcm(source, pcm, profiler, checkActive) { onProgress(it * 0.4f) }
            val profile = profiler.buildProfile()
                ?: throw IOException("Rekaman terlalu pendek atau hening")
            encode(pcm, target, sampleRate, NoiseReducer(profile, level), checkActive) {
                onProgress(0.4f + it * 0.6f)
            }
        } catch (t: Throwable) {
            target.delete()
            throw t
        } finally {
            pcm.delete()
        }
    }

    private fun decodeToMonoPcm(
        source: File,
        pcm: File,
        profiler: NoiseProfiler,
        checkActive: () -> Unit,
        onProgress: (Float) -> Unit
    ): Int {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(source.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("File tidak berisi audio")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder = codec
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            BufferedOutputStream(pcm.outputStream()).use { output ->
                while (!outputDone) {
                    checkActive()
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (index >= 0) {
                            val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val actual = codec.outputFormat
                        sampleRate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (actual.containsKey(KEY_PCM_ENCODING) &&
                            actual.getInteger(KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                        ) throw IOException("Format audio tidak didukung")
                    } else if (index >= 0) {
                        if (info.size > 0) {
                            val buffer = codec.getOutputBuffer(index)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val mono = toMono(buffer, channels)
                            profiler.feed(mono, mono.size)
                            output.write(mono.toBytes(mono.size))
                            if (durationUs > 0) {
                                onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            return sampleRate
        } finally {
            decoder?.let { codec ->
                runCatching { codec.stop() }
                codec.release()
            }
            extractor.release()
        }
    }

    private fun encode(
        pcm: File,
        target: File,
        sampleRate: Int,
        reducer: NoiseReducer,
        checkActive: () -> Unit,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }
        val totalBytes = pcm.length().coerceAtLeast(1L)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mux = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux

            BufferedInputStream(pcm.inputStream()).use { input ->
                val source = CleanPcmSource(input, reducer)
                val info = MediaCodec.BufferInfo()
                var track = -1
                var samplesSent = 0L
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    checkActive()
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index)!!
                            buffer.clear()
                            val timeUs = samplesSent * 1_000_000L / sampleRate
                            val bytes = source.read(buffer)
                            if (bytes == 0) {
                                codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, bytes, timeUs, 0)
                                samplesSent += bytes / 2
                                onProgress((samplesSent * 2f / totalBytes).coerceIn(0f, 1f))
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                    } else if (index >= 0) {
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (info.size > 0 && !isConfig && track >= 0) {
                            mux.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            mux.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
        }
    }

    /** Membaca PCM mentah, melewatkannya ke peredam noise, lalu mengisi buffer encoder. */
    private class CleanPcmSource(private val input: InputStream, private val reducer: NoiseReducer) {
        private val raw = ByteArray(8192)
        private var ready = ByteArray(0)
        private var position = 0
        private var ended = false

        fun read(target: ByteBuffer): Int {
            while (position >= ready.size && !ended) refill()
            val count = minOf(ready.size - position, target.remaining()) and 1.inv()
            target.put(ready, position, count)
            position += count
            return count
        }

        private fun refill() {
            var filled = 0
            while (filled < raw.size) {
                val n = input.read(raw, filled, raw.size - filled)
                if (n < 0) break
                filled += n
            }
            val chunk = java.io.ByteArrayOutputStream()
            val collect = { samples: ShortArray, count: Int -> chunk.write(samples.toBytes(count), 0, count * 2) }
            if (filled > 0) {
                val samples = ShortArray(filled / 2)
                ByteBuffer.wrap(raw, 0, filled).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
                reducer.feed(samples, samples.size, collect)
            }
            if (filled < raw.size) {
                reducer.finish(collect)
                ended = true
            }
            ready = chunk.toByteArray()
            position = 0
        }
    }

    private companion object {
        const val TIMEOUT_US = 5_000L
        const val KEY_PCM_ENCODING = "pcm-encoding"

        fun toMono(buffer: ByteBuffer, channels: Int): ShortArray {
            val samples = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return ShortArray(samples.remaining() / channels) {
                var sum = 0
                repeat(channels) { sum += samples.get() }
                (sum / channels).toShort()
            }
        }

        fun ShortArray.toBytes(count: Int): ByteArray {
            val bytes = ByteArray(count * 2)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(this, 0, count)
            return bytes
        }
    }
}
