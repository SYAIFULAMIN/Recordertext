package com.example

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.audio.EqBand
import com.example.audio.EqSettings
import com.example.data.local.AppDatabase
import com.example.data.local.RecordingEntity
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.TimedSegment
import com.example.data.repository.RecordingEditor
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class RecordingEditorTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  private val folder = File(context.filesDir, "uji_editor")
  private lateinit var db: AppDatabase
  private lateinit var repository: StudioRepository
  private lateinit var editor: RecordingEditor

  @Before fun open() {
    folder.deleteRecursively()
    folder.mkdirs()
    context.deleteDatabase("uji.db")
    db = AppDatabase.build(context, "uji.db")
    repository = StudioRepository(db.studioDao())
    editor = RecordingEditor(context, repository)
  }

  @After fun close() = db.close()

  private suspend fun newRecording(): RecordingEntity {
    // Tiga "kalimat": 300 Hz, 500 Hz, 700 Hz, masing-masing 1 detik dengan jeda
    val file = tones(
      5.0, 15.0, Triple(0.5, 1.5, 300.0 to 8000.0), Triple(2.0, 3.0, 500.0 to 8000.0), Triple(3.5, 4.5, 700.0 to 8000.0)
    ).toM4a(File(folder, "asli.m4a"))
    val segments = listOf(0L to 1750L, 1750L to 3250L, 3250L to 5000L).mapIndexed { i, (a, b) -> TimedSegment(i, "Kalimat $i", 2, a, b) }
    val entity = RecordingEntity(
      title = "Uji", filePath = file.absolutePath, durationMs = 5000, scriptText = "x",
      timedSegmentsJson = ScriptTimingEngine.serializeSegments(segments), wpmUsed = 135, syncMode = "AUTO",
      wordCount = 6, waveformCsv = "0,85,0,10"
    )
    return entity.copy(id = repository.saveRecording(entity))
  }

  @Test fun rekamUlang_hanyaBagianItu_satuFile_danBisaDiurungkan() = runBlocking {
    val recording = newRecording()
    val base = editor.decode(recording.rawPath)
    // Rekaman ulang: 1100 Hz, lebih panjang (1,4 dtk), jauh lebih pelan, dengan jeda di depan
    val take = tones(3.0, 15.0, Triple(0.9, 2.3, 1100.0 to 2500.0)).toM4a(File(context.cacheDir, "take.m4a"))
    val start = base.sampleAt(1750)
    val end = base.sampleAt(3250)
    val result = editor.previewSplice(recording, base, start, end, take)
    val undo = editor.commitSplice(recording.id, result, end, 1) {}

    val all = repository.recordings.first()
    assertEquals(1, all.size)
    val edited = all.single()
    assertEquals(1, folder.listFiles()!!.size)
    val x = File(edited.filePath).toSamples()
    val segments = ScriptTimingEngine.deserializeSegments(edited.timedSegmentsJson)
    val s1 = segments[1].startMs / 1000.0
    val e1 = segments[1].endMs / 1000.0
    val summary = "HASIL durasi ${edited.durationMs}, bagian $s1-$e1, volume baru ${x.toneDb(1100.0, s1 + 0.5, e1 - 0.5)}, " +
      "tetangga ${x.toneDb(300.0, 0.7, 1.3)}, sisa lama ${x.toneDb(500.0, s1, e1)}"
    println(summary)
    assertTrue(summary, abs(edited.durationMs - 5400) < 120)
    assertTrue(summary, abs(x.toneDb(1100.0, s1 + 0.5, e1 - 0.5) - x.toneDb(300.0, 0.7, 1.3)) < 2)
    assertTrue(summary, x.toneDb(500.0, s1, e1) < 25)
    val s2 = segments[2].startMs / 1000.0
    assertTrue(summary, x.toneDb(700.0, s2 + 0.5, s2 + 1.0) > 60)

    val restored = editor.undo(undo)
    assertEquals(recording.filePath, restored.filePath)
    assertEquals(recording.durationMs, repository.getRecording(recording.id)!!.durationMs)
    assertEquals(listOf("asli.m4a"), folder.list()!!.toList())
  }

  @Test fun rekamUlangTanpaSuara_ditolak() = runBlocking {
    val recording = newRecording()
    val base = editor.decode(recording.rawPath)
    val silent = tones(1.5, 5.0).toM4a(File(context.cacheDir, "take.m4a"))
    val error = runCatching { editor.previewSplice(recording, base, 0, 44100, silent) }.exceptionOrNull()
    assertTrue("$error", error?.message.orEmpty().startsWith("Tidak terdengar suara"))
  }

  @Test fun equalizer_tidakMenumpuk_danBisaDilepas() = runBlocking {
    val recording = newRecording()
    val cut = EqSettings.FLAT.with(EqBand.WARMTH, -12)
    editor.applyEq(recording.id, cut)
    val once = repository.getRecording(recording.id)!!
    val drop = File(once.rawPath).toSamples().toneDb(300.0, 0.7, 1.3) - File(once.filePath).toSamples().toneDb(300.0, 0.7, 1.3)
    editor.applyEq(recording.id, cut)
    val twice = repository.getRecording(recording.id)!!
    val dropAgain = File(twice.rawPath).toSamples().toneDb(300.0, 0.7, 1.3) - File(twice.filePath).toSamples().toneDb(300.0, 0.7, 1.3)
    println("HASIL equalizer turun $drop lalu $dropAgain dB")
    assertTrue("$drop", drop > 8)
    assertEquals(drop, dropAgain, 0.3)
    assertEquals(2, folder.listFiles()!!.size)

    // Dinaikkan maksimal: volume dijaga supaya tidak pecah
    val loud = editor.applyEq(recording.id, EqSettings(List(6) { 12 }))
    val peak = File(loud.filePath).toSamples().maxOf { abs(it.toInt()) }
    println("HASIL puncak setelah +12 dB: $peak")
    assertTrue("$peak", peak in 25000..32767)

    // Rekam ulang setelah equalizer: setelannya ikut, sumber dan hasil sama panjang
    val base = editor.decode(loud.rawPath)
    val take = tones(2.0, 15.0, Triple(0.5, 1.5, 900.0 to 6000.0)).toM4a(File(context.cacheDir, "take.m4a"))
    val end = base.sampleAt(3250)
    val spliced = editor.previewSplice(loud, base, base.sampleAt(1750), end, take)
    val undo = editor.commitSplice(loud.id, spliced, end, 1) {}
    assertEquals(loud.eqGains, undo.after.eqGains)
    assertEquals(2, folder.listFiles()!!.size)

    val flat = editor.applyEq(recording.id, EqSettings.FLAT)
    assertNull(flat.eqGains)
    assertEquals(1, folder.listFiles()!!.size)
    repository.deleteRecording(flat)
    assertEquals(0, folder.listFiles()!!.size)
  }

  @Test fun databaseVersiLama_tetapUtuh() = runBlocking {
    context.deleteDatabase("lama.db")
    val path = context.getDatabasePath("lama.db").apply { parentFile!!.mkdirs() }
    SQLiteDatabase.openOrCreateDatabase(path, null).use {
      it.execSQL("CREATE TABLE recordings (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, filePath TEXT NOT NULL, durationMs INTEGER NOT NULL, createdAt INTEGER NOT NULL, scriptText TEXT NOT NULL, timedSegmentsJson TEXT NOT NULL, wpmUsed INTEGER NOT NULL, syncMode TEXT NOT NULL, wordCount INTEGER NOT NULL, waveformCsv TEXT NOT NULL)")
      it.execSQL("CREATE TABLE scripts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, wordCount INTEGER NOT NULL, preferredWpm INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
      it.execSQL("INSERT INTO recordings VALUES (1,'Kuota','/a.m4a',88000,5,'','[]',135,'AUTO',3,'0,85')")
      it.execSQL("INSERT INTO recordings VALUES (2,'Kuota (bersih, sedang)','/b.m4a',88000,6,'','[]',135,'AUTO',3,'0,85')")
      it.version = 1
    }
    val old = AppDatabase.build(context, "lama.db")
    val rows = old.studioDao().observeAllRecordings().first()
    old.close()
    assertEquals(listOf(2L, 1L), rows.map { it.id })
    assertEquals(listOf("MEDIUM", null), rows.map { it.noiseLevel })
    assertEquals("/a.m4a", rows[1].rawPath)
  }

  @Test fun gelombangLama_terbacaBenar() {
    assertEquals(listOf(0.85f, 0.10f, 1f), ScriptTimingEngine.decodeWaveform("0,85,0,10,1,00"))
    val default = java.util.Locale.getDefault()
    java.util.Locale.setDefault(java.util.Locale("id", "ID"))
    try {
      assertEquals(listOf(0.85f, 0.1f), ScriptTimingEngine.decodeWaveform(ScriptTimingEngine.encodeWaveform(listOf(0.85f, 0.1f))))
    } finally {
      java.util.Locale.setDefault(default)
    }
  }
}
