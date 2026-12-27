package com.example

import com.example.audio.M4aCodec
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

const val RATE = 44100

/** Nada [hz] pada rentang detik yang diberikan, dengan sedikit noise. */
fun tones(seconds: Double, noise: Double, vararg parts: Triple<Double, Double, Pair<Double, Double>>): ShortArray {
  val random = Random(1)
  return ShortArray((seconds * RATE).toInt()) { i ->
    val t = i.toDouble() / RATE
    var v = random.nextGaussian() * noise
    for ((from, to, tone) in parts) if (t >= from && t < to) v += tone.second * sin(2 * PI * tone.first * t)
    v.coerceIn(-32768.0, 32767.0).toInt().toShort()
  }
}

fun ShortArray.toM4a(file: File): File {
  var sent = false
  M4aCodec.encode(file, RATE, size.toLong(), 128_000, {}, {}) { if (sent) null else this.also { sent = true } }
  return file
}

fun File.toSamples(): ShortArray {
  val parts = ArrayList<ShortArray>()
  M4aCodec.decode(this, {}, {}) { parts.add(it) }
  val all = ShortArray(parts.sumOf { it.size })
  var at = 0
  for (p in parts) { p.copyInto(all, at); at += p.size }
  return all
}

fun ShortArray.db(from: Double, to: Double): Double {
  val a = (from * RATE).toInt()
  val b = (to * RATE).toInt()
  var sum = 0.0
  for (i in a until b) sum += this[i].toDouble() * this[i]
  return 10 * log10(sum / (b - a) + 1e-3)
}

/** Kekuatan satu frekuensi (Goertzel), dalam dB. */
fun ShortArray.toneDb(hz: Double, from: Double, to: Double): Double {
  var re = 0.0
  var im = 0.0
  val a = (from * RATE).toInt()
  val b = (to * RATE).toInt()
  for (i in a until b) {
    re += this[i] * kotlin.math.cos(2 * PI * hz * i / RATE)
    im += this[i] * sin(2 * PI * hz * i / RATE)
  }
  return 10 * log10((re * re + im * im) / (b - a).toDouble() / (b - a) + 1e-3)
}
