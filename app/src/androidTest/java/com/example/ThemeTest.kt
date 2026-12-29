package com.example

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.example.data.repository.StudioPreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class ThemeTest : ScreenTest() {
  private val preferences = StudioPreferencesRepository(context)

  @After fun reset() = runBlocking {
    preferences.updateLightTheme(false)
    preferences.updateActiveScript("", "")
  }

  @Test fun tampilanTerangDanTandaNada() {
    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    shot("w0_kosong_gelap")
    tap("Coba Contoh")
    waitText("Selamat datang kembali")
    shot("w1_studio_gelap")
    tap("Pengaturan teleprompter")
    waitText("Tempo")
    repeat(4) { shell("input swipe 540 1900 540 700 300") }
    tap("Terang")
    shot("w2_pengaturan_terang")
    shell("input keyevent KEYCODE_BACK")
    Thread.sleep(800)
    shot("w3_studio_terang")
    tap("Selamat datang kembali")
    waitText("Penanda nada")
    shot("w4_editor_terang")
    shell("input keyevent KEYCODE_BACK")
    tap("Riwayat")
    shot("w5_riwayat_terang")
    tap("Video")
    shot("w6_video_terang")
    tap("Naskah")
    shot("w7_naskah_terang")
  }
}
