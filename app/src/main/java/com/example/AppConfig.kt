package com.example

/**
 * Konfigurasi utama aplikasi WebView.
 * Ubah [HOME_URL] ke alamat HTTPS landing page web app Anda.
 * Warna utama diatur di ui/theme/Color.kt ([BrandPrimary]).
 *
 * Untuk mengaktifkan notifikasi update otomatis dari GitHub Releases:
 * isi [GITHUB_OWNER] (username/org GitHub) dan [GITHUB_REPO] (nama repositori).
 */
object AppConfig {
  const val HOME_URL: String = "https://sgapps.ai.studio"
  const val GITHUB_OWNER: String = "tryinit009-cmd"
  const val GITHUB_REPO: String = "sgapps"
  const val BACK_EXIT_WINDOW_MS: Long = 2_000L
  const val SPLASH_MIN_DURATION_MS: Long = 220L
  const val SPLASH_MAX_DURATION_MS: Long = 1_200L
  const val UPDATE_CHECK_DELAY_MS: Long = 2_200L
}
