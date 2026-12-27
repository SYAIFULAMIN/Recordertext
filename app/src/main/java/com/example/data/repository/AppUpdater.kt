package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppRelease(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

/**
 * Mengambil versi baru dari halaman Releases di GitHub. Repo harus publik.
 * Sebelum dipasang, file diperiksa: isinya utuh, aplikasinya sama, lebih baru, dan kuncinya cocok.
 */
class AppUpdater(private val context: Context, private val open: (String) -> InputStream = ::openHttps) {
    private val folder = File(context.cacheDir, "update")

    /** Versi yang lebih baru dari yang terpasang, atau null bila sudah terbaru. */
    suspend fun check(): AppRelease? = withContext(Dispatchers.IO) {
        val text = try {
            open(LATEST_RELEASE).use { it.readBytes().decodeToString() }
        } catch (e: FileNotFoundException) {
            return@withContext null // Belum ada rilis sama sekali
        }
        parse(text).takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
    }

    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        folder.deleteRecursively()
        folder.mkdirs()
        val file = File(folder, "NaraStudio-${release.version}.apk")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            open(release.url).use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        done += count
                        if (release.size > 0) onProgress((done.toFloat() / release.size).coerceIn(0f, 1f))
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!release.sha256.equals(actual, ignoreCase = true)) {
                throw IOException("Unduhan tidak utuh. Coba lagi.")
            }
            verify(file)
            file
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
    }

    /** Membuka layar instal Android. Pengguna tetap yang menekan tombol Update. */
    fun installIntent(file: File): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file),
            "application/vnd.android.package-archive"
        )
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    fun clear() {
        folder.deleteRecursively()
    }

    private fun verify(file: File) {
        val packages = context.packageManager
        val new = packages.getPackageArchiveInfo(file.path, signatureFlag) ?: throw IOException("File update rusak. Coba lagi.")
        val installed = packages.getPackageInfo(context.packageName, signatureFlag)
        if (new.packageName != context.packageName) throw IOException("File update bukan milik NaraStudio.")
        if (versionCode(new) <= versionCode(installed)) throw IOException("Versi di HP sudah sama atau lebih baru.")
        val newKeys = keys(new)
        if (newKeys.isNotEmpty() && newKeys != keys(installed)) {
            throw IOException("Kunci update berbeda dengan aplikasi ini, jadi tidak bisa dipasang langsung.")
        }
    }

    @Suppress("DEPRECATION")
    private val signatureFlag =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun keys(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures.orEmpty().map { it.toCharsString() }.toSet()
    }

    companion object {
        /**
         * Dibuat oleh .github/workflows/build-apk.yml di setiap rilis. Sengaja bukan api.github.com,
         * karena API itu dibatasi per alamat internet dan mudah habis di jaringan bersama.
         */
        internal const val LATEST_RELEASE =
            "https://github.com/SYAIFULAMIN/Recordertext/releases/latest/download/versi.json"

        internal fun parse(json: String): AppRelease {
            val release = JSONObject(json)
            return AppRelease(
                version = release.getString("version").removePrefix("v"),
                notes = release.optString("notes").trim(),
                url = release.getString("url"),
                size = release.optLong("size"),
                sha256 = release.getString("sha256")
            )
        }

        /** Membandingkan per angka, jadi 1.10 lebih baru dari 1.9. */
        internal fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.split(".").map { it.toIntOrNull() ?: 0 }
            val b = current.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
                if (difference != 0) return difference > 0
            }
            return false
        }

        private fun openHttps(url: String): InputStream {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "NaraStudio/${BuildConfig.VERSION_NAME}")
            val status = connection.responseCode
            if (status == 404) throw FileNotFoundException(url)
            if (status != 200) throw IOException("GitHub sedang tidak bisa dihubungi (kode $status). Coba lagi nanti.")
            return connection.inputStream
        }
    }
}
