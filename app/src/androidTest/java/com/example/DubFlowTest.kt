package com.example

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.example.audio.M4aCodec
import com.example.audio.VoiceTrack
import com.example.data.local.AppDatabase
import com.example.data.model.VideoPart
import com.example.data.repository.VideoExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** hp.mp4: 12 detik, direkam tegak seperti HP (640x360 diputar 90 derajat), suara aslinya nada 880 Hz stereo 48 kHz. */
@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class DubFlowTest : ScreenTest() {
  private val dao = AppDatabase.getInstance(context).studioDao()
  private val source = File(context.cacheDir, "hp.mp4").apply {
    instrumentation.context.assets.open("hp.mp4").use { input -> outputStream().use { input.copyTo(it) } }
  }

  @Test fun letakBagianDanTumpangTindih() {
    val filled = VideoPart("a", 5000, "/a", 200, 3200, 1000)
    val empty = VideoPart("b", 5000)
    assertEquals(4000L, VideoPart.dubStart(listOf(filled, empty), 1))
    assertEquals(0L, VideoPart.dubStart(listOf(empty, filled), 0))
    assertEquals(1, VideoPart.overlapping(listOf(filled, filled.copy(atMs = 3000)), 0))
    assertNull(VideoPart.overlapping(listOf(filled, filled.copy(atMs = 3900), empty), 0))
    assertEquals(listOf(filled, empty), VideoPart.decode(VideoPart.encode(listOf(filled, empty))))
  }

  private fun saved(uri: Uri) = File(context.cacheDir, "uji_isi.mp4").also { file ->
    context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
  }

  /** Jumlah byte gambar: sama persis berarti gambarnya disalin, tidak dibuat ulang. */
  private fun videoBytes(file: File): Long {
    val extractor = MediaExtractor().apply { setDataSource(file.path) }
    extractor.selectTrack((0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") })
    var sum = 0L
    do sum += extractor.sampleSize.coerceAtLeast(0) while (extractor.advance())
    extractor.release()
    return sum
  }

  private fun info(file: File, key: Int) = MediaMetadataRetriever().run {
    setDataSource(file.path)
    extractMetadata(key)!!.toInt().also { release() }
  }

  @Test fun suaraJatuhDiWaktunya() = runBlocking {
    val take = tones(3.0, 0.0, Triple(1.0, 2.0, 440.0 to 9000.0)).toM4a(File(context.cacheDir, "uji_take.m4a"))
    // Nada 440 Hz harus terdengar di detik 2 sampai 3, dan 7 sampai 8
    val parts = listOf(VideoPart("a", 1000, take.path, 1000, 2000, 2000), VideoPart("b", 1000, take.path, 500, 2500, 6500))
    val voice = File(context.cacheDir, "uji_suara.wav")
    VoiceTrack.write(parts, 12_000, null, voice)
    val original = HashMap<Float, Double>()
    for (volume in listOf(0f, 0.2f, 1f)) {
      val uri = withContext(Dispatchers.Main) { VideoExporter(context).exportDub(source, voice, volume, "uji isi") {} }
      val file = saved(uri)
      context.contentResolver.delete(uri, null, null)
      val (samples, rate) = M4aCodec.decodeAll(file)
      fun tone(hz: Double, from: Double, to: Double) = samples.toneDb(hz * RATE / rate, from * rate / RATE, to * rate / RATE)
      val inside = listOf(tone(440.0, 2.1, 2.9), tone(440.0, 7.1, 7.9))
      val outside = listOf(tone(440.0, 0.5, 1.9), tone(440.0, 3.1, 6.9), tone(440.0, 8.1, 11.0))
      original[volume] = tone(880.0, 4.0, 6.0)
      val summary = "HASIL isi suara $volume: di dalam $inside, di luar $outside, asli ${original[volume]}, rate $rate, " +
        "gambar ${videoBytes(source)} -> ${videoBytes(file)}, durasi ${info(file, MediaMetadataRetriever.METADATA_KEY_DURATION)}"
      println(summary)
      assertTrue(summary, inside.min() - outside.max() > 25)
      assertTrue(summary, kotlin.math.abs(inside[0] - inside[1]) < 1)
      assertEquals(summary, videoBytes(source), videoBytes(file))
      assertEquals(90, info(file, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180)
      assertTrue(summary, info(file, MediaMetadataRetriever.METADATA_KEY_DURATION) in 11_800..12_300)
    }
    println("HASIL asli $original")
    assertEquals(14.0, original[1f]!! - original[0.2f]!!, 1.5)
    assertTrue(original[0.2f]!! - original[0f]!! > 20)
  }

  @Test fun imporIsiSuaraLaluSimpan() {
    automation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
    val resolver = context.contentResolver
    resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
      put(MediaStore.Video.Media.DISPLAY_NAME, "dari kamera.mp4")
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
      put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/Camera")
    })!!.let { uri -> resolver.openOutputStream(uri)!!.use { out -> source.inputStream().use { it.copyTo(out) } } }
    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    tap("Video")
    shot("d0_kosong")
    tap("Impor video")
    Thread.sleep(4000)
    shot("d1_pemilih")
    waitNode("video di pemilih") {
      val label = it.contentDescription?.toString().orEmpty()
      it.packageName != context.packageName && (label.startsWith("Video taken") || label.startsWith("Media taken") || label.startsWith("Photo taken"))
    }.let { node -> android.graphics.Rect().also(node::getBoundsInScreen) }.let { shell("input tap ${it.centerX()} ${it.centerY()}") }
    waitText("Judul")
    shot("d2_naskah")
    val fields = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
    find(automation.rootInActiveWindow) { if (it.isEditable) fields.add(it); false }
    listOf("isi suara", "Ini tambang dari udara.\n\nTruk ini sebesar rumah.").forEachIndexed { i, text ->
      fields[i].performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
        putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
      })
    }
    tap("Bagi naskah")
    waitText("Isi suara bagian 1")
    shot("d3_proyek")
    tap("Isi suara bagian 1")
    waitText("Suara mulai di 0:00")
    Thread.sleep(1500)
    shot("d4_siap")
    tap("Rekam suara")
    waitText("Merekam", 15_000)
    Thread.sleep(2500)
    shot("d5_rekam")
    tap("Selesai")
    waitText("Bagian 2 dari 2")
    // Dibatalkan, lalu diulang. Rekaman bagian 1 harus tetap ada
    shell("input keyevent KEYCODE_VOLUME_UP")
    waitText("Merekam", 15_000)
    tap("Ulangi")
    waitText("Suara mulai di")
    tap("Rekam suara")
    tap("Batal")
    waitText("Suara mulai di")
    tap("Rekam suara")
    waitText("Merekam", 15_000)
    // Tidak ditekan Selesai: berhenti sendiri saat videonya habis
    waitText("Rekam ulang", 30_000)
    shot("d6_selesai")
    tap("Dengarkan")
    Thread.sleep(3000)
    shot("d7_dengarkan")
    tap("Tutup")
    tap("Tutup isi suara")
    tap("Pelankan")
    shot("d8_simpan")
    val project = runBlocking { dao.observeVideoProjects().first().first { it.title == "isi suara" } }
    println("HASIL bagian ${project.parts}, asli ${project.sourceVolume}")
    assertFalse(project.isLandscape)
    assertEquals(0.2f, project.sourceVolume)
    assertTrue(project.parts.all { File(it.clipPath!!).length() > 0 })
    assertTrue(project.parts[1].atMs >= project.parts[0].atMs + project.parts[0].clipMs - 50)
    assertEquals(12_000.0, (project.parts[1].atMs + project.parts[1].clipMs).toDouble(), 500.0)
    tap("Simpan video")
    waitText("Tersimpan di Galeri", 60_000)
    shot("d9_galeri")
    resolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID),
      "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("isi suara%"), null)!!.use {
      assertTrue(it.moveToFirst())
      val file = saved(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, it.getLong(0)))
      assertEquals(videoBytes(source), videoBytes(file))
    }
    // Video salinan dan dua rekaman, tidak ada sisa rekaman yang dibatalkan
    assertEquals(3, File(context.filesDir, "video").listFiles()!!.size)
    tap("Hapus proyek video")
    confirmDelete()
    waitText("Rekam video per bagian")
    Thread.sleep(500)
    assertEquals(0, File(context.filesDir, "video").listFiles()!!.size)
  }
}
