package com.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.repository.AppRelease
import com.example.data.repository.AppUpdater
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class AppUpdaterTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext

  private fun sha256(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  private fun json(version: String) =
"""{"version":"$version","notes":"Isi","url":"https://x/y.apk","size":5,"sha256":"${"a".repeat(64)}"}"""

  @Test fun hanyaMenawarkanVersiLebihBaru() = runBlocking {
    assertTrue(AppUpdater.isNewer("1.10", "1.9"))
    assertFalse(AppUpdater.isNewer("1.3", "1.3"))
    assertFalse(AppUpdater.isNewer("1.2.9", "1.3"))
    assertNull(AppUpdater(context) { json(BuildConfig.VERSION_NAME).byteInputStream() }.check())
    assertNull(AppUpdater(context) { throw FileNotFoundException() }.check())
    val found = AppUpdater(context) { json("99.0").byteInputStream() }.check()!!
    assertEquals(AppRelease("99.0", "Isi", "https://x/y.apk", 5, "a".repeat(64)), found)
  }

  @Test fun fileYangTidakCocokDitolak() = runBlocking {
    fun fails(bytes: ByteArray, sha: String): String = runBlocking {
      val release = AppRelease("99.0", "", "", bytes.size.toLong(), sha)
      runCatching { AppUpdater(context) { bytes.inputStream() }.download(release) {} }.exceptionOrNull()?.message.orEmpty()
    }
    assertEquals("Unduhan tidak utuh. Coba lagi.", fails(ByteArray(10), "a".repeat(64)))
    assertEquals("File update rusak. Coba lagi.", fails(ByteArray(10), sha256(ByteArray(10))))
    // APK yang sedang terpasang: aplikasinya benar, tetapi tidak lebih baru
    assertEquals("Versi di HP sudah sama atau lebih baru.", File(context.packageCodePath).readBytes().let { fails(it, sha256(it)) })
    assertEquals(0, File(context.cacheDir, "update").listFiles()!!.size)
  }

  /** Memakai internet sungguhan: alamat GitHub harus terbaca, ada rilis atau belum. */
  @Test fun githubBisaDihubungi() = runBlocking {
    val result = runCatching { AppUpdater(context).check() }
    println("HASIL cek GitHub: $result")
    assertTrue("$result", result.isSuccess)
  }
}
