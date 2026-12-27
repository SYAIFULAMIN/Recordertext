package com.example

import android.Manifest
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import com.example.data.local.RecordingEntity
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.TimedSegment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Menjalankan aplikasi sungguhan: buka rekaman, rekam ulang, lalu equalizer. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
  @get:Rule val compose = createAndroidComposeRule<MainActivity>()
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val context = instrumentation.targetContext
  private val dao = AppDatabase.getInstance(context).studioDao()
  private var id = 0L

  @Before fun seed() = runBlocking {
    instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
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

  private fun tag(name: String) = compose.onNodeWithTag(name)
  private fun waitTag(name: String) = compose.waitUntilAtLeastOneExists(hasTestTag(name), 20_000)

  private fun shot(name: String) {
    compose.waitForIdle()
    Thread.sleep(500)
    val out = instrumentation.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/nara_$name.png")
    ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
  }

  @Test fun alurRekamUlangDanEqualizer() {
    shot("1_studio")
    tag("nav_tab_recordings").performClick()
    waitTag("recording_card_$id")
    tag("recording_card_$id").performClick()
    waitTag("player_retake_button")
    tag("playback_segment_1").performClick()
    tag("player_play_pause_button").performClick()
    tag("player_play_pause_button").performClick()
    tag("playback_segment_1").performClick()
    shot("2_pemutar")

    tag("player_retake_button").performClick()
    waitTag("retake_record_button")
    shot("3_pilih")
    tag("retake_next_sentence").performClick()
    compose.waitForIdle()
    shot("3b_berikutnya")
    compose.onNodeWithText("Di sana, datamu harus lewat sebuah gerbang.").assertIsDisplayed()
    tag("retake_preview_button").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Berhenti"), 5_000)
    compose.waitUntilAtLeastOneExists(hasText("Dengarkan bagian ini"), 10_000)
    tag("retake_record_button").performClick()
    waitTag("retake_finish_button")
    shot("4_rekam")
    Thread.sleep(1200)
    tag("retake_finish_button").performClick()
    // Mikrofon emulator hening, jadi harus ditolak dengan penjelasan, dan rekaman tidak berubah
    waitTag("retake_error")
    shot("5_hening")
    tag("retake_close_button").performClick()
    waitTag("player_equalizer_button")
    // Pemutar masih bisa dipakai setelah kembali
    tag("player_play_pause_button").performClick()
    Thread.sleep(400)
    tag("player_play_pause_button").performClick()

    tag("player_equalizer_button").performClick()
    waitTag("eq_apply_button")
    compose.waitUntil(20_000) { runCatching { tag("eq_apply_button").assertIsEnabled() }.isSuccess }
    shot("6_equalizer")
    tag("eq_preset_Vokal jernih").performClick()
    tag("eq_band_AIR").performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
    tag("eq_save_preset_button").performScrollTo().performClick()
    tag("eq_preset_name").performTextInput("Suaraku")
    shot("7_preset")
    compose.onNode(hasText("Simpan preset") and hasClickAction()).performClick()
    waitTag("eq_preset_Suaraku")
    tag("eq_use_for_new").performScrollTo().performClick()
    shot("8_tersimpan")
    tag("eq_apply_button").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Equalizer aktif"), 20_000)
    shot("9_aktif")
    val saved = runBlocking { dao.getRecording(id)!! }
    assertEquals("-4,-2,0,3,2,6", saved.eqGains)
    assertTrue(File(saved.filePath).exists() && File(saved.rawPath).exists())
  }
}
