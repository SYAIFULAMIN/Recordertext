package com.example

import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

/** Mengetuk layar lewat layanan aksesibilitas, seperti pengguna biasa. */
abstract class ScreenTest {
  protected val instrumentation = InstrumentationRegistry.getInstrumentation()
  protected val automation = instrumentation.uiAutomation
  protected val context = instrumentation.targetContext

  protected fun find(node: AccessibilityNodeInfo?, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
    node ?: return null
    if (test(node)) return node
    for (i in 0 until node.childCount) find(node.getChild(i), test)?.let { return it }
    return null
  }

  protected fun waitNode(what: String, timeout: Long = 60_000, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
    val end = System.currentTimeMillis() + timeout
    while (System.currentTimeMillis() < end) {
      automation.clearCache() // layar berubah terus saat suara diputar
      find(automation.rootInActiveWindow, test)?.let { return it }
      Thread.sleep(100)
    }
    shot("0gagal_${javaClass.simpleName}")
    throw AssertionError("Tidak muncul di layar: $what")
  }

  protected fun waitText(text: String, timeout: Long = 60_000) = waitNode(text, timeout) {
    it.text?.toString()?.startsWith(text) == true || it.contentDescription?.toString()?.startsWith(text) == true
  }

  protected fun tap(text: String) {
    val end = System.currentTimeMillis() + 60_000
    while (System.currentTimeMillis() < end) {
      var node: AccessibilityNodeInfo? = waitText(text)
      while (node != null && !node.isClickable) node = node.parent
      if (node != null && node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        Thread.sleep(500)
        return
      }
      Thread.sleep(100)
    }
    shot("0gagal_${javaClass.simpleName}")
    throw AssertionError("Tidak bisa diketuk: $text")
  }

  private fun bounds(node: AccessibilityNodeInfo) = android.graphics.Rect().also(node::getBoundsInScreen)

  /** Mengetuk kata pertama dari sebuah teks. */
  protected fun touchStart(text: String) = bounds(waitText(text)).let { shell("input tap ${it.left + 30} ${it.top + 40}") }

  protected fun swipeLeft(text: String) = bounds(waitText(text)).let { shell("input swipe 900 ${it.centerY()} 100 ${it.centerY()} 250") }

  /** Tombol "Hapus" di dialog, bukan judulnya. */
  protected fun confirmDelete() {
    waitNode("tombol hapus") { it.isClickable && find(it) { n -> n.text?.toString() == "Hapus" } != null }
      .performAction(AccessibilityNodeInfo.ACTION_CLICK)
    Thread.sleep(1000)
  }

  protected fun shot(name: String) {
    Thread.sleep(700)
    shell("screencap -p /data/local/tmp/nara_$name.png")
  }

  protected fun shell(command: String) {
    val out = automation.executeShellCommand(command)
    ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
  }
}
