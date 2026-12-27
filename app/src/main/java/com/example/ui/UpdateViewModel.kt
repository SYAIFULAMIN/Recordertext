package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AppRelease
import com.example.data.repository.AppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class UpdateState(
    val release: AppRelease? = null,
    val isChecking: Boolean = false,
    /** 0..1 saat mengunduh, null bila tidak. */
    val downloadProgress: Float? = null,
    val file: File? = null,
    /** Disembunyikan dengan "Nanti". Muncul lagi saat aplikasi dibuka ulang. */
    val isDismissed: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

class UpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val ujiApk = File(application.filesDir, "uji_update.apk")
    private val updater = if (!ujiApk.exists()) AppUpdater(application) else AppUpdater(application) { url ->
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(ujiApk.readBytes()).joinToString("") { b -> "%02x".format(b) }
        if ("versi.json" in url) """{"version":"99.0","notes":"Contoh catatan versi baru.","url":"https://x/y.apk","size":${ujiApk.length()},"sha256":"$sha"}""".byteInputStream()
        else ujiApk.inputStream()
    }
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { updater.clear() }
            check(isManual = false)
        }
    }

    fun checkNow() {
        if (_state.value.isChecking || _state.value.downloadProgress != null) return
        viewModelScope.launch { check(isManual = true) }
    }

    /** Pemeriksaan otomatis diam saja bila gagal, misalnya karena sedang offline. */
    private suspend fun check(isManual: Boolean) {
        _state.update { it.copy(isChecking = true, message = null, error = null) }
        try {
            val release = updater.check()
            _state.update {
                it.copy(
                    release = release,
                    file = it.file.takeIf { _ -> it.release == release },
                    isChecking = false,
                    isDismissed = false,
                    message = if (release == null && isManual) "Sudah versi terbaru" else null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(isChecking = false, message = if (isManual) explain(e) else null) }
        }
    }

    /** Mengunduh lalu membuka layar instal. Bila sudah diunduh, langsung ke layar instal. */
    fun update() {
        val state = _state.value
        val release = state.release ?: return
        if (state.downloadProgress != null) return
        if (state.file?.exists() == true) return install(state.file)
        _state.update { it.copy(downloadProgress = 0f, error = null, isDismissed = false) }
        viewModelScope.launch {
            try {
                val file = updater.download(release) { p -> _state.update { it.copy(downloadProgress = p) } }
                _state.update { it.copy(downloadProgress = null, file = file) }
                install(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloadProgress = null, error = explain(e)) }
            }
        }
    }

    fun dismiss() {
        _state.update { it.copy(isDismissed = true) }
    }

    private fun install(file: File) {
        try {
            getApplication<Application>().startActivity(updater.installIntent(file))
        } catch (e: Exception) {
            _state.update { it.copy(error = "Layar instal tidak bisa dibuka di HP ini.") }
        }
    }

    private fun explain(e: Exception): String = when (e) {
        is UnknownHostException, is SocketTimeoutException -> "Tidak tersambung ke internet. Coba lagi nanti."
        else -> e.message ?: "Update gagal. Coba lagi."
    }
}
