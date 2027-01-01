package com.example.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Membuka .m4a menjadi sampel mentah mono, dan sebaliknya. [checkActive] dipanggil agar proses bisa dibatalkan. */
object M4aCodec {
    private const val TIMEOUT_US = 5_000L
    private const val KEY_PCM_ENCODING = "pcm-encoding"

    /** Mengembalikan sample rate. */
    fun decode(
        source: File,
        checkActive: () -> Unit,
        onProgress: (Float) -> Unit,
        onSamples: (ShortArray) -> Unit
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
            run {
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
                            onSamples(mono)
                            if (durationUs > 0) {
                                onProgress(wholePercent((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f)))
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

    /** Seluruh suara sekaligus, untuk klip pendek. Mengembalikan sampel dan sample rate. */
    fun decodeAll(source: File): Pair<ShortArray, Int> {
        val chunks = ArrayList<ShortArray>()
        val rate = decode(source, {}, {}) { chunks.add(it) }
        val samples = ShortArray(chunks.sumOf { it.size })
        var position = 0
        for (chunk in chunks) {
            chunk.copyInto(samples, position)
            position += chunk.size
        }
        return samples to rate
    }

    /** [nextSamples] memberi potongan sampel berikutnya, atau null bila sudah habis. */
    fun encode(
        target: File,
        sampleRate: Int,
        totalSamples: Long,
        bitRate: Int,
        checkActive: () -> Unit,
        onProgress: (Float) -> Unit,
        nextSamples: () -> ShortArray?
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mux = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux

            run {
                val source = ByteSource(nextSamples)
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
                                onProgress(wholePercent((samplesSent.toFloat() / totalSamples.coerceAtLeast(1L)).coerceIn(0f, 1f)))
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

    /** Mengisi buffer encoder dari potongan sampel yang ukurannya bebas. */
    private class ByteSource(private val nextSamples: () -> ShortArray?) {
        private var ready = ByteArray(0)
        private var position = 0
        private var ended = false

        fun read(target: ByteBuffer): Int {
            while (position >= ready.size && !ended) {
                val samples = nextSamples()
                if (samples == null) {
                    ended = true
                } else {
                    ready = samples.toBytes()
                    position = 0
                }
            }
            val count = minOf(ready.size - position, target.remaining()) and 1.inv()
            target.put(ready, position, count)
            position += count
            return count
        }
    }

    private fun toMono(buffer: ByteBuffer, channels: Int): ShortArray {
        val samples = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(samples.remaining() / channels) {
            var sum = 0
            repeat(channels) { sum += samples.get() }
            (sum / channels).toShort()
        }
    }

    /** Layar hanya digambar ulang bila angkanya berubah, bukan di setiap potongan suara. */
    private fun wholePercent(progress: Float) = (progress * 100).toInt() / 100f
}
