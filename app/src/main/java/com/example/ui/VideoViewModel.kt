package com.example.ui

import com.example.data.model.Tone
import android.app.Application
import android.net.Uri
import androidx.annotation.RequiresPermission
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.NoiseReductionLevel
import com.example.audio.M4aCodec
import com.example.audio.TakeSplicer
import com.example.data.local.AppDatabase
import com.example.data.local.VideoProjectEntity
import com.example.data.model.PhrasePacer
import com.example.data.model.SpeechEndDetector
import com.example.data.model.VideoPart
import com.example.data.repository.StudioPreferencesRepository
import com.example.data.repository.VideoExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class VideoPhase { READY, COUNTDOWN, RECORDING, PAUSED, SAVING }

data class VideoRecorderState(
    val partIndex: Int,
    val phase: VideoPhase = VideoPhase.READY,
    val countdown: Int = 3,
    val elapsedMs: Long = 0L,
    /** Frasa yang tampil di titik fokus. */
    val phrase: Int = 0,
    val error: String? = null
)

data class VideoExportState(val projectId: Long, val progress: Float = 0f, val uri: Uri? = null, val error: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class VideoViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getInstance(application).studioDao()
    private val preferences = StudioPreferencesRepository(application)
    private val exporter = VideoExporter(application)
    private val folder = File(application.filesDir, "video")

    private val openId = MutableStateFlow<Long?>(null)
    val projects = dao.observeVideoProjects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val project: StateFlow<VideoProjectEntity?> = openId
        .flatMapLatest { id -> if (id == null) flowOf(null) else dao.observeVideoProject(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _recorder = MutableStateFlow<VideoRecorderState?>(null)

    /** Null bila layar rekam tertutup. */
    val recorder: StateFlow<VideoRecorderState?> = _recorder.asStateFlow()

    private val _export = MutableStateFlow<VideoExportState?>(null)
    val export: StateFlow<VideoExportState?> = _export.asStateFlow()

    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var countdown: Job? = null
    private var exporting: Job? = null
    private var discardTake = false

    fun createProject(title: String, script: String, isLandscape: Boolean) {
        viewModelScope.launch {
            val parts = VideoPart.split(script, preferences.settings.first().wpm)
            if (parts.isEmpty()) return@launch
            val name = title.trim().ifEmpty { Tone.strip(parts[0].text).split(" ").take(5).joinToString(" ") }
            openId.value = dao.insertVideoProject(
                VideoProjectEntity(title = name, isLandscape = isLandscape, partsJson = VideoPart.encode(parts))
            )
        }
    }

    fun openProject(id: Long?) {
        openId.value = id
    }

    fun deleteProject(project: VideoProjectEntity) {
        if (_export.value?.projectId == project.id) cancelExport()
        openId.value = null
        viewModelScope.launch {
            dao.deleteVideoProject(project.id)
            deleteClips(project.parts)
        }
    }

    /** Baris kosong di [text] memecah bagian ini menjadi beberapa. Klip tetap milik potongan pertama. */
    fun editPart(index: Int, text: String, targetMs: Long) = editParts { parts, wpm ->
        val clean = text.trim()
        val pieces = VideoPart.split(clean, wpm)
        val edited = if ("\n\n" in clean) listOf(parts[index].copy(text = pieces[0].text, targetMs = pieces[0].targetMs)) + pieces.drop(1)
        else listOf(parts[index].copy(text = clean, targetMs = targetMs))
        parts.take(index) + edited + parts.drop(index + 1)
    }

    fun addPart(text: String) = editParts { parts, wpm -> parts + VideoPart.split(text, wpm) }

    fun deletePart(index: Int) = editParts { parts, _ -> parts.filterIndexed { i, _ -> i != index } }

    private fun editParts(change: (List<VideoPart>, Int) -> List<VideoPart>) {
        val id = openId.value ?: return
        viewModelScope.launch {
            val wpm = preferences.settings.first().wpm
            val (before, after) = dao.updateVideoParts(id) { change(it, wpm) }
            deleteClips(before - after.toSet(), after)
        }
    }

    private suspend fun deleteClips(removed: List<VideoPart>, kept: List<VideoPart> = emptyList()) = withContext(Dispatchers.IO) {
        (removed.mapNotNull { it.clipPath } - kept.mapNotNull { it.clipPath }.toSet()).forEach { File(it).delete() }
    }

    // --- Rekam ---

    fun openRecorder(partIndex: Int) {
        _export.value = null
        _recorder.value = VideoRecorderState(partIndex)
    }

    /** Dipanggil setiap kamera selesai dibuka, dengan perekam baru. */
    fun onCameraReady(capture: VideoCapture<Recorder>) {
        videoCapture = capture
    }

    fun selectPart(index: Int) {
        _recorder.update { if (it?.phase == VideoPhase.READY) VideoRecorderState(index) else it }
    }

    /** Saat merekam, tombol kembali membatalkan rekaman dulu, baru menutup layar. */
    fun closeRecorder() {
        when (_recorder.value?.phase) {
            VideoPhase.READY -> _recorder.value = null
            VideoPhase.SAVING -> Unit
            else -> discardTake()
        }
    }

    @RequiresPermission(android.Manifest.permission.RECORD_AUDIO)
    fun startTake(rotation: Int) {
        val state = _recorder.value ?: return
        val parts = project.value?.parts ?: return
        val part = parts.getOrNull(state.partIndex) ?: return
        val capture = videoCapture ?: return
        if (state.phase != VideoPhase.READY) return
        // Langsung ditandai, supaya ketukan ganda tidak memulai dua rekaman
        _recorder.value = VideoRecorderState(state.partIndex, VideoPhase.COUNTDOWN)
        countdown = viewModelScope.launch {
            val settings = preferences.settings.first()
            if (settings.countdownEnabled) {
                for (second in 3 downTo 1) {
                    _recorder.update { it?.copy(countdown = second) }
                    delay(850)
                }
            }
            folder.mkdirs()
            val file = File(folder, "klip_${System.currentTimeMillis()}.mp4")
            val detector = SpeechEndDetector(part.targetMs)
            val isFocusing = settings.eyeFocusEnabled && !settings.isBackCamera
            val pacer = if (isFocusing) PhrasePacer(part.text, part.targetMs, PhrasePacer.paceOf(parts)) else null
            discardTake = false
            capture.targetRotation = rotation
            _recorder.update { it?.copy(countdown = 0) }
            recording = capture.output
                .prepareRecording(getApplication(), FileOutputOptions.Builder(file).build())
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(getApplication())) { onRecordEvent(it, file, state.partIndex, detector, pacer) }
        }
    }

    private fun onRecordEvent(
        event: VideoRecordEvent, file: File, index: Int, detector: SpeechEndDetector, pacer: PhrasePacer?
    ) {
        val elapsed = event.recordingStats.recordedDurationNanos / 1_000_000
        when (event) {
            is VideoRecordEvent.Status -> {
                // "Merekam" baru tampil setelah gambar benar-benar tersimpan, supaya kata pertama tidak hilang
                if (elapsed > 0) _recorder.update {
                    it?.copy(elapsedMs = elapsed, phase = if (it.phase == VideoPhase.COUNTDOWN) VideoPhase.RECORDING else it.phase)
                }
                val level = event.recordingStats.audioStats.audioAmplitude.toFloat()
                val isFinished = detector.isFinished(elapsed, level)
                pacer?.advance(elapsed, detector.isSpeaking(elapsed))
                pacer?.let { p -> _recorder.update { it?.copy(phrase = p.index) } }
                // Selama masih ada frasa yang belum tampil, diam berarti menunggu teks, bukan selesai
                if (_recorder.value?.phase == VideoPhase.RECORDING && isFinished && pacer?.isDone != false) finishTake()
            }
            is VideoRecordEvent.Finalize -> {
                recording = null
                // Bila aplikasi ditinggalkan, CameraX menutup file dengan benar. Yang penting ada isinya
                if (!discardTake && elapsed >= MIN_CLIP_MS && file.length() > 0) saveTake(file, index, elapsed)
                else {
                    file.delete()
                    val message = if (discardTake) null else "Rekaman gagal atau terlalu singkat. Coba lagi. (kode ${event.error})"
                    _recorder.update { it?.copy(phase = VideoPhase.READY, elapsedMs = 0, phrase = 0, error = message) }
                }
            }
            else -> Unit
        }
    }

    private fun saveTake(file: File, index: Int, durationMs: Long) {
        _recorder.update { it?.copy(phase = VideoPhase.SAVING) }
        viewModelScope.launch {
            val (start, end) = withContext(Dispatchers.Default) { speechBounds(file, durationMs) }
            val id = openId.value ?: return@launch
            val (before, after) = dao.updateVideoParts(id) { parts ->
                parts.mapIndexed { i, p -> if (i == index) p.copy(clipPath = file.path, startMs = start, endMs = end) else p }
            }
            deleteClips(before, after)
            val next = after.indices.firstOrNull { it > index && after[it].clipPath == null }
                ?: after.indices.firstOrNull { after[it].clipPath == null }
            _recorder.update { if (it == null) null else VideoRecorderState(next ?: index) }
        }
    }

    /** Membuang jeda sebelum kata pertama dan sesudah kata terakhir. Tanpa ucapan, klip dipakai utuh. */
    private fun speechBounds(file: File, durationMs: Long): Pair<Long, Long> {
        val chunks = ArrayList<ShortArray>()
        val range = runCatching {
            val rate = M4aCodec.decode(file, {}, {}) { chunks.add(it) }
            val samples = ShortArray(chunks.sumOf { it.size })
            var position = 0
            for (chunk in chunks) {
                chunk.copyInto(samples, position)
                position += chunk.size
            }
            TakeSplicer.speechRange(samples, rate)?.let { it.first * 1000L / rate to it.last * 1000L / rate }
        }.getOrNull() ?: return 0L to durationMs
        return (range.first - 250).coerceAtLeast(0) to (range.second + 400).coerceAtMost(durationMs)
    }

    fun setVideoNoise(level: NoiseReductionLevel?) {
        viewModelScope.launch { preferences.updateVideoNoise(level) }
    }

    fun setBackCamera(enabled: Boolean) {
        videoCapture = null // yang lama sudah tidak bisa merekam; diisi lagi setelah kamera baru siap
        viewModelScope.launch { preferences.updateBackCamera(enabled) }
    }

    fun setEyeFocus(enabled: Boolean) {
        viewModelScope.launch { preferences.updateEyeFocus(enabled) }
    }

    fun togglePause() {
        val state = _recorder.value ?: return
        if (state.phase == VideoPhase.RECORDING) recording?.pause() else recording?.resume()
        _recorder.value = state.copy(phase = if (state.phase == VideoPhase.RECORDING) VideoPhase.PAUSED else VideoPhase.RECORDING)
    }

    fun finishTake() {
        recording?.stop()
    }

    /** Klip lama bagian ini tetap ada sampai rekaman baru selesai. */
    fun discardTake() {
        countdown?.cancel()
        val active = recording
        if (active == null) {
            _recorder.update { it?.copy(phase = VideoPhase.READY, elapsedMs = 0, phrase = 0) }
        } else {
            discardTake = true
            active.stop()
        }
    }

    // --- Gabungkan ---

    fun exportProject() {
        val target = project.value ?: return
        if (exporting?.isActive == true) return
        _export.value = VideoExportState(target.id)
        exporting = viewModelScope.launch {
            try {
                val uri = exporter.export(target.parts, target.isLandscape, target.title, preferences.settings.first().videoNoise) { p ->
                    _export.update { it?.copy(progress = p) }
                }
                _export.value = VideoExportState(target.id, 1f, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _export.value = VideoExportState(target.id, error = e.message ?: "Video gagal digabungkan. Coba lagi.")
            }
        }
    }

    fun cancelExport() {
        exporting?.cancel()
        _export.value = null
    }

    private companion object {
        const val MIN_CLIP_MS = 500L
    }
}
