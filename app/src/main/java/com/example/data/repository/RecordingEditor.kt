package com.example.data.repository

import android.content.Context
import com.example.audio.AudioNoiseCleaner
import com.example.audio.EqSettings
import com.example.audio.M4aCodec
import com.example.audio.NoiseReductionLevel
import com.example.audio.PcmClip
import com.example.audio.SpliceResult
import com.example.audio.TakeSplicer
import com.example.audio.VoiceEqualizer
import com.example.audio.toBytes
import com.example.data.local.RecordingEntity
import com.example.data.model.ScriptTimingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Semua perubahan pada file rekaman. Urutannya selalu: tulis file baru, catat di database, baru
 * singkirkan file lama. Jadi bila aplikasi tertutup di tengah jalan, rekaman tetap utuh.
 */
class RecordingEditor(context: Context, private val repository: StudioRepository) {
    private val cacheDir = context.cacheDir
    private val undoDir = File(cacheDir, "undo")

    suspend fun decode(path: String, onProgress: (Float) -> Unit = {}): PcmClip = withContext(Dispatchers.Default) {
        val pcm = File.createTempFile("edit_", ".pcm", cacheDir)
        try {
            val rate = pcm.outputStream().buffered().use { out ->
                M4aCodec.decode(File(path), { ensureActive() }, onProgress) { out.write(it.toBytes()) }
            }
            PcmClip(pcm, rate).also { if (it.sampleCount == 0L) throw IOException("Rekaman kosong") }
        } catch (t: Throwable) {
            pcm.delete()
            throw t
        }
    }

    /** Memasang [settings] dari suara sebelum equalizer, jadi mengganti setelan tidak menumpuk. */
    suspend fun applyEq(recordingId: Long, settings: EqSettings, onProgress: (Float) -> Unit = {}): RecordingEntity =
        lock.withLock {
            val recording = load(recordingId)
            val updated = if (settings.isFlat) {
                recording.copy(filePath = recording.rawPath, sourcePath = null, eqGains = null)
            } else {
                val clip = decode(recording.rawPath) { onProgress(it * 0.3f) }
                try {
                    val target = newFile(recording, "eq")
                    encode(clip, target, settings) { onProgress(0.3f + it * 0.7f) }
                    recording.copy(
                        filePath = target.absolutePath,
                        sourcePath = recording.rawPath,
                        eqGains = settings.encode()
                    )
                } finally {
                    clip.file.delete()
                }
            }
            repository.saveRecording(updated)
            (filesOf(recording) - filesOf(updated)).forEach { File(it).delete() }
            updated
        }

    /** Menyimpan salinan tanpa noise sebagai rekaman baru, dengan equalizer yang sama. */
    suspend fun removeNoise(recordingId: Long, level: NoiseReductionLevel, onProgress: (Float) -> Unit): RecordingEntity {
        val copy = lock.withLock {
            val recording = load(recordingId)
            val target = newFile(recording, "bersih")
            AudioNoiseCleaner(cacheDir).clean(File(recording.rawPath), target, level, onProgress)
            val clean = recording.copy(
                id = 0L,
                title = "${recording.title} (bersih, ${level.label.lowercase()})",
                filePath = target.absolutePath,
                sourcePath = null,
                eqGains = null,
                noiseLevel = level.name,
                createdAt = System.currentTimeMillis()
            )
            clean.copy(id = repository.saveRecording(clean)) to EqSettings.decode(recording.eqGains)
        }
        return copy.second?.let { applyEq(copy.first.id, it) } ?: copy.first
    }

    /** Menyusun rekaman utuh dengan bagian [start]..[end] diganti isi [take]. Belum disimpan. */
    suspend fun previewSplice(recording: RecordingEntity, base: PcmClip, start: Long, end: Long, take: File): SpliceResult =
        withContext(Dispatchers.Default) {
            val takeClip = decode(take.absolutePath)
            try {
                if (takeClip.sampleRate != base.sampleRate) throw IOException("Format rekaman ulang berbeda")
                val samples = takeClip.read(0, takeClip.sampleCount)
                if (!TakeSplicer.hasSpeech(samples, base.sampleRate)) {
                    throw IOException("Tidak terdengar suara. Coba rekam lagi lebih dekat ke mikrofon.")
                }
                val level = NoiseReductionLevel.entries.firstOrNull { it.name == recording.noiseLevel }
                val clean = if (level != null) AudioNoiseCleaner.cleanSamples(samples, level) else samples
                TakeSplicer.splice(base, start, end, clean, File.createTempFile("edit_", ".pcm", cacheDir))
            } finally {
                takeClip.file.delete()
            }
        }

    /** Menyimpan hasil sambungan ke rekaman yang sama. File lama disimpan sementara untuk [undo]. */
    suspend fun commitSplice(
        recordingId: Long,
        result: SpliceResult,
        end: Long,
        segmentIndex: Int,
        onProgress: (Float) -> Unit
    ): Undo = lock.withLock {
        val recording = load(recordingId)
        val eq = EqSettings.decode(recording.eqGains)
        val source = newFile(recording, "edit")
        encode(result.clip, source, null) { onProgress(if (eq == null) it else it * 0.5f) }
        val output = if (eq == null) source else newFile(recording, "eq").also { target ->
            encode(result.clip, target, eq) { onProgress(0.5f + it * 0.5f) }
        }
        fun ms(samples: Long) = samples * 1000 / result.clip.sampleRate
        val updated = recording.copy(
            filePath = output.absolutePath,
            sourcePath = if (eq == null) null else source.absolutePath,
            durationMs = result.clip.durationMs,
            timedSegmentsJson = ScriptTimingEngine.serializeSegments(
                ScriptTimingEngine.retimeAfterSplice(
                    ScriptTimingEngine.deserializeSegments(recording.timedSegmentsJson),
                    segmentIndex, ms(result.start), ms(end), ms(result.newLength)
                )
            ),
            waveformCsv = withContext(Dispatchers.Default) {
                ScriptTimingEngine.waveformFromEnvelope(result.clip.envelope())
            }
        )
        repository.saveRecording(updated)
        clearUndo()
        undoDir.mkdirs()
        val kept = filesOf(recording).associateWith { File(undoDir, File(it).name) }
        kept.forEach { (path, backup) -> File(path).renameTo(backup) }
        Undo(recording, updated, kept)
    }

    suspend fun undo(undo: Undo): RecordingEntity = lock.withLock {
        val current = load(undo.before.id)
        undo.files.forEach { (path, backup) ->
            if (!backup.renameTo(File(path))) throw IOException("Versi sebelumnya sudah tidak ada")
        }
        val restored = undo.before.copy(title = current.title)
        repository.saveRecording(restored)
        (filesOf(current) - filesOf(restored)).forEach { File(it).delete() }
        restored
    }

    fun clearUndo() {
        undoDir.deleteRecursively()
    }

    /** Sisa file sementara bila aplikasi pernah tertutup paksa. */
    fun clearTemporaryFiles() {
        clearUndo()
        cacheDir.listFiles()?.filter { it.name.startsWith("edit_") || it.name.startsWith("denoise_") }
            ?.forEach { it.delete() }
    }

    class Undo(val before: RecordingEntity, val after: RecordingEntity, internal val files: Map<String, File>)

    private suspend fun encode(clip: PcmClip, target: File, eq: EqSettings?, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.Default) {
            val equalizer = eq?.let { VoiceEqualizer(clip.sampleRate, it) }
            if (equalizer != null) {
                // Putaran pertama hanya mengukur puncak, supaya hasilnya tidak pecah
                val probe = VoiceEqualizer(clip.sampleRate, eq)
                val next = clip.reader()
                while (true) {
                    ensureActive()
                    val part = next() ?: break
                    probe.process(part, part.size)
                }
                if (probe.peak > VoiceEqualizer.SAFE_PEAK) equalizer.outputGain = VoiceEqualizer.SAFE_PEAK / probe.peak
            }
            try {
                val next = clip.reader()
                M4aCodec.encode(
                    target, clip.sampleRate, clip.sampleCount, AudioNoiseCleaner.BIT_RATE,
                    { ensureActive() }, onProgress
                ) { next()?.also { equalizer?.process(it, it.size) } }
            } catch (t: Throwable) {
                target.delete()
                throw t
            }
        }

    private suspend fun load(id: Long) = repository.getRecording(id) ?: throw IOException("Rekaman sudah dihapus")

    private fun filesOf(recording: RecordingEntity) = setOf(recording.filePath, recording.rawPath)

    private fun newFile(recording: RecordingEntity, tag: String): File {
        val folder = File(recording.filePath).parentFile
        return File(folder, "nara_${recording.id}_${tag}_${System.nanoTime()}.m4a")
    }

    private companion object {
        /** Satu perubahan pada satu waktu, supaya dua proses tidak menimpa rekaman yang sama. */
        val lock = Mutex()
    }
}
