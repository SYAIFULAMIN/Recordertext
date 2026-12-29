package com.example

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Test
import org.junit.runner.RunWith

@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class AboutTest : ScreenTest() {
  @Test fun tentangMenampilkanPembuat() {
    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    tap("Pengaturan teleprompter")
    waitText("Tempo")
    repeat(4) { shell("input swipe 540 1900 540 700 300") }
    waitText("SekaliTake ${BuildConfig.VERSION_NAME}")
    shot("t1_pengaturan")
    tap("Tentang aplikasi")
    waitText("SekaliTake lahir")
    waitText("Syaiful Amin")
    shot("t2_tentang")
    tap("Tutup")
  }
}
