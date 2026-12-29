package com.example.ui

import com.example.data.model.Tone
import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioPlayerEngine
import com.example.audio.AudioRecorderEngine
import com.example.audio.NoiseReductionLevel
import com.example.audio.PlaybackState
import com.example.data.local.AppDatabase
import com.example.data.local.RecordingEntity
import com.example.data.local.ScriptEntity
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.SyncMode
import com.example.data.model.TimedSegment
import com.example.data.repository.RecordingEditor
import com.example.data.repository.StudioPreferencesRepository
import com.example.data.repository.StudioRepository
import com.example.data.repository.TeleprompterSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RecordingPhase {
    IDLE,
    COUNTDOWN,
    RECORDING,
    PAUSED
}

/** Proses hilangkan noise yang sedang berjalan. [progress] 0..1 */
data class NoiseCleaningState(val recordingId: Long, val progress: Float)

data class StudioUiState(
    val recordingPhase: RecordingPhase = RecordingPhase.IDLE,
    val countdownSeconds: Int = 3,
    val elapsedMs: Long = 0L,
    val targetDurationSec: Int? = null,
    val segments: List<TimedSegment> = emptyList(),
    val estimatedTotalMs: Long = 0L,
    val activeSegmentIndex: Int = 0,
    val activeSegmentProgress: Float = 0f,
    val liveWaveform: List<Float> = List(42) { 0.08f },
    val wordCount: Int = 0,
    val snackbarMessage: String? = null,
    val lastSavedRecordingId: Long? = null
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val repository = StudioRepository(database.studioDao())
    private val prefsRepo = StudioPreferencesRepository(application)
    private val recorderEngine = AudioRecorderEngine(application)
    private val playerEngine = AudioPlayerEngine()
    private val editor = RecordingEditor(application, repository)

    val settings: StateFlow<TeleprompterSettings> = prefsRepo.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = TeleprompterSettings()
    )

    val recordings: StateFlow<List<RecordingEntity>> = repository.recordings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val scripts: StateFlow<List<ScriptEntity>> = repository.scripts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val playbackState: StateFlow<PlaybackState> = playerEngine.state

    private val _studioState = MutableStateFlow(StudioUiState())
    val studioState: StateFlow<StudioUiState> = _studioState.asStateFlow()

    private val _noiseCleaning = MutableStateFlow<NoiseCleaningState?>(null)
    val noiseCleaning: StateFlow<NoiseCleaningState?> = _noiseCleaning.asStateFlow()

    private var timerJob: Job? = null
    private var countdownJob: Job? = null
    private var playbackPollJob: Job? = null

    private var recordingStartRealtimeMs: Long = 0L
    private var accumulatedElapsedMs: Long = 0L
    private val recordedAmplitudeHistory = mutableListOf<Float>()

    // Tracks actual timestamp per segment during TAP mode or manual jump
    private var tapCapturedSegments: MutableList<TimedSegment> = mutableListOf()

    init {
        viewModelScope.launch {
            prefsRepo.settings.collect { pref ->
                if (_studioState.value.recordingPhase == RecordingPhase.IDLE) {
                    recomputeSegments(
                        text = pref.activeScriptText,
                        wpm = pref.wpm,
                        targetDurationSec = _studioState.value.targetDurationSec
                    )
                }
            }
        }
    }

    private fun recomputeSegments(text: String, wpm: Int, targetDurationSec: Int?) {
        val targetMs = targetDurationSec?.let { it * 1000L }
        val parsed = ScriptTimingEngine.parseAndTimeScript(
            rawText = text,
            wordsPerMinute = wpm,
            targetDurationMs = targetMs
        )
        _studioState.update { state ->
            state.copy(
                segments = parsed,
                estimatedTotalMs = ScriptTimingEngine.estimateTotalDurationMs(parsed),
                wordCount = ScriptTimingEngine.countWords(text),
                activeSegmentIndex = 0,
                activeSegmentProgress = 0f
            )
        }
    }

    fun updateActiveScript(title: String, text: String) {
        viewModelScope.launch {
            prefsRepo.updateActiveScript(title.trim(), text)
        }
    }

    fun loadSampleScript() {
        viewModelScope.launch {
            prefsRepo.updateActiveScript(
                title = ScriptTimingEngine.SAMPLE_TITLE,
                text = ScriptTimingEngine.SAMPLE_NARRATOR_SCRIPT
            )
            postSnackbar("Contoh naskah dimuat ke teleprompter")
        }
    }

    fun clearActiveScript() {
        if (_studioState.value.recordingPhase != RecordingPhase.IDLE) return
        viewModelScope.launch {
            prefsRepo.updateActiveScript("", "")
            _studioState.update { it.copy(targetDurationSec = null) }
        }
    }

    fun updateWpm(wpm: Int) {
        viewModelScope.launch {
            prefsRepo.updateWpm(wpm)
            if (_studioState.value.recordingPhase == RecordingPhase.IDLE) {
                recomputeSegments(settings.value.activeScriptText, wpm, _studioState.value.targetDurationSec)
            }
        }
    }

    fun setTargetDurationSec(seconds: Int?) {
        val sanitized = seconds?.coerceIn(5, 3600)
        _studioState.update { it.copy(targetDurationSec = sanitized) }
        if (_studioState.value.recordingPhase == RecordingPhase.IDLE) {
            recomputeSegments(settings.value.activeScriptText, settings.value.wpm, sanitized)
        }
    }

    fun updateFontSize(sizeSp: Int) {
        viewModelScope.launch { prefsRepo.updateFontSize(sizeSp) }
    }

    fun updateCountdownEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateCountdownEnabled(enabled) }
    }

    fun updateSyncMode(mode: SyncMode) {
        viewModelScope.launch { prefsRepo.updateSyncMode(mode) }
    }

    fun updateToneMarks(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateToneMarks(enabled) }
    }

    fun updateLightTheme(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateLightTheme(enabled) }
    }

    fun updateFocusDimming(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateFocusDimming(enabled) }
    }

    fun onStartRecordingClicked() {
        if (_studioState.value.recordingPhase != RecordingPhase.IDLE) return
        // Pause any playing audio before recording
        playerEngine.pause()
        stopPlaybackPolling()

        if (settings.value.countdownEnabled) {
            startCountdownThenRecord()
        } else {
            beginActualRecording()
        }
    }

    private fun startCountdownThenRecord() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            _studioState.update {
                it.copy(
                    recordingPhase = RecordingPhase.COUNTDOWN,
                    countdownSeconds = 3,
                    elapsedMs = 0L,
                    activeSegmentIndex = 0,
                    activeSegmentProgress = 0f
                )
            }
            for (sec in 3 downTo 1) {
                _studioState.update { it.copy(countdownSeconds = sec) }
                delay(850L)
            }
            beginActualRecording()
        }
    }

    fun cancelCountdownOrRecording() {
        countdownJob?.cancel()
        timerJob?.cancel()
        recorderEngine.cancelAndDelete()
        recordedAmplitudeHistory.clear()
        tapCapturedSegments.clear()
        accumulatedElapsedMs = 0L
        _studioState.update {
            it.copy(
                recordingPhase = RecordingPhase.IDLE,
                elapsedMs = 0L,
                activeSegmentIndex = 0,
                activeSegmentProgress = 0f,
                liveWaveform = List(42) { 0.08f }
            )
        }
    }

    private fun beginActualRecording() {
        val result = recorderEngine.startRecording()
        if (result.isFailure) {
            _studioState.update {
                it.copy(
                    recordingPhase = RecordingPhase.IDLE,
                    snackbarMessage = "Gagal mengakses mikrofon: ${result.exceptionOrNull()?.localizedMessage ?: "Periksa izin mikrofon"}"
                )
            }
            return
        }

        val currentSegments = _studioState.value.segments
        tapCapturedSegments = currentSegments.mapIndexed { idx, seg ->
            if (idx == 0) seg.copy(startMs = 0L) else seg
        }.toMutableList()

        recordedAmplitudeHistory.clear()
        accumulatedElapsedMs = 0L
        recordingStartRealtimeMs = SystemClock.elapsedRealtime()

        _studioState.update {
            it.copy(
                recordingPhase = RecordingPhase.RECORDING,
                elapsedMs = 0L,
                activeSegmentIndex = 0,
                activeSegmentProgress = 0f,
                liveWaveform = List(42) { 0.08f }
            )
        }
        startRecordingTicker()
    }

    private fun startRecordingTicker() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            var tickCount = 0
            while (isActive && _studioState.value.recordingPhase == RecordingPhase.RECORDING) {
                val now = SystemClock.elapsedRealtime()
                val elapsed = accumulatedElapsedMs + (now - recordingStartRealtimeMs)
                val amp = recorderEngine.readNormalizedAmplitude()

                tickCount++
                if (tickCount % 3 == 0) {
                    recordedAmplitudeHistory.add(amp)
                }

                val mode = settings.value.syncMode
                val segs = _studioState.value.segments

                _studioState.update { state ->
                    val nextWave = state.liveWaveform.drop(1) + amp
                    if (segs.isEmpty()) {
                        state.copy(elapsedMs = elapsed, liveWaveform = nextWave)
                    } else if (mode == SyncMode.AUTO) {
                        val activeIdx = ScriptTimingEngine.activeSegmentIndexAt(segs, elapsed)
                        val progress = if (activeIdx in segs.indices) {
                            ScriptTimingEngine.segmentProgressAt(segs[activeIdx], elapsed)
                        } else 0f
                        state.copy(
                            elapsedMs = elapsed,
                            activeSegmentIndex = activeIdx,
                            activeSegmentProgress = progress,
                            liveWaveform = nextWave
                        )
                    } else {
                        // TAP mode: keep activeSegmentIndex controlled by user tap; animate elapsed cue
                        val activeIdx = state.activeSegmentIndex.coerceIn(0, segs.lastIndex)
                        val plannedDur = segs[activeIdx].durationMs
                        val segStart = tapCapturedSegments.getOrNull(activeIdx)?.startMs ?: 0L
                        val progress = ((elapsed - segStart).toFloat() / plannedDur.toFloat()).coerceIn(0f, 1f)
                        state.copy(
                            elapsedMs = elapsed,
                            activeSegmentProgress = progress,
                            liveWaveform = nextWave
                        )
                    }
                }
                delay(45L)
            }
        }
    }

    fun pauseRecording() {
        if (_studioState.value.recordingPhase != RecordingPhase.RECORDING) return
        if (recorderEngine.pauseRecording()) {
            accumulatedElapsedMs += SystemClock.elapsedRealtime() - recordingStartRealtimeMs
            timerJob?.cancel()
            _studioState.update { it.copy(recordingPhase = RecordingPhase.PAUSED, elapsedMs = accumulatedElapsedMs) }
        }
    }

    fun resumeRecording() {
        if (_studioState.value.recordingPhase != RecordingPhase.PAUSED) return
        if (recorderEngine.resumeRecording()) {
            recordingStartRealtimeMs = SystemClock.elapsedRealtime()
            _studioState.update { it.copy(recordingPhase = RecordingPhase.RECORDING) }
            startRecordingTicker()
        }
    }

    /**
     * In TAP mode (or when manually jumping to a segment during recording),
     * stamps the exact real-time recording timestamp so playback sync is 100% locked to the narrator's voice!
     */
    fun advanceToNextSegment() {
        val state = _studioState.value
        if (state.recordingPhase != RecordingPhase.RECORDING && state.recordingPhase != RecordingPhase.PAUSED) return
        val segs = state.segments
        if (segs.isEmpty()) return
        val nextIdx = (state.activeSegmentIndex + 1).coerceAtMost(segs.lastIndex)
        jumpToSegmentDuringRecording(nextIdx)
    }

    fun jumpToSegmentDuringRecording(targetIndex: Int) {
        val state = _studioState.value
        if (state.recordingPhase != RecordingPhase.RECORDING && state.recordingPhase != RecordingPhase.PAUSED) return
        val segs = state.segments
        if (targetIndex !in segs.indices) return

        val nowMs = state.elapsedMs
        val currentIdx = state.activeSegmentIndex

        if (tapCapturedSegments.size == segs.size) {
            if (currentIdx in tapCapturedSegments.indices && targetIndex > currentIdx) {
                val prev = tapCapturedSegments[currentIdx]
                tapCapturedSegments[currentIdx] = prev.copy(endMs = nowMs.coerceAtLeast(prev.startMs + 250L))
            }
            val target = tapCapturedSegments[targetIndex]
            tapCapturedSegments[targetIndex] = target.copy(startMs = nowMs)
        }

        _studioState.update {
            it.copy(
                activeSegmentIndex = targetIndex,
                activeSegmentProgress = 0f
            )
        }
    }

    fun stopAndSaveRecording(customTitle: String? = null) {
        val phase = _studioState.value.recordingPhase
        if (phase != RecordingPhase.RECORDING && phase != RecordingPhase.PAUSED) return

        timerJob?.cancel()
        val finalElapsedMs = if (phase == RecordingPhase.RECORDING) {
            accumulatedElapsedMs + (SystemClock.elapsedRealtime() - recordingStartRealtimeMs)
        } else {
            accumulatedElapsedMs
        }.coerceAtLeast(500L)

        val savedFile = recorderEngine.stopAndSave()
        val pref = settings.value
        val originalSegments = _studioState.value.segments
        val waveformCsv = ScriptTimingEngine.encodeWaveform(recordedAmplitudeHistory)

        val finalizedSegments = buildFinalizedSegments(
            originalSegments = originalSegments,
            syncMode = pref.syncMode,
            finalDurationMs = finalElapsedMs
        )

        recordedAmplitudeHistory.clear()
        tapCapturedSegments.clear()
        accumulatedElapsedMs = 0L

        _studioState.update {
            it.copy(
                recordingPhase = RecordingPhase.IDLE,
                elapsedMs = 0L,
                activeSegmentIndex = 0,
                activeSegmentProgress = 0f,
                liveWaveform = List(42) { 0.08f }
            )
        }

        if (savedFile == null) {
            postSnackbar("Rekaman terlalu singkat atau gagal disimpan")
            return
        }

        val defaultTitle = customTitle?.takeIf { it.isNotBlank() }
            ?: pref.activeScriptTitle.takeIf { it.isNotBlank() }
            ?: "Rekaman ${SimpleDateFormat("dd MMM, HH:mm", Locale("id", "ID")).format(Date())}"

        viewModelScope.launch {
            val entity = RecordingEntity(
                title = defaultTitle,
                filePath = savedFile.absolutePath,
                durationMs = finalElapsedMs,
                createdAt = System.currentTimeMillis(),
                scriptText = Tone.strip(pref.activeScriptText),
                timedSegmentsJson = ScriptTimingEngine.serializeSegments(finalizedSegments.map { it.copy(text = Tone.strip(it.text)) }),
                wpmUsed = pref.wpm,
                syncMode = pref.syncMode.storageKey,
                wordCount = ScriptTimingEngine.countWords(pref.activeScriptText),
                waveformCsv = waveformCsv
            )
            val newId = repository.saveRecording(entity)
            _studioState.update {
                it.copy(
                    snackbarMessage = "Rekaman \"$defaultTitle\" tersimpan",
                    lastSavedRecordingId = newId
                )
            }
            prefsRepo.defaultEq.first()?.let { eq ->
                try {
                    editor.applyEq(newId, eq)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    postSnackbar("Rekaman tersimpan, tapi equalizer otomatis gagal dipasang")
                }
            }
        }
    }

    private fun buildFinalizedSegments(
        originalSegments: List<TimedSegment>,
        syncMode: SyncMode,
        finalDurationMs: Long
    ): List<TimedSegment> {
        if (originalSegments.isEmpty()) return emptyList()

        return if (syncMode == SyncMode.TAP && tapCapturedSegments.size == originalSegments.size) {
            // Normalize captured timestamps monotonically up to finalDurationMs
            val list = tapCapturedSegments.toMutableList()
            val lastReachedIdx = _studioState.value.activeSegmentIndex.coerceIn(0, list.lastIndex)
            for (i in 0..lastReachedIdx) {
                val start = list[i].startMs.coerceIn(0L, finalDurationMs)
                val end = if (i < lastReachedIdx) {
                    list[i + 1].startMs.coerceIn(start + 200L, finalDurationMs)
                } else {
                    finalDurationMs
                }
                list[i] = list[i].copy(startMs = start, endMs = end.coerceAtLeast(start))
            }
            for (i in (lastReachedIdx + 1) until list.size) {
                list[i] = list[i].copy(startMs = finalDurationMs, endMs = finalDurationMs)
            }
            list
        } else {
            // Scale planned AUTO segments proportionally if user stopped slightly early/late,
            // or keep natural alignment clamped to finalDurationMs
            val plannedTotal = ScriptTimingEngine.estimateTotalDurationMs(originalSegments).coerceAtLeast(1L)
            val ratio = if (finalDurationMs in (plannedTotal * 0.65).toLong()..(plannedTotal * 1.45).toLong()) {
                finalDurationMs.toDouble() / plannedTotal.toDouble()
            } else {
                1.0
            }
            originalSegments.map { seg ->
                val s = (seg.startMs * ratio).toLong().coerceIn(0L, finalDurationMs)
                val e = (seg.endMs * ratio).toLong().coerceIn(s, finalDurationMs)
                seg.copy(startMs = s, endMs = e)
            }
        }
    }

    // --- Script Library Operations ---

    fun saveCurrentScriptToLibrary(customTitle: String? = null) {
        val text = settings.value.activeScriptText.trim()
        if (text.isBlank()) {
            postSnackbar("Tulis atau tempel naskah terlebih dahulu")
            return
        }
        val title = customTitle?.takeIf { it.isNotBlank() }
            ?: settings.value.activeScriptTitle.takeIf { it.isNotBlank() }
            ?: text.lineSequence().firstOrNull()?.take(36)?.trim()
            ?: "Naskah Tanpa Judul"

        viewModelScope.launch {
            repository.saveScript(
                ScriptEntity(
                    title = title,
                    content = text,
                    wordCount = ScriptTimingEngine.countWords(text),
                    preferredWpm = settings.value.wpm,
                    updatedAt = System.currentTimeMillis()
                )
            )
            prefsRepo.updateActiveScript(title, text)
            postSnackbar("Naskah \"$title\" disimpan ke pustaka")
        }
    }

    fun upsertScriptInLibrary(id: Long = 0L, title: String, content: String, preferredWpm: Int = settings.value.wpm) {
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) return
        val cleanTitle = title.trim().ifBlank {
            cleanContent.lineSequence().firstOrNull()?.take(36)?.trim() ?: "Naskah Baru"
        }
        viewModelScope.launch {
            repository.saveScript(
                ScriptEntity(
                    id = id,
                    title = cleanTitle,
                    content = cleanContent,
                    wordCount = ScriptTimingEngine.countWords(cleanContent),
                    preferredWpm = preferredWpm,
                    updatedAt = System.currentTimeMillis()
                )
            )
            postSnackbar("Naskah disimpan")
        }
    }

    fun loadScriptIntoStudio(script: ScriptEntity) {
        viewModelScope.launch {
            prefsRepo.updateActiveScript(script.title, script.content)
            prefsRepo.updateWpm(script.preferredWpm)
            _studioState.update { it.copy(targetDurationSec = null) }
            postSnackbar("Naskah \"${script.title}\" siap di Studio")
        }
    }

    fun deleteScript(script: ScriptEntity) {
        viewModelScope.launch {
            repository.deleteScript(script.id)
            postSnackbar("Naskah dihapus")
        }
    }

    // --- Recordings & Synced Playback Operations ---

    fun renameRecording(recordingId: Long, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            repository.renameRecording(recordingId, trimmed)
            postSnackbar("Judul rekaman diperbarui")
        }
    }

    /** Membuat rekaman baru yang sudah dibersihkan. Rekaman asli tetap ada sebagai pembanding. */
    fun removeNoise(recording: RecordingEntity, level: NoiseReductionLevel) {
        if (_noiseCleaning.value != null) {
            postSnackbar("Tunggu, masih membersihkan rekaman lain")
            return
        }
        _noiseCleaning.value = NoiseCleaningState(recording.id, 0f)
        viewModelScope.launch {
            try {
                val clean = editor.removeNoise(recording.id, level) { progress ->
                    _noiseCleaning.value = NoiseCleaningState(recording.id, progress)
                }
                _studioState.update {
                    it.copy(snackbarMessage = "\"${clean.title}\" tersimpan", lastSavedRecordingId = clean.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                postSnackbar("Gagal menghilangkan noise: ${e.localizedMessage ?: "file tidak bisa dibaca"}")
            } finally {
                _noiseCleaning.value = null
            }
        }
    }

    fun deleteRecording(recording: RecordingEntity) {
        if (_noiseCleaning.value?.recordingId == recording.id) {
            postSnackbar("Tunggu sampai proses hilangkan noise selesai")
            return
        }
        if (playbackState.value.loadedRecordingId == recording.id) {
            stopPlayback()
        }
        viewModelScope.launch {
            repository.deleteRecording(recording)
            postSnackbar("Rekaman dihapus")
        }
    }

    /** Membuka versi terbaru setelah rekaman diubah, berhenti di [positionMs]. */
    fun reopenPlayback(recording: RecordingEntity, positionMs: Long) {
        openRecordingPlayback(recording, autoPlay = false)
        seekPlayback(positionMs)
    }

    fun openRecordingPlayback(recording: RecordingEntity, autoPlay: Boolean = true) {
        playerEngine.loadAndPlay(recording.id, recording.filePath, autoPlay = autoPlay)
        startPlaybackPolling()
    }

    fun togglePlayback() {
        playerEngine.togglePlayPause()
        if (playerEngine.state.value.isPlaying) {
            startPlaybackPolling()
        }
    }

    fun seekPlayback(ms: Long) {
        playerEngine.seekTo(ms)
    }

    fun skipPlayback(deltaMs: Long) {
        playerEngine.skipBy(deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        playerEngine.setPlaybackSpeed(speed)
    }

    fun stopPlayback() {
        stopPlaybackPolling()
        playerEngine.release()
    }

    private fun startPlaybackPolling() {
        playbackPollJob?.cancel()
        playbackPollJob = viewModelScope.launch {
            while (isActive) {
                playerEngine.pollPosition()
                delay(50L)
            }
        }
    }

    private fun stopPlaybackPolling() {
        playbackPollJob?.cancel()
        playbackPollJob = null
    }

    fun postSnackbar(message: String) {
        _studioState.update { it.copy(snackbarMessage = message) }
    }

    fun clearSnackbar() {
        _studioState.update { it.copy(snackbarMessage = null) }
    }

    fun clearLastSavedRecordingId() {
        _studioState.update { it.copy(lastSavedRecordingId = null) }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        countdownJob?.cancel()
        playbackPollJob?.cancel()
        recorderEngine.releaseRecorder()
        playerEngine.release()
    }
}
