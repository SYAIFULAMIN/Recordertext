package com.example

import android.Manifest
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.filters.SdkSuppress
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import com.example.data.local.RecordingEntity
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.TimedSegment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Menjalankan aplikasi sungguhan lewat layanan aksesibilitas, seperti pengguna mengetuk layar. */
@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val automation = instrumentation.uiAutomation
  private val context = instrumentation.targetContext
  private val dao = AppDatabase.getInstance(context).studioDao()
  private var id = 0L

  @Before fun seed() = runBlocking {
    automation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
    val texts = listOf(
      "Kamu buka video, lalu HP mengirim permintaan lewat sinyal.", "Dari menara, permintaanmu lari ke pusat operator.",
      "Di sana, datamu harus lewat sebuah gerbang.", "Videonya datang sebagai potongan kecil bernama paket."
    )
    val folder = File(context.filesDir, "recordings").apply { mkdirs() }
    val parts = Array(24) { i -> Triple(i * 0.5 + 0.08 + (if (i % 6 == 0) 0.3 else 0.0), i * 0.5 + 0.42, (180.0 + i * 13) to (3000.0 + (i * 2711) % 8000)) }
    val file = tones(12.0, 40.0, *parts).toM4a(File(folder, "uji.m4a"))
    val segments = texts.mapIndexed { i, t -> TimedSegment(i, t, 8, i * 3000L, i * 3000L + 3000L) }
    id = dao.insertRecording(
      RecordingEntity(
        title = "Kuotamu tidak hilang begitu saja, ini penyebabnya", filePath = file.absolutePath, durationMs = 12000,
        scriptText = texts.joinToString(" "), timedSegmentsJson = ScriptTimingEngine.serializeSegments(segments),
        wpmUsed = 135, syncMode = "AUTO", wordCount = 32,
        waveformCsv = List(80) { "0,%02d".format(20 + (it * 37) % 75) }.joinToString(",")
      )
    )
  }

  private fun find(node: AccessibilityNodeInfo?, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
    node ?: return null
    if (test(node)) return node
    for (i in 0 until node.childCount) find(node.getChild(i), test)?.let { return it }
    return null
  }

  private fun waitNode(what: String, timeout: Long = 20_000, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
    val end = System.currentTimeMillis() + timeout
    while (System.currentTimeMillis() < end) {
      automation.clearCache() // layar berubah terus saat suara diputar
      find(automation.rootInActiveWindow, test)?.let { return it }
      Thread.sleep(100)
    }
    shot("gagal")
    throw AssertionError("Tidak muncul di layar: $what")
  }

  private fun waitText(text: String, timeout: Long = 20_000) = waitNode(text, timeout) {
    it.text?.toString()?.startsWith(text) == true || it.contentDescription?.toString()?.startsWith(text) == true
  }

  private fun tap(text: String) {
    val end = System.currentTimeMillis() + 20_000
    while (System.currentTimeMillis() < end) {
      var node: AccessibilityNodeInfo? = waitText(text)
      while (node != null && !node.isClickable) node = node.parent
      if (node != null && node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        Thread.sleep(500)
        return
      }
      Thread.sleep(100)
    }
    shot("gagal")
    throw AssertionError("Tidak bisa diketuk: $text")
  }

  private fun shot(name: String) {
    Thread.sleep(700)
    shell("screencap -p /data/local/tmp/nara_$name.png")
  }

  private fun shell(command: String) {
    val out = automation.executeShellCommand(command)
    ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
  }

  @Test fun alurRekamUlangDanEqualizer() {
    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    waitText("Tempel Naskah Narator Anda")
    shot("1_studio")
    tap("Rekaman")
    tap("Kuotamu tidak hilang")
    tap("Jeda pemutaran")
    tap("Dari menara")
    shot("2_pemutar")

    tap("Rekam ulang")
    waitText("Kalimat 2 dari 4")
    shot("3_pilih")
    tap("Kalimat berikutnya")
    waitText("Di sana, datamu")
    tap("Dengarkan bagian ini")
    waitText("Berhenti", 3_000)
    shot("4_dengar")
    waitText("Dengarkan bagian ini", 10_000)
    tap("Rekam ulang bagian ini")
    waitText("Bersiap membaca", 3_000)
    waitText("Selesai membaca")
    shot("5_rekam")
    tap("Selesai membaca")
    // Mikrofon emulator tidak merekam ucapan. Yang diuji: diberi penjelasan atau hasil, tanpa macet
    val outcome = waitNode("hasil rekam ulang") {
      val text = it.text?.toString().orEmpty()
      text.startsWith("Tidak terdengar suara") || text.startsWith("Pakai hasil ini")
    }.text
    println("HASIL rekam ulang di emulator: $outcome")
    shot("6_setelah_rekam")
    com.example.ui.testTake = tones(4.0, 15.0, Triple(1.0, 3.2, 900.0 to 2500.0)).toM4a(File(context.cacheDir, "suntik.m4a"))
    tap("Rekam ulang bagian ini")
    waitText("Selesai membaca")
    tap("Selesai membaca")
    waitText("Pakai hasil ini")
    shot("6b_tinjau")
    tap("Pakai hasil ini")
    waitText("Urungkan")
    shot("6c_diganti")
    val edited = runBlocking { dao.getRecording(id)!! }
    println("HASIL durasi setelah diganti ${edited.durationMs}, segmen ${edited.timedSegmentsJson}")
    assertTrue("${edited.durationMs}", edited.durationMs in 11100..11600)
    tap("Putar rekaman")
    tap("Jeda pemutaran")
    tap("Urungkan")
    Thread.sleep(1500)
    assertEquals(12000L, runBlocking { dao.getRecording(id)!! }.durationMs)
    waitText("Equalizer")
    // Pemutar masih bisa dipakai setelah kembali
    tap("Putar rekaman")
    tap("Jeda pemutaran")

    tap("Equalizer")
    waitText("Berhenti")
    shot("7_equalizer")
    tap("Vokal jernih")
    val slider = waitText("Terang, 10 kHz")
    assertEquals("+1 dB", slider.stateDescription?.toString())
    assertEquals(12f, slider.rangeInfo.max)
    val box = Rect().also { slider.getBoundsInScreen(it) }
    shell("input tap ${box.left + box.width() * 3 / 4} ${box.centerY()}")
    tap("Simpan sebagai preset")
    waitNode("kolom nama") { it.isEditable }.performAction(
      AccessibilityNodeInfo.ACTION_SET_TEXT,
      Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Suaraku") }
    )
    shot("8_nama_preset")
    val save = waitNode("tombol simpan") {
      it.isClickable && it.isEnabled && find(it) { n -> n.text?.toString() == "Simpan preset" } != null
    }
    save.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    waitText("Hapus preset Suaraku")
    tap("Pasang otomatis")
    shot("9_tersimpan")
    tap("Pasang ke rekaman ini")
    waitText("Equalizer aktif")
    shot("a_aktif")
    val saved = runBlocking { dao.getRecording(id)!! }
    println("HASIL equalizer tersimpan: ${saved.eqGains}")
    assertTrue(saved.eqGains, saved.eqGains!!.matches(Regex("-4,-2,0,3,2,[5-7]")))
    assertTrue(File(saved.filePath).exists() && File(saved.rawPath).exists())
  }
}
