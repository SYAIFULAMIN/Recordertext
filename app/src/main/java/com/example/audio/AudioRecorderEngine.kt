package com.example.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln

class AudioRecorderEngine(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var isRecordingActive = false
    private var isPausedState = false

    /** [target] diisi bila rekaman disimpan di tempat lain, misalnya untuk rekam ulang satu bagian. */
    fun startRecording(target: File? = null): Result<File> {
        return runCatching {
            releaseRecorder()
            val dir = File(context.filesDir, "recordings").apply {
                if (!exists()) mkdirs()
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = target ?: File(dir, "nara_$stamp.m4a")

            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            mr.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(128000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }

            recorder = mr
            currentFile = outFile
            isRecordingActive = true
            isPausedState = false
            outFile
        }.onFailure {
            releaseRecorder()
            currentFile?.delete()
            currentFile = null
        }
    }

    fun pauseRecording(): Boolean {
        if (!isRecordingActive || isPausedState) return false
        return runCatching {
            recorder?.pause()
            isPausedState = true
            true
        }.getOrDefault(false)
    }

    fun resumeRecording(): Boolean {
        if (!isRecordingActive || !isPausedState) return false
        return runCatching {
            recorder?.resume()
            isPausedState = false
            true
        }.getOrDefault(false)
    }

    fun stopAndSave(): File? {
        val file = currentFile
        currentFile = null // supaya pembatalan berikutnya tidak menghapus rekaman yang sudah disimpan
        if (!isRecordingActive) {
            releaseRecorder()
            return null
        }
        val stoppedCleanly = runCatching {
            recorder?.stop()
            true
        }.getOrDefault(false)
        releaseRecorder()
        return if (stoppedCleanly && file != null && file.exists() && file.length() > 0L) {
            file
        } else {
            file?.delete()
            null
        }
    }

    fun cancelAndDelete() {
        val file = currentFile
        if (isRecordingActive) {
            runCatching { recorder?.stop() }
        }
        releaseRecorder()
        file?.delete()
        currentFile = null
    }

    fun readNormalizedAmplitude(): Float {
        if (!isRecordingActive || isPausedState) return 0f
        val raw = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        if (raw <= 0) return 0.04f
        // Logarithmic normalization so natural vocal dynamics feel vivid
        val normalized = (ln(raw.toDouble() + 1.0) / ln(32768.0)).toFloat()
        return ((normalized - 0.35f) / 0.65f).coerceIn(0.06f, 1f)
    }

    fun releaseRecorder() {
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        isRecordingActive = false
        isPausedState = false
    }
}
