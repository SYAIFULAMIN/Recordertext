package com.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.audio.AudioNoiseCleaner
import com.example.audio.NoiseReductionLevel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Menguji alur lengkap .m4a -> hilangkan noise -> .m4a dengan codec Android sungguhan. */
@RunWith(AndroidJUnit4::class)
class AudioNoiseCleanerTest {
  private val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

  @Test
  fun noiseTurun_suaraDanDurasiTetap() = runBlocking {
    val tone = 440.0 to 9000.0
    val source = tones(6.0, 600.0, Triple(2.0, 3.0, tone), Triple(4.0, 5.0, tone)).toM4a(File(dir, "uji_asli.m4a"))
    val target = File(dir, "uji_bersih.m4a")
    val sizeBefore = source.length()
    var progress = 0f
    AudioNoiseCleaner(dir).clean(source, target, NoiseReductionLevel.MEDIUM) { progress = it }

    val before = source.toSamples()
    val after = target.toSamples()
    val noiseDrop = before.db(0.5, 1.5) - after.db(0.5, 1.5)
    val toneDrop = before.db(2.2, 2.8) - after.db(2.2, 2.8)
    val summary = "HASIL noise turun $noiseDrop dB, suara turun $toneDrop dB, sampel ${before.size} -> ${after.size}"
    println(summary)
    assertTrue(summary, noiseDrop > 12)
    assertTrue(summary, abs(toneDrop) < 1.5)
    assertTrue(summary, abs(before.size - after.size) < RATE / 10)
    assertEquals(sizeBefore, source.length())
    assertTrue("progres $progress", progress > 0.95f)
    assertTrue("file sementara tersisa", dir.listFiles()!!.none { it.name.startsWith("denoise_") })
  }
}
