package com.example.updater

import android.content.Context
import com.example.BuildConfig

/**
 * Mengelola deteksi kenaikan versi aplikasi setelah pembaruan selesai dipasang agar aplikasi
 * menampilkan pop up "Pembaruan Berhasil" saat dibuka kembali (tanpa notifikasi sistem),
 * sekaligus memastikan file APK sementara sudah dihapus.
 */
object UpdateInstallNotifier {
  private const val PREFS_NAME = "sgapps_updater"
  private const val KEY_LAST_INSTALLED_CODE = "last_installed_version_code"
  private const val KEY_LAST_INSTALLED_NAME = "last_installed_version_name"
  private const val KEY_PENDING_IN_APP_VERSION = "pending_in_app_update_notice_version"

  /**
   * Mengembalikan true hanya bila aplikasi sebelumnya sudah terpasang dengan versionCode valid
   * dan versi saat ini lebih tinggi (bukan instalasi baru atau versi sama).
   */
  fun shouldShowUpdateSuccess(savedVersionCode: Int, currentVersionCode: Int): Boolean {
    return savedVersionCode in 1 until currentVersionCode
  }

  /**
   * Dipanggil oleh [UpdateCompletedReceiver] segera setelah Android selesai menimpa APK lama.
   */
  fun onPackageReplaced(
    context: Context,
    currentVersionCode: Int = BuildConfig.VERSION_CODE,
    currentVersionName: String = BuildConfig.VERSION_NAME,
  ) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    UpdateDownloader.deleteDownloadedApks(context)

    prefs.edit()
      .putInt(KEY_LAST_INSTALLED_CODE, currentVersionCode)
      .putString(KEY_LAST_INSTALLED_NAME, currentVersionName)
      .putString(KEY_PENDING_IN_APP_VERSION, currentVersionName)
      .apply()
  }

  /**
   * Memeriksa apakah aplikasi baru saja diperbarui. Jika ya, mengembalikan nama versi baru
   * sekali saja agar UI menampilkan pop up selesai di dalam aplikasi, sekaligus memastikan
   * file APK sementara sudah dihapus.
   */
  fun consumePendingUpdateSuccessVersion(
    context: Context,
    currentVersionCode: Int = BuildConfig.VERSION_CODE,
    currentVersionName: String = BuildConfig.VERSION_NAME,
  ): String? {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val pendingVersion = prefs.getString(KEY_PENDING_IN_APP_VERSION, null)
    if (!pendingVersion.isNullOrBlank()) {
      UpdateDownloader.deleteDownloadedApks(context)
      prefs.edit().remove(KEY_PENDING_IN_APP_VERSION).apply()
      return pendingVersion
    }

    val savedCode = prefs.getInt(KEY_LAST_INSTALLED_CODE, -1)
    if (savedCode == -1) {
      prefs.edit()
        .putInt(KEY_LAST_INSTALLED_CODE, currentVersionCode)
        .putString(KEY_LAST_INSTALLED_NAME, currentVersionName)
        .apply()
      return null
    }

    if (!shouldShowUpdateSuccess(savedCode, currentVersionCode)) {
      return null
    }

    UpdateDownloader.deleteDownloadedApks(context)
    prefs.edit()
      .putInt(KEY_LAST_INSTALLED_CODE, currentVersionCode)
      .putString(KEY_LAST_INSTALLED_NAME, currentVersionName)
      .apply()
    return currentVersionName
  }
}
