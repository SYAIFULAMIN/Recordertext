package com.example

import android.Manifest
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.example.data.local.AppDatabase
import com.example.data.model.PhrasePacer
import com.example.data.model.SpeechEndDetector
import com.example.data.model.VideoPart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class VideoFlowTest : ScreenTest() {
  private val dao = AppDatabase.getInstance(context).studioDao()

  @Test fun naskahDibagiDanTersimpanUtuh() {
    val byParagraph = VideoPart.split("Satu dua tiga.\n\nEmpat lima.\n \nEnam.", 135)
    assertEquals(listOf("Satu dua tiga.", "Empat lima.", "Enam."), byParagraph.map { it.text })
    val sentence = "Ini kalimat yang panjangnya kira kira sepuluh kata saja ya."
    val grouped = VideoPart.split(List(6) { sentence }.joinToString(" "), 135)
    assertEquals(List(3) { "$sentence $sentence" }, grouped.map { it.text })
    assertEquals(emptyList<VideoPart>(), VideoPart.split(" \n\n ", 135))
    val parts = byParagraph + VideoPart("x", 5000, "/a.mp4", 200, 4000)
    assertEquals(parts, VideoPart.decode(VideoPart.encode(parts)))
  }

  /** Suara pada rentang [voice], sisanya bising ruangan. Mengembalikan waktu berhenti otomatis. */
  private fun stopsAt(targetMs: Long, noise: Float, vararg voice: LongRange): Long? {
    val detector = SpeechEndDetector(targetMs)
    return (0L..30_000L step 50).firstOrNull { t -> detector.isFinished(t, if (voice.any { t in it }) 0.3f else noise) }
  }

  @Test fun berhentiSetelahSelesaiBicara() {
    assertEquals(10_900L, stopsAt(10_000, 0.01f, 500L..9_900L)!!.toLong(), 100)
    // Lebih lambat dari target: tidak terpotong
    assertEquals(14_000L, stopsAt(10_000, 0.01f, 500L..13_000L)!!.toLong(), 100)
    // Jeda napas 2 detik di tengah tidak menghentikan
    assertEquals(11_000L, stopsAt(10_000, 0.01f, 500L..6_000L, 8_000L..10_000L)!!.toLong(), 100)
    // Belum bicara sama sekali
    assertNull(stopsAt(5_000, 0.01f))
  }

  /** Pembaca mengucapkan tiap frasa selama [readMs] sejak frasa itu muncul, lalu diam. Hasil: waktu berhenti. */
  private fun focusStopsAt(readMs: Long, breathMs: Long = 0): Long? {
    val text = "Kamu buka video, lalu HP mengirim permintaan lewat sinyal. Dari menara, permintaanmu lari ke pusat operator."
    val detector = SpeechEndDetector(7_000)
    val pacer = PhrasePacer(text, 7_000)
    var shown = -1
    var since = 0L
    return (0L..60_000L step 50).firstOrNull { t ->
      if (pacer.index != shown) { shown = pacer.index; since = t }
      val level = if (t - since in (300 + breathMs)..(300 + breathMs + readMs)) 0.3f else 0.01f
      val finished = detector.isFinished(t, level)
      pacer.advance(t, detector.isSpeaking(t))
      finished && pacer.isDone
    }?.also { assertEquals(pacer.phrases.lastIndex, shown) }
  }

  @Test fun titikFokusMengikutiPembaca() {
    val text = "Satu dua tiga empat lima enam, tujuh. Delapan"
    assertEquals(text, PhrasePacer.split(text).joinToString(" "))
    assertTrue(PhrasePacer.split(text).all { it.length <= 20 })
    // Pembaca cepat menunggu teks, pembaca lambat bernapas: keduanya selesai sampai frasa terakhir
    assertTrue(focusStopsAt(600)!! in 7_000L..16_000L)
    assertTrue(focusStopsAt(1_500, breathMs = 1_500)!! in 12_000L..30_000L)
  }

  private fun assertEquals(expected: Long, actual: Long, delta: Long) =
    assertTrue("$expected vs $actual", kotlin.math.abs(expected - actual) <= delta)

  private fun record(expectPause: Boolean) {
    tap("Rekam")
    waitText("Merekam", 15_000)
    Thread.sleep(1500)
    if (expectPause) {
      tap("Jeda")
      waitText("Dijeda")
      Thread.sleep(1500)
      tap("Lanjut")
      waitText("Merekam")
      Thread.sleep(1000)
    }
  }

  private fun createProject(title: String, landscape: Boolean) {
    tap("Buat video")
    waitText("Judul")
    if (landscape) tap("Lanskap 16:9")
    val fields = ArrayList<AccessibilityNodeInfo>()
    fun collect(n: AccessibilityNodeInfo?) { n ?: return; if (n.isEditable) fields.add(n); for (i in 0 until n.childCount) collect(n.getChild(i)) }
    collect(automation.rootInActiveWindow)
    listOf(title, "Kamu buka video, lalu HP mengirim permintaan lewat sinyal.\n\nDari menara, permintaanmu lari ke pusat operator.")
      .forEachIndexed { i, text ->
        fields[i].performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
          putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        })
      }
    shot("v0_buat_$title")
    tap("Bagi naskah")
    waitText("Rekam bagian 1")
  }

  private fun size(open: (MediaMetadataRetriever) -> Unit): Triple<Int, Int, Long> {
    val r = MediaMetadataRetriever().also(open)
    fun n(key: Int) = r.extractMetadata(key)!!.toInt()
    val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
    val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
    val turned = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
    assertEquals("yes", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
    return Triple(if (turned) h else w, if (turned) w else h, n(MediaMetadataRetriever.METADATA_KEY_DURATION).toLong())
  }

  @Test fun rekamPerBagianLaluGabungkan() {
    listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
      .forEach { automation.grantRuntimePermission(context.packageName, it) }
    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    tap("Video")
    waitText("Rekam video per bagian")
    shot("v0_kosong")
    // Arah berganti-ganti: perekam pernah macet setelah layar berputar
    for (landscape in listOf(false, true)) {
      val name = if (landscape) "lanskap" else "potret"
      createProject(name, landscape)
      shot("v1_bagian_$name")
      tap("Rekam bagian 1")
      waitText("Bagian 1 dari 2")
      Thread.sleep(2500)
      shot("v2_siap_$name")
      record(expectPause = !landscape)
      shot("v3_rekam_$name")
      tap("Selesai")
      // Otomatis tersimpan dan pindah ke bagian berikutnya
      waitText("Bagian 2 dari 2")
      shell("input keyevent KEYCODE_VOLUME_UP")
      waitText("Merekam", 15_000)
      shell("input keyevent KEYCODE_VOLUME_DOWN")
      waitText("Dijeda")
      shell("input keyevent KEYCODE_VOLUME_DOWN")
      waitText("Merekam")
      Thread.sleep(1500)
      // Dibatalkan, lalu direkam lagi
      tap("Ulangi")
      waitText("Target")
      record(expectPause = false)
      shell("input keyevent KEYCODE_VOLUME_UP")
      waitText("Rekam ulang")
      shell("input keyevent KEYCODE_VOLUME_UP")
      Thread.sleep(1500)
      waitText("Rekam ulang", 1_000)
      shot("v4_selesai_$name")
      tap("Tutup kamera")
      tap("Putar berurutan")
      waitText("Bagian 1 dari 2")
      shot("v5_putar_$name")
      waitText("Bagian 2 dari 2")
      tap("Jeda")
      val (y, left, right) = Triple(1100, 200, 900)
      shell("input swipe $left $y $right $y 300")
      waitText("Bagian 1 dari 2")
      tap("Jeda")
      shell("input swipe $right $y $left $y 300")
      waitText("Bagian 2 dari 2")
      shot("v5_geser_$name")
      tap("Tutup")
      tap("Gabungkan jadi satu video")
      waitText("Tersimpan di Galeri", 120_000)
      shot("v6_galeri_$name")

      val parts = runBlocking { dao.observeVideoProjects().first().first { it.title == name } }.parts
      val clips = parts.map { p -> size { it.setDataSource(p.clipPath) } }
      val merged = context.contentResolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID),
        "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("$name%"), "${MediaStore.Video.Media._ID} DESC"
      )!!.use { c ->
        assertTrue(c.moveToFirst())
        val uri = android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
        size { it.setDataSource(context, uri) }
      }
      println("HASIL video $name: klip $clips, gabungan $merged")
      assertEquals(if (landscape) 1920 to 1080 else 1080 to 1920, merged.first to merged.second)
      clips.forEach { assertEquals(landscape, it.first > it.second) }
      assertEquals(parts.sumOf { it.clipMs }, merged.third, 300)
      // Klip yang dibatalkan tidak menumpuk
      assertEquals(2, File(context.filesDir, "video").listFiles()!!.size)
      tap("Hapus proyek video")
      waitText("Hapus proyek ini?")
      waitNode("tombol hapus") { it.isClickable && find(it) { n -> n.text?.toString() == "Hapus" } != null }
        .performAction(AccessibilityNodeInfo.ACTION_CLICK)
      waitText("Rekam video per bagian")
      Thread.sleep(500)
      assertEquals(0, File(context.filesDir, "video").listFiles()!!.size)
    }
    // Video dari sebelum aplikasi berganti nama
    context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply {
      put(MediaStore.Video.Media.DISPLAY_NAME, "video lama.mp4")
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
      put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NaraStudio")
    })!!.let { uri -> context.contentResolver.openOutputStream(uri)!!.use { it.write(ByteArray(64)) } }
    // Proyek sudah dihapus, tetapi video jadinya tetap ada di riwayat
    tap("Riwayat")
    waitText("Rekaman suara")
    shot("v7_riwayat_suara")
    tap("Video jadi")
    waitText("lanskap")
    waitText("potret")
    waitText("video lama")
    shot("v8_riwayat_video")
  }
}
