package com.example.updater

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R

/**
 * Mengelola deteksi kenaikan versi aplikasi dan pengiriman notifikasi setelah
 * pembaruan selesai dipasang (baik via BroadcastReceiver MY_PACKAGE_REPLACED maupun
 * pengecekan saat aplikasi pertama kali dibuka kembali).
 */
object UpdateInstallNotifier {
  private const val PREFS_NAME = "sgapps_updater"
  private const val KEY_LAST_INSTALLED_CODE = "last_installed_version_code"
  private const val KEY_LAST_INSTALLED_NAME = "last_installed_version_name"
  private const val KEY_LAST_NOTIFIED_CODE = "last_notified_version_code"
  private const val KEY_PENDING_IN_APP_VERSION = "pending_in_app_update_notice_version"

  const val CHANNEL_ID = "sgapps_updates"
  private const val NOTIFICATION_ID_UPDATED = 1002
  private const val NOTIFICATION_ID_INSTALL_PROGRESS = 1003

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
    val lastNotifiedCode = prefs.getInt(KEY_LAST_NOTIFIED_CODE, -1)

    cancelInstallProgressNotification(context)
    UpdateDownloader.deleteDownloadedApks(context)

    prefs.edit()
      .putInt(KEY_LAST_INSTALLED_CODE, currentVersionCode)
      .putString(KEY_LAST_INSTALLED_NAME, currentVersionName)
      .putString(KEY_PENDING_IN_APP_VERSION, currentVersionName)
      .apply()

    if (lastNotifiedCode < currentVersionCode) {
      if (showUpdateSuccessNotification(context, currentVersionName)) {
        prefs.edit().putInt(KEY_LAST_NOTIFIED_CODE, currentVersionCode).apply()
      }
    }
  }

  /**
   * Memeriksa apakah aplikasi baru saja diperbarui. Jika ya, mengembalikan nama versi baru
   * sekali saja agar UI dapat menampilkan konfirmasi dalam aplikasi, sekaligus memastikan
   * notifikasi sistem telah dikirim dan file APK sementara sudah dihapus.
   */
  fun consumePendingUpdateSuccessVersion(
    context: Context,
    currentVersionCode: Int = BuildConfig.VERSION_CODE,
    currentVersionName: String = BuildConfig.VERSION_NAME,
  ): String? {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val pendingVersion = prefs.getString(KEY_PENDING_IN_APP_VERSION, null)
    if (!pendingVersion.isNullOrBlank()) {
      cancelInstallProgressNotification(context)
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

    cancelInstallProgressNotification(context)
    UpdateDownloader.deleteDownloadedApks(context)
    val lastNotifiedCode = prefs.getInt(KEY_LAST_NOTIFIED_CODE, -1)
    val editor =
      prefs.edit()
        .putInt(KEY_LAST_INSTALLED_CODE, currentVersionCode)
        .putString(KEY_LAST_INSTALLED_NAME, currentVersionName)

    if (lastNotifiedCode < currentVersionCode) {
      if (showUpdateSuccessNotification(context, currentVersionName)) {
        editor.putInt(KEY_LAST_NOTIFIED_CODE, currentVersionCode)
      }
    }
    editor.apply()
    return currentVersionName
  }

  fun showInstallProgressNotification(
    context: Context,
    versionName: String,
    progressPercent: Int,
  ) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) return
    }

    ensureNotificationChannel(context, lowImportance = true)
    val clampedPct = progressPercent.coerceIn(0, 100)

    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_update)
        .setContentTitle(context.getString(R.string.update_notif_installing_title))
        .setContentText(
          context.getString(R.string.update_notif_installing_body, versionName, clampedPct)
        )
        .setProgress(100, clampedPct, clampedPct == 0)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    try {
      NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_INSTALL_PROGRESS, notification)
    } catch (_: SecurityException) {
    }
  }

  fun cancelInstallProgressNotification(context: Context) {
    runCatching {
      NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_INSTALL_PROGRESS)
    }
  }

  fun showUpdateSuccessNotification(context: Context, versionName: String): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        return false
      }
    }

    ensureNotificationChannel(context, lowImportance = false)

    val launchIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        NOTIFICATION_ID_UPDATED,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_update)
        .setContentTitle(context.getString(R.string.update_success_notif_title))
        .setContentText(context.getString(R.string.update_success_notif_body, versionName))
        .setStyle(
          NotificationCompat.BigTextStyle()
            .bigText(context.getString(R.string.update_success_notif_body, versionName))
        )
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .build()

    return try {
      NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATED, notification)
      true
    } catch (_: SecurityException) {
      false
    }
  }

  private fun ensureNotificationChannel(context: Context, lowImportance: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ?: return
      if (manager.getNotificationChannel(CHANNEL_ID) != null) return
      val importance =
        if (lowImportance) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          context.getString(R.string.update_notif_channel_name),
          importance,
        ).apply {
          description = context.getString(R.string.update_notif_channel_desc)
        }
      manager.createNotificationChannel(channel)
    }
  }
}
