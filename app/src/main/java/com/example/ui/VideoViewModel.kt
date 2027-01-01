package com.example.ui

import com.example.data.model.Tone
import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.RequiresPermission
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.audio.AudioRecorderEngine
import com.example.audio.NoiseReductionLevel
import com.example.audio.VoiceTrack
import com.example.audio.M4aCodec
import com.example.audio.TakeSplicer
import com.example.data.local.AppDatabase
import com.example.data.local.VideoProjectEntity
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
    val error: String? = null
)

data class VideoExportState(val projectId: Long, val progress: Float = 0f, val uri: Uri? = null, val error: String? = null)

/** [error] null berarti video masih disalin. */
data class VideoImportState(val error: String? = null)

/** [voice] null berarti suaranya masih disusun. */
data class DubPreview(val fromMs: Long, val voice: Uri? = null)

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

    private val _import = MutableStateFlow<VideoImportState?>(null)
    val import: StateFlow<VideoImportState?> = _import.asStateFlow()

    private val _dubPlayer = MutableStateFlow<ExoPlayer?>(null)

    /** Pemutar video impor. Hanya ada selama layar isi suara terbuka. */
    val dubPlayer: StateFlow<Player?> = _dubPlayer.asStateFlow()

    private val _preview = MutableStateFlow<DubPreview?>(null)
    val preview: StateFlow<DubPreview?> = _preview.asStateFlow()
    private var previewing: Job? = null

    private val mic = AudioRecorderEngine(application)
    private var dubFile: File? = null
    private var dubStartMs = 0L

    /** Selisih mulai antara mikrofon dan gambar, supaya suara jatuh tepat di gambarnya. */
    private var dubLeadMs = 0L

    fun createProject(title: String, script: String, isLandscape: Boolean) {
        viewModelScope.launch {
            val parts = VideoPart.split(script, preferences.settings.first().wpm)
            if (parts.isEmpty()) return@launch
            openId.value = dao.insertVideoProject(
                VideoProjectEntity(title = projectName(title, parts), isLandscape = isLandscape, partsJson = VideoPart.encode(parts))
            )
        }
    }

    private fun projectName(title: String, parts: List<VideoPart>) =
        title.trim().ifEmpty { Tone.strip(parts[0].text).split(" ").take(5).joinToString(" ") }

    /** Video disalin ke aplikasi, supaya proyek tetap utuh walau aslinya dihapus dari galeri. */
    fun importVideo(uri: Uri, title: String, script: String) {
        if (_import.value?.error == null && _import.value != null) return
        _import.value = VideoImportState()
        viewModelScope.launch {
            val file = File(folder, "impor_${System.currentTimeMillis()}.mp4")
            try {
                val parts = VideoPart.split(script, preferences.settings.first().wpm)
                val info = withContext(Dispatchers.IO) { videoInfo(uri) }
                if (info.durationMs > MAX_IMPORT_MS) {
                    _import.value = VideoImportState("Video paling panjang 5 menit. Potong dulu, lalu impor lagi.")
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    folder.mkdirs()
                    getApplication<Application>().contentResolver.openInputStream(uri)!!
                        .use { input -> file.outputStream().use { input.copyTo(it) } }
                }
                openId.value = dao.insertVideoProject(
                    VideoProjectEntity(
                        title = projectName(title, parts), isLandscape = info.isLandscape,
                        partsJson = VideoPart.encode(parts), sourcePath = file.path
                    )
                )
                _import.value = null
            } catch (e: CancellationException) {
                file.delete()
                throw e
            } catch (e: Exception) {
                file.delete()
                _import.value = VideoImportState("Video tidak bisa dibaca, atau penyimpanan HP penuh. Coba video lain.")
            }
        }
    }

    fun dismissImportError() {
        _import.value = null
    }

    private class VideoInfo(val durationMs: Long, val isLandscape: Boolean)

    private fun videoInfo(uri: Uri): VideoInfo {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(getApplication<Application>(), uri)
            fun number(key: Int) = reader.extractMetadata(key)!!.toLong()
            val isWide = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) > number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val isTurned = (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0) % 180 != 0
            return VideoInfo(number(MediaMetadataRetriever.METADATA_KEY_DURATION), isWide != isTurned)
        } finally {
            reader.release()
        }
    }

    fun setSourceVolume(volume: Float) {
        val id = openId.value ?: return
        viewModelScope.launch { dao.setSourceVolume(id, volume) }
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
            project.sourcePath?.let { File(it).delete() }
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
        project.value?.let { target ->
            if (target.sourcePath != null) _dubPlayer.value = ExoPlayer.Builder(getApplication()).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(File(target.sourcePath))), VideoPart.dubStart(target.parts, partIndex))
                prepare()
            }
        }
        _recorder.value = VideoRecorderState(partIndex)
    }

    /** Dipanggil setiap kamera selesai dibuka, dengan perekam baru. */
    fun onCameraReady(capture: VideoCapture<Recorder>) {
        videoCapture = capture
    }

    fun selectPart(index: Int) {
        if (_recorder.value?.phase != VideoPhase.READY) return
        _recorder.value = VideoRecorderState(index)
        val parts = project.value?.parts ?: return
        _dubPlayer.value?.apply {
            pause()
            seekTo(VideoPart.dubStart(parts, index))
        }
    }

    /** Saat merekam, tombol kembali membatalkan rekaman dulu, baru menutup layar. */
    fun closeRecorder() {
        when (_recorder.value?.phase) {
            VideoPhase.READY -> {
                _recorder.value = null
                _dubPlayer.value?.release()
                _dubPlayer.value = null
            }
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
            countDown()
            folder.mkdirs()
            val file = File(folder, "klip_${System.currentTimeMillis()}.mp4")
            val detector = SpeechEndDetector(part.targetMs)
            discardTake = false
            capture.targetRotation = rotation
            _recorder.update { it?.copy(countdown = 0) }
            recording = capture.output
                .prepareRecording(getApplication(), FileOutputOptions.Builder(file).build())
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(getApplication())) { onRecordEvent(it, file, state.partIndex, detector) }
        }
    }

    private suspend fun countDown() {
        if (!preferences.settings.first().countdownEnabled) return
        for (second in 3 downTo 1) {
            _recorder.update { it?.copy(countdown = second) }
            delay(850)
        }
    }

    // --- Isi suara video impor ---

    /** Video berjalan tanpa suara selama merekam, supaya suara aslinya tidak ikut masuk ke mikrofon. */
    fun startDub() {
        val state = _recorder.value ?: return
        val player = _dubPlayer.value ?: return
        if (state.phase != VideoPhase.READY) return
        player.pause()
        if (player.duration in 1..player.currentPosition + MIN_CLIP_MS) {
            _recorder.value = state.copy(error = "Videonya sudah di ujung. Geser dulu ke tempat suara dimulai.")
            return
        }
        dubStartMs = player.currentPosition
        _recorder.value = VideoRecorderState(state.partIndex, VideoPhase.COUNTDOWN)
        countdown = viewModelScope.launch {
            countDown()
            folder.mkdirs()
            val started = mic.startRecording(File(folder, "suara_${System.currentTimeMillis()}.m4a"))
            dubFile = started.getOrNull()
            if (dubFile == null) {
                _recorder.value = VideoRecorderState(state.partIndex, error = "Mikrofon tidak bisa dipakai. Tutup aplikasi lain yang merekam, lalu coba lagi.")
                return@launch
            }
            val micStart = SystemClock.elapsedRealtime()
            player.volume = 0f
            player.play()
            dubLeadMs = 0
            _recorder.update { it?.copy(phase = VideoPhase.RECORDING) }
            while (player.playbackState != Player.STATE_ENDED) {
                delay(50)
                val elapsed = SystemClock.elapsedRealtime() - micStart
                if (dubLeadMs == 0L && player.isPlaying && player.currentPosition > dubStartMs) {
                    dubLeadMs = elapsed - (player.currentPosition - dubStartMs)
                }
                _recorder.update { it?.copy(elapsedMs = elapsed) }
            }
            finishDub()
        }
    }

    private fun stopDubVideo(player: ExoPlayer) {
        player.pause()
        player.volume = 1f
    }

    fun finishDub() {
        val state = _recorder.value ?: return
        val player = _dubPlayer.value ?: return
        if (state.phase != VideoPhase.RECORDING) return
        _recorder.value = state.copy(phase = VideoPhase.SAVING)
        val running = countdown
        stopDubVideo(player)
        val file = mic.stopAndSave()
        viewModelScope.launch {
            if (file == null || state.elapsedMs < MIN_CLIP_MS) {
                file?.delete()
                player.seekTo(dubStartMs)
                _recorder.value = VideoRecorderState(state.partIndex, error = "Rekaman gagal atau terlalu singkat. Coba lagi.")
                return@launch
            }
            val (start, end) = withContext(Dispatchers.Default) { speechBounds(file, state.elapsedMs) }
            val at = dubStartMs - dubLeadMs + start
            // Suara sebelum gambar pertama tidak punya tempat, jadi dipotong
            val take = { p: VideoPart ->
                p.copy(clipPath = file.path, startMs = start - at.coerceAtMost(0), endMs = end, atMs = at.coerceAtLeast(0))
            }
            val id = openId.value ?: return@launch
            val (before, after) = dao.updateVideoParts(id) { parts -> parts.mapIndexed { i, p -> if (i == state.partIndex) take(p) else p } }
            deleteClips(before, after)
            val next = nextEmpty(after, state.partIndex) ?: state.partIndex
            player.seekTo(VideoPart.dubStart(after, next))
            _recorder.value = VideoRecorderState(next)
        }
        running?.cancel()
    }

    fun discardDub() {
        countdown?.cancel()
        mic.cancelAndDelete()
        _dubPlayer.value?.let {
            stopDubVideo(it)
            it.seekTo(dubStartMs)
        }
        _recorder.update { it?.let { state -> VideoRecorderState(state.partIndex) } }
    }

    fun openPreview(fromMs: Long) {
        val target = project.value ?: return
        _dubPlayer.value?.pause()
        _preview.value = DubPreview(fromMs)
        previewing?.cancel()
        previewing = viewModelScope.launch {
            val voice = File(getApplication<Application>().cacheDir, "video/pratinjau.wav")
            val isBuilt = runCatching { writeVoice(target, voice) }.isSuccess
            _preview.update { if (isBuilt) it?.copy(voice = Uri.fromFile(voice)) else null }
        }
    }

    fun closePreview() {
        previewing?.cancel()
        _preview.value = null
    }

    private suspend fun writeVoice(target: VideoProjectEntity, file: File) {
        val noise = preferences.settings.first().videoNoise
        withContext(Dispatchers.Default) {
            VoiceTrack.write(target.parts, videoInfo(Uri.fromFile(File(target.sourcePath!!))).durationMs, noise, file)
        }
    }

    override fun onCleared() {
        mic.cancelAndDelete()
        _dubPlayer.value?.release()
    }

    private fun onRecordEvent(event: VideoRecordEvent, file: File, index: Int, detector: SpeechEndDetector) {
        val elapsed = event.recordingStats.recordedDurationNanos / 1_000_000
        when (event) {
            is VideoRecordEvent.Status -> {
                // "Merekam" baru tampil setelah gambar benar-benar tersimpan, supaya kata pertama tidak hilang
                if (elapsed > 0) _recorder.update {
                    it?.copy(elapsedMs = elapsed, phase = if (it.phase == VideoPhase.COUNTDOWN) VideoPhase.RECORDING else it.phase)
                }
                val level = event.recordingStats.audioStats.audioAmplitude.toFloat()
                val isFinished = detector.isFinished(elapsed, level)
                if (_recorder.value?.phase == VideoPhase.RECORDING && isFinished) finishTake()
            }
            is VideoRecordEvent.Finalize -> {
                recording = null
                // Bila aplikasi ditinggalkan, CameraX menutup file dengan benar. Yang penting ada isinya
                if (!discardTake && elapsed >= MIN_CLIP_MS && file.length() > 0) saveTake(file, index, elapsed)
                else {
                    file.delete()
                    val message = if (discardTake) null else "Rekaman gagal atau terlalu singkat. Coba lagi. (kode ${event.error})"
                    _recorder.update { it?.copy(phase = VideoPhase.READY, elapsedMs = 0, error = message) }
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
            _recorder.update { if (it == null) null else VideoRecorderState(nextEmpty(after, index) ?: index) }
        }
    }

    private fun nextEmpty(parts: List<VideoPart>, index: Int): Int? =
        parts.indices.firstOrNull { it > index && parts[it].clipPath == null } ?: parts.indices.firstOrNull { parts[it].clipPath == null }

    /** Membuang jeda sebelum kata pertama dan sesudah kata terakhir. Tanpa ucapan, klip dipakai utuh. */
    private fun speechBounds(file: File, durationMs: Long): Pair<Long, Long> {
        val range = runCatching {
            val (samples, rate) = M4aCodec.decodeAll(file)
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
        if (_dubPlayer.value != null) return discardDub()
        countdown?.cancel()
        val active = recording
        if (active == null) {
            _recorder.update { it?.copy(phase = VideoPhase.READY, elapsedMs = 0) }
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
                val onProgress = { p: Float -> _export.update { it?.copy(progress = p) } }
                val uri = if (target.sourcePath != null) {
                    val voice = File(getApplication<Application>().cacheDir, "video/suara.wav")
                    try {
                        writeVoice(target, voice)
                        exporter.exportDub(File(target.sourcePath), voice, target.sourceVolume, target.title, onProgress)
                    } finally {
                        voice.delete()
                    }
                } else exporter.export(target.parts, target.isLandscape, target.title, preferences.settings.first().videoNoise, onProgress)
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
        const val MAX_IMPORT_MS = 5 * 60_000L + 999
    }
}
