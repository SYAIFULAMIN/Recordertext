package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioRecorderEngine
import com.example.audio.EqPreset
import com.example.audio.EqSettings
import com.example.audio.PcmClip
import com.example.audio.PcmPlayer
import com.example.audio.SpliceResult
import com.example.audio.TakeSplicer
import com.example.data.local.AppDatabase
import com.example.data.local.RecordingEntity
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.TimedSegment
import com.example.data.repository.RecordingEditor
import com.example.data.repository.StudioPreferencesRepository
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class RetakePhase { LOADING, SELECT, COUNTDOWN, RECORDING, PREPARING, REVIEW, SAVING }

/** Layar rekam ulang satu bagian. Semua waktu dalam milidetik. */
data class RetakeState(
    val recording: RecordingEntity,
    val phase: RetakePhase = RetakePhase.LOADING,
    val segments: List<TimedSegment> = emptyList(),
    val segmentIndex: Int = -1,
    val envelope: List<Float> = emptyList(),
    val durationMs: Long = recording.durationMs,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val countdown: Int = 3,
    val elapsedMs: Long = 0L,
    val level: Float = 0f,
    val newLengthMs: Long = 0L,
    val progress: Float = 0f,
    val error: String? = null
) {
    val segment: TimedSegment? get() = segments.getOrNull(segmentIndex)

    /** Potongan rekaman yang digambar: bagian terpilih dan sedikit sekitarnya. */
    val windowStartMs: Long get() = (anchorStartMs - CONTEXT_MS).coerceAtLeast(0L)
    val windowEndMs: Long get() = (anchorEndMs + CONTEXT_MS).coerceAtMost(durationMs)
    private val anchorStartMs: Long get() = segment?.startMs ?: startMs
    private val anchorEndMs: Long get() = segment?.endMs ?: endMs

    private companion object {
        const val CONTEXT_MS = 3_000L
    }
}

data class EqualizerState(
    val recording: RecordingEntity,
    val settings: EqSettings,
    val useForNew: Boolean,
    val wasUsedForNew: Boolean,
    val isReady: Boolean = false,
    /** 0..1 saat menyimpan, null bila tidak sedang menyimpan. */
    val saveProgress: Float? = null,
    /** Panel ditutup pengguna saat menyimpan. Prosesnya tetap jalan di belakang. */
    val isHidden: Boolean = false,
    val error: String? = null
)

/** Rekaman yang baru saja diubah, supaya pemutar membuka versi terbaru di posisi yang tepat. */
data class RecordingEdited(val recording: RecordingEntity, val seekMs: Long, val message: String)

class RecordingEditViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = StudioRepository(AppDatabase.getInstance(application).studioDao())
    private val editor = RecordingEditor(application, repository)
    private val preferences = StudioPreferencesRepository(application)
    private val recorder = AudioRecorderEngine(application)
    private val player = PcmPlayer(viewModelScope)
    private val takeFile = File(application.cacheDir, "edit_take.m4a")

    private val _retake = MutableStateFlow<RetakeState?>(null)
    val retake: StateFlow<RetakeState?> = _retake.asStateFlow()

    private val _equalizer = MutableStateFlow<EqualizerState?>(null)
    val equalizer: StateFlow<EqualizerState?> = _equalizer.asStateFlow()

    private val _undoable = MutableStateFlow<RecordingEditor.Undo?>(null)
    val undoable: StateFlow<RecordingEditor.Undo?> = _undoable.asStateFlow()

    private val _edits = Channel<RecordingEdited>(Channel.BUFFERED)
    val edits: Flow<RecordingEdited> = _edits.receiveAsFlow()

    val previewPositionMs: StateFlow<Long?> = player.positionMs

    val presets: StateFlow<List<EqPreset>> = preferences.eqPresets
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var clip: PcmClip? = null
    private var spliced: SpliceResult? = null
    private var job: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { editor.clearTemporaryFiles() }
    }

    // --- Rekam ulang satu bagian ---

    fun openRetake(recording: RecordingEntity, positionMs: Long) {
        if (_retake.value != null) return
        val segments = ScriptTimingEngine.deserializeSegments(recording.timedSegmentsJson)
        _retake.value = RetakeState(recording = recording, segments = segments)
        run(onError = { message -> _retake.update { it?.copy(error = message) } }) {
            val decoded = editor.decode(recording.rawPath) { p -> _retake.update { it?.copy(progress = p) } }
            clip = decoded
            val envelope = withContext(Dispatchers.Default) { decoded.envelope() }
            _retake.update { it?.copy(envelope = envelope.asList(), durationMs = decoded.durationMs) }
            select(ScriptTimingEngine.activeSegmentIndexAt(segments, positionMs), positionMs)
        }
    }

    fun selectNeighbor(step: Int) {
        val state = _retake.value ?: return
        val target = state.segmentIndex + step
        if (state.phase == RetakePhase.SELECT && target in state.segments.indices) select(target, 0L)
    }

    private fun select(index: Int, positionMs: Long) {
        player.stop()
        _retake.update { state ->
            state ?: return@update null
            val segment = state.segments.getOrNull(index)
            val start = segment?.startMs ?: (positionMs - 2_000L)
            val end = segment?.endMs ?: (positionMs + 2_000L)
            val quietStart = quiet(state, start.coerceIn(0L, state.durationMs), SNAP_SELECT_MS)
            val quietEnd = quiet(state, end.coerceIn(0L, state.durationMs), SNAP_SELECT_MS)
            val (from, to) = validRange(quietStart, quietEnd, state.durationMs)
            state.copy(phase = RetakePhase.SELECT, segmentIndex = index, startMs = from, endMs = to, error = null)
        }
    }

    fun setRange(startMs: Long, endMs: Long) {
        player.stop()
        _retake.update { state ->
            state ?: return@update null
            val (from, to) = validRange(startMs, endMs, state.durationMs)
            state.copy(startMs = from, endMs = to)
        }
    }

    /** Setelah geseran dilepas, tepi pindah ke jeda terdekat bila ada. */
    fun settleRange() {
        _retake.update { state ->
            state ?: return@update null
            val (from, to) = validRange(
                quiet(state, state.startMs, SNAP_DRAG_MS), quiet(state, state.endMs, SNAP_DRAG_MS), state.durationMs
            )
            state.copy(startMs = from, endMs = to)
        }
    }

    private fun quiet(state: RetakeState, ms: Long, reach: Long) =
        if (ms <= 0L || ms >= state.durationMs) ms
        else TakeSplicer.quietPointNear(state.envelope.toFloatArray(), ms, reach)

    private fun validRange(start: Long, end: Long, duration: Long): Pair<Long, Long> {
        val from = start.coerceIn(0L, (duration - MIN_RANGE_MS).coerceAtLeast(0L))
        return from to end.coerceIn((from + MIN_RANGE_MS).coerceAtMost(duration), duration)
    }

    fun toggleSelectionPreview() {
        val state = _retake.value ?: return
        val base = clip ?: return
        if (player.positionMs.value != null) return player.stop()
        player.setEqualizer(EqSettings.decode(state.recording.eqGains) ?: EqSettings.FLAT)
        player.play(base, base.sampleAt(state.startMs), base.sampleAt(state.endMs))
    }

    fun startTake() {
        val state = _retake.value ?: return
        if (state.phase != RetakePhase.SELECT && state.phase != RetakePhase.REVIEW) return
        player.stop()
        discardSplice()
        run(onError = ::backToSelect) {
            if (preferences.settings.first().countdownEnabled) {
                for (second in 3 downTo 1) {
                    _retake.update { it?.copy(phase = RetakePhase.COUNTDOWN, countdown = second, error = null) }
                    delay(850L)
                }
            }
            if (recorder.startRecording(takeFile).isFailure) {
                return@run backToSelect("Mikrofon tidak bisa dipakai. Periksa izin mikrofon di pengaturan HP.")
            }
            val started = SystemClock.elapsedRealtime()
            _retake.update { it?.copy(phase = RetakePhase.RECORDING, elapsedMs = 0L, level = 0f, error = null) }
            while (isActive) {
                val level = recorder.readNormalizedAmplitude()
                _retake.update { it?.copy(elapsedMs = SystemClock.elapsedRealtime() - started, level = level) }
                delay(60L)
            }
        }
    }

    fun cancelTake() {
        val phase = _retake.value?.phase
        if (phase != RetakePhase.COUNTDOWN && phase != RetakePhase.RECORDING) return
        job?.cancel()
        recorder.cancelAndDelete()
        _retake.update { it?.copy(phase = RetakePhase.SELECT) }
    }

    fun finishTake() {
        val state = _retake.value ?: return
        val base = clip ?: return
        if (state.phase != RetakePhase.RECORDING) return
        job?.cancel()
        val take = recorder.stopAndSave()
        if (take == null) return backToSelect("Rekaman ulang terlalu singkat. Coba lagi.")
        _retake.update { it?.copy(phase = RetakePhase.PREPARING) }
        run(onError = ::backToSelect) {
            val result = editor.previewSplice(
                state.recording, base, base.sampleAt(state.startMs), base.sampleAt(state.endMs), take
            )
            take.delete()
            spliced = result
            _retake.update {
                it?.copy(phase = RetakePhase.REVIEW, newLengthMs = result.newLength * 1000 / base.sampleRate)
            }
            toggleResultPreview()
        }
    }

    /** Memutar hasil bersama 2 detik sebelum dan sesudahnya, supaya sambungannya terdengar. */
    fun toggleResultPreview() {
        val state = _retake.value ?: return
        val result = spliced ?: return
        if (player.positionMs.value != null) return player.stop()
        val around = result.clip.sampleRate * 2L
        player.setEqualizer(EqSettings.decode(state.recording.eqGains) ?: EqSettings.FLAT)
        player.play(
            result.clip,
            (result.start - around).coerceAtLeast(0L),
            (result.start + result.newLength + around).coerceAtMost(result.clip.sampleCount)
        )
    }

    fun chooseAgain() {
        if (_retake.value?.phase != RetakePhase.REVIEW) return
        player.stop()
        discardSplice()
        _retake.update { it?.copy(phase = RetakePhase.SELECT) }
    }

    fun saveRetake() {
        val state = _retake.value ?: return
        val base = clip ?: return
        val result = spliced ?: return
        if (state.phase != RetakePhase.REVIEW) return
        player.stop()
        _retake.update { it?.copy(phase = RetakePhase.SAVING, progress = 0f, error = null) }
        run(onError = { message -> _retake.update { it?.copy(phase = RetakePhase.REVIEW, error = message) } }) {
            val undo = editor.commitSplice(
                state.recording.id, result, base.sampleAt(state.endMs), state.segmentIndex
            ) { p -> _retake.update { it?.copy(progress = p) } }
            _undoable.value = undo
            finishRetake()
            _edits.send(RecordingEdited(undo.after, state.startMs, "Bagian sudah diganti"))
        }
    }

    /** Mengembalikan false bila layar belum boleh ditutup. */
    fun closeRetake(): Boolean {
        when (_retake.value?.phase) {
            RetakePhase.SAVING -> return false
            RetakePhase.COUNTDOWN, RetakePhase.RECORDING -> {
                cancelTake()
                return false
            }
            else -> Unit
        }
        job?.cancel()
        finishRetake()
        return true
    }

    private fun finishRetake() {
        player.stop()
        discardSplice()
        clip?.file?.delete()
        clip = null
        takeFile.delete()
        _retake.value = null
    }

    private fun discardSplice() {
        spliced?.clip?.file?.delete()
        spliced = null
    }

    private fun backToSelect(message: String) {
        _retake.update { it?.copy(phase = RetakePhase.SELECT, error = message) }
    }

    fun undoRetake() {
        val undo = _undoable.value ?: return
        _undoable.value = null
        viewModelScope.launch {
            try {
                val restored = editor.undo(undo)
                _edits.send(RecordingEdited(restored, 0L, "Kembali ke versi sebelumnya"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _edits.send(RecordingEdited(undo.after, 0L, e.message ?: "Versi sebelumnya sudah tidak ada"))
            }
        }
    }

    // --- Equalizer ---

    fun openEqualizer(recording: RecordingEntity, positionMs: Long) {
        if (_equalizer.value != null) return _equalizer.update { it?.copy(isHidden = false) }
        job?.cancel()
        job = viewModelScope.launch {
            val default = preferences.defaultEq.first()
            val initial = EqSettings.decode(recording.eqGains) ?: default ?: EqSettings.FLAT
            val used = default != null && default == initial
            _equalizer.value = EqualizerState(recording, initial, useForNew = used, wasUsedForNew = used)
            try {
                val decoded = editor.decode(recording.rawPath)
                clip = decoded
                player.setEqualizer(_equalizer.value?.settings ?: initial)
                _equalizer.update { it?.copy(isReady = true) }
                playEqualizer(positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _equalizer.update { it?.copy(error = "Rekaman tidak bisa dibuka: ${e.message ?: "file rusak"}") }
            }
        }
    }

    private fun playEqualizer(positionMs: Long) {
        val base = clip ?: return
        val from = base.sampleAt(positionMs)
        // Terlalu dekat ujung: ulang dari awal supaya ada yang terdengar
        val start = if (base.sampleCount - from < base.sampleRate * 2L) 0L else from
        player.play(base, start, base.sampleCount, loop = true)
    }

    fun toggleEqualizerPreview() {
        if (player.positionMs.value != null) player.stop() else playEqualizer(0L)
    }

    fun changeEqualizer(settings: EqSettings) {
        player.setEqualizer(settings)
        _equalizer.update { it?.copy(settings = settings) }
    }

    fun setUseForNew(enabled: Boolean) {
        _equalizer.update { it?.copy(useForNew = enabled) }
    }

    fun savePreset(name: String) {
        val settings = _equalizer.value?.settings ?: return
        viewModelScope.launch { preferences.saveEqPreset(name.trim(), settings) }
    }

    fun deletePreset(name: String) {
        viewModelScope.launch { preferences.deleteEqPreset(name) }
    }

    fun applyEqualizer() {
        val state = _equalizer.value ?: return
        if (!state.isReady || state.saveProgress != null) return
        val position = player.positionMs.value ?: 0L
        player.stop()
        _equalizer.update { it?.copy(saveProgress = 0f, error = null) }
        run(onError = { message -> _equalizer.update { it?.copy(saveProgress = null, error = message, isHidden = false) } }) {
            if (state.useForNew) {
                preferences.updateDefaultEq(state.settings.takeUnless { it.isFlat })
            } else if (state.wasUsedForNew) {
                preferences.updateDefaultEq(null)
            }
            val updated = editor.applyEq(state.recording.id, state.settings) { p ->
                _equalizer.update { it?.copy(saveProgress = p) }
            }
            finishEqualizer()
            val message = if (state.settings.isFlat) "Equalizer dilepas" else "Equalizer dipasang"
            _edits.send(RecordingEdited(updated, position, message))
        }
    }

    fun closeEqualizer() {
        if (_equalizer.value?.saveProgress != null) return _equalizer.update { it?.copy(isHidden = true) }
        job?.cancel()
        finishEqualizer()
    }

    private fun finishEqualizer() {
        player.stop()
        clip?.file?.delete()
        clip = null
        _equalizer.value = null
    }

    private fun run(onError: (String) -> Unit, block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.message ?: "Proses gagal. Coba lagi.")
            }
        }
    }

    override fun onCleared() {
        recorder.releaseRecorder()
        player.stop()
        clip?.file?.delete()
        discardSplice()
        editor.clearUndo()
    }

    private companion object {
        const val MIN_RANGE_MS = 300L
        const val SNAP_SELECT_MS = 500L
        const val SNAP_DRAG_MS = 120L
    }
}
