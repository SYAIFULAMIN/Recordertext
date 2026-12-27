package com.example

import android.media.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.audio.AudioNoiseCleaner
import com.example.audio.NoiseReductionLevel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.*

/** Menguji alur lengkap .m4a -> hilangkan noise -> .m4a dengan codec Android sungguhan. */
@RunWith(AndroidJUnit4::class)
class AudioNoiseCleanerTest {
  private val rate = 44100
  private val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

  @Test
  fun noiseTurun_suaraDanDurasiTetap() = runBlocking {
    // 6 detik noise; "suara" 440 Hz menyala pada detik 2-3 dan 4-5
    val random = Random(1)
    val samples = ShortArray(rate * 6) { i ->
      val second = i / rate
      val tone = if (second == 2 || second == 4) 9000 * sin(2 * PI * 440 * i / rate) else 0.0
      (tone + random.nextGaussian() * 600).toInt().toShort()
    }
    val source = File(dir, "uji_asli.m4a")
    val target = File(dir, "uji_bersih.m4a")
    writeM4a(samples, source)
    val sizeBefore = source.length()
    var progress = 0f
    AudioNoiseCleaner(dir).clean(source, target, NoiseReductionLevel.MEDIUM) { progress = it }

    val before = readPcm(source)
    val after = readPcm(target)
    val noiseDrop = db(before, 0.5, 1.5) - db(after, 0.5, 1.5)
    val toneDrop = db(before, 2.2, 2.8) - db(after, 2.2, 2.8)
    val summary = "noise turun $noiseDrop dB, suara turun $toneDrop dB, sampel ${before.size} -> ${after.size}"
    println(summary)
    assertTrue(summary, noiseDrop > 12)
    assertTrue(summary, abs(toneDrop) < 1.5)
    assertTrue(summary, abs(before.size - after.size) < rate / 10)
    assertEquals(sizeBefore, source.length())
    assertTrue("progres $progress", progress > 0.95f)
    assertTrue("file sementara tersisa", dir.listFiles()!!.none { it.name.startsWith("denoise_") })
  }

  private fun db(x: ShortArray, from: Double, to: Double): Double {
    val part = x.slice((from * rate).toInt() until (to * rate).toInt())
    return 10 * log10(part.sumOf { it.toDouble() * it } / part.size + 1e-3)
  }

  private fun writeM4a(pcm: ShortArray, file: File) {
    val format = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, 1).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 128000)
    }
    val codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    codec.start()
    val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val info = MediaCodec.BufferInfo()
    var pos = 0
    var track = -1
    var ended = false
    while (true) {
      if (!ended) {
        val i = codec.dequeueInputBuffer(5000)
        if (i >= 0) {
          val b = codec.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
          val n = min(b.remaining(), pcm.size - pos)
          b.put(pcm, pos, n)
          ended = n == 0
          codec.queueInputBuffer(i, 0, n * 2, pos * 1_000_000L / rate, if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
          pos += n
        }
      }
      val o = codec.dequeueOutputBuffer(info, 5000)
      if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
        track = muxer.addTrack(codec.outputFormat)
        muxer.start()
      } else if (o >= 0) {
        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
        codec.releaseOutputBuffer(o, false)
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
      }
    }
    codec.release()
    muxer.stop()
    muxer.release()
  }

  private fun readPcm(file: File): ShortArray {
    val extractor = MediaExtractor().apply { setDataSource(file.absolutePath); selectTrack(0) }
    val format = extractor.getTrackFormat(0)
    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    codec.configure(format, null, null, 0)
    codec.start()
    val info = MediaCodec.BufferInfo()
    val result = ArrayList<Short>()
    var ended = false
    while (true) {
      if (!ended) {
        val i = codec.dequeueInputBuffer(5000)
        if (i >= 0) {
          val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
          ended = n < 0
          codec.queueInputBuffer(i, 0, max(n, 0), max(extractor.sampleTime, 0), if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
          extractor.advance()
        }
      }
      val o = codec.dequeueOutputBuffer(info, 5000)
      if (o >= 0) {
        val b = codec.getOutputBuffer(o)!!
        b.position(info.offset)
        b.limit(info.offset + info.size)
        val s = b.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (s.hasRemaining()) result.add(s.get())
        codec.releaseOutputBuffer(o, false)
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
      }
    }
    codec.release()
    extractor.release()
    return result.toShortArray()
  }
}
