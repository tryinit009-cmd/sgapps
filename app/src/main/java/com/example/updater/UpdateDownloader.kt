package com.example.updater

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.example.R
import java.io.File

sealed class UpdateDownloadState {
  data object Idle : UpdateDownloadState()

  data class Downloading(
    val downloadId: Long,
    val progressPercent: Int? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
  ) : UpdateDownloadState()

  data class Ready(
    val downloadId: Long,
    val fileUri: Uri,
    val fileName: String,
    val totalBytes: Long = -1L,
  ) : UpdateDownloadState()

  data class Failed(
    val fallbackUrl: String,
  ) : UpdateDownloadState()
}

/**
 * Mengunduh APK pembaruan di latar belakang menggunakan [DownloadManager] ke direktori
 * unduhan khusus aplikasi (tanpa izin penyimpanan luas) dan otomatis membersihkannya
 * setelah instalasi selesai.
 */
object UpdateDownloader {
  private const val PREFS_NAME = "sgapps_updater"
  private const val KEY_LAST_TAG = "last_tag"
  private const val KEY_LAST_DOWNLOAD_ID = "last_download_id"
  private const val KEY_LAST_FILE_NAME = "last_file_name"
  private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

  fun sanitizeApkFileName(tagName: String): String {
    val cleanTag =
      tagName
        .trim()
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .ifBlank { "latest" }
    return "SGApps-$cleanTag.apk"
  }

  fun clearSavedDownloadState(context: Context) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit()
      .remove(KEY_LAST_TAG)
      .remove(KEY_LAST_DOWNLOAD_ID)
      .remove(KEY_LAST_FILE_NAME)
      .apply()
  }

  fun canLaunchDirectInstaller(
    sdkInt: Int,
    canRequestPackageInstalls: Boolean,
  ): Boolean {
    return sdkInt < Build.VERSION_CODES.O || canRequestPackageInstalls
  }

  fun hasInstallPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.packageManager.canRequestPackageInstalls()
    } else {
      true
    }
  }

  fun openUnknownSourcesSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    val intent =
      Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
      ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return try {
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: SecurityException) {
      false
    }
  }

  /**
   * Menghapus file APK pembaruan yang tersimpan setelah instalasi selesai
   * (baik lewat DownloadManager maupun direktori unduhan privat aplikasi & cache).
   */
  fun deleteDownloadedApks(context: Context) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val savedId = prefs.getLong(KEY_LAST_DOWNLOAD_ID, -1L)
    if (savedId > 0L) {
      val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
      try {
        dm?.remove(savedId)
      } catch (_: Exception) {
      }
    }

    deleteApkFilesInDir(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS))
    deleteApkFilesInDir(File(context.cacheDir, "updates"))
    clearSavedDownloadState(context)
  }

  private fun deleteApkFilesInDir(dir: File?) {
    if (dir == null || !dir.exists() || !dir.isDirectory) return
    dir.listFiles()?.forEach { file ->
      if (file.isFile && file.name.endsWith(".apk", ignoreCase = true)) {
        runCatching { file.delete() }
      }
    }
  }

  /**
   * Memulai unduhan APK baru atau melanjutkan pantauan unduhan yang sudah berjalan/selesai
   * untuk [updateInfo.tagName] agar tidak mengunduh dua kali.
   */
  fun startOrResumeDownload(
    context: Context,
    updateInfo: AppUpdateInfo,
  ): UpdateDownloadState {
    if (!updateInfo.apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
      return UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)
    }

    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
      ?: return UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)

    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val savedTag = prefs.getString(KEY_LAST_TAG, null)
    val savedId = prefs.getLong(KEY_LAST_DOWNLOAD_ID, -1L)
    val fileName = sanitizeApkFileName(updateInfo.tagName)

    if (savedTag == updateInfo.tagName && savedId > 0L) {
      val savedName = prefs.getString(KEY_LAST_FILE_NAME, null) ?: fileName
      val existing = queryDownloadState(context, savedId, updateInfo.apkDownloadUrl, savedName)
      if (existing is UpdateDownloadState.Downloading || existing is UpdateDownloadState.Ready) {
        return existing
      }
    } else if (savedId > 0L) {
      deleteDownloadedApks(context)
    }

    return try {
      val request =
        DownloadManager.Request(Uri.parse(updateInfo.apkDownloadUrl))
          .setTitle(context.getString(R.string.update_notif_downloading_title))
          .setDescription(
            context.getString(R.string.update_notif_downloading_body, updateInfo.versionName)
          )
          .setMimeType(APK_MIME_TYPE)
          .setAllowedOverMetered(true)
          .setAllowedOverRoaming(false)
          .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)

      val appExtDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
      if (appExtDownloads != null) {
        deleteApkFilesInDir(appExtDownloads)
        request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
      } else {
        request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
      }

      val newId = dm.enqueue(request)
      prefs.edit()
        .putString(KEY_LAST_TAG, updateInfo.tagName)
        .putLong(KEY_LAST_DOWNLOAD_ID, newId)
        .putString(KEY_LAST_FILE_NAME, fileName)
        .apply()
      UpdateDownloadState.Downloading(downloadId = newId, progressPercent = 0)
    } catch (_: Exception) {
      UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)
    }
  }

  fun queryDownloadState(
    context: Context,
    downloadId: Long,
    fallbackUrl: String,
    fallbackFileName: String = "SGApps-update.apk",
  ): UpdateDownloadState {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
      ?: return UpdateDownloadState.Failed(fallbackUrl)

    val query = DownloadManager.Query().setFilterById(downloadId)
    return try {
      dm.query(query)?.use { cursor ->
        if (!cursor.moveToFirst()) {
          return UpdateDownloadState.Failed(fallbackUrl)
        }
        val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
        val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
        val downloaded = if (bytesIdx >= 0) cursor.getLong(bytesIdx) else 0L
        val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L

        when (status) {
          DownloadManager.STATUS_SUCCESSFUL -> {
            val uri = dm.getUriForDownloadedFile(downloadId)
            if (uri != null && isUriReadable(context, uri)) {
              UpdateDownloadState.Ready(
                downloadId = downloadId,
                fileUri = uri,
                fileName = fallbackFileName.ifBlank { "SGApps-update.apk" },
                totalBytes = total,
              )
            } else {
              UpdateDownloadState.Failed(fallbackUrl)
            }
          }
          DownloadManager.STATUS_PENDING,
          DownloadManager.STATUS_PAUSED,
          DownloadManager.STATUS_RUNNING -> {
            val pct =
              if (total > 0L) {
                ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
              } else {
                null
              }
            UpdateDownloadState.Downloading(
              downloadId = downloadId,
              progressPercent = pct,
              downloadedBytes = downloaded.coerceAtLeast(0L),
              totalBytes = total,
            )
          }
          else -> UpdateDownloadState.Failed(fallbackUrl)
        }
      } ?: UpdateDownloadState.Failed(fallbackUrl)
    } catch (_: Exception) {
      UpdateDownloadState.Failed(fallbackUrl)
    }
  }

  fun formatBytesShort(bytes: Long): String? {
    if (bytes <= 0L) return null
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
      String.format(java.util.Locale.US, "%.1f MB", mb)
    } else {
      val kb = (bytes / 1024L).coerceAtLeast(1L)
      "$kb KB"
    }
  }

  private fun isUriReadable(context: Context, uri: Uri): Boolean {
    return try {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: Exception) {
      false
    }
  }
}
