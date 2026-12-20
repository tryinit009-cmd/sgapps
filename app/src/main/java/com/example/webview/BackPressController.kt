package com.example.webview

import android.os.SystemClock
import com.example.AppConfig

sealed interface BackAction {
  data object GoBack : BackAction

  data object ShowExitPrompt : BackAction

  data object ExitApp : BackAction
}

/**
 * Mengatur perilaku tombol Back fisik/gestur:
 * - Tekan 1x saat ada riwayat -> mundur 1 halaman.
 * - Tekan 1x saat tidak ada riwayat -> tampilkan pesan "Tekan sekali lagi untuk keluar".
 * - Tekan 2x dalam rentang [exitWindowMs] -> langsung keluar aplikasi tanpa memundurkan halaman lagi.
 */
class BackPressController(
  private val exitWindowMs: Long = AppConfig.BACK_EXIT_WINDOW_MS,
  private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
  private var lastBackPressTimeMs: Long? = null

  fun onBackPressed(canGoBack: Boolean): BackAction {
    val now = clock()
    val previous = lastBackPressTimeMs
    if (previous != null && (now - previous) in 0L..exitWindowMs) {
      return BackAction.ExitApp
    }

    lastBackPressTimeMs = now
    return if (canGoBack) {
      BackAction.GoBack
    } else {
      BackAction.ShowExitPrompt
    }
  }

  fun reset() {
    lastBackPressTimeMs = null
  }
}
