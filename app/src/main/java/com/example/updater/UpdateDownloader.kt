package com.example.updater

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment

sealed class UpdateDownloadState {
  data object Idle : UpdateDownloadState()

  data class Downloading(
    val downloadId: Long,
    val progressPercent: Int? = null,
  ) : UpdateDownloadState()

  data class Ready(
    val downloadId: Long,
    val fileUri: Uri,
  ) : UpdateDownloadState()

  data class Failed(
    val fallbackUrl: String,
  ) : UpdateDownloadState()
}

/**
 * Mengunduh APK rilis terbaru GitHub secara otomatis di background memakai [DownloadManager]
 * tanpa izin berisiko tinggi (tanpa REQUEST_INSTALL_PACKAGES dan tanpa izin storage luas).
 * Instalasi akhir tetap melalui konfirmasi manual sistem Android.
 */
object UpdateDownloader {
  private const val PREFS_NAME = "sgapps_updater"
  private const val KEY_LAST_TAG = "last_tag"
  private const val KEY_LAST_DOWNLOAD_ID = "last_download_id"
  private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

  fun sanitizeApkFileName(tagName: String): String {
    val cleanTag =
      tagName
        .trim()
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .ifBlank { "latest" }
    return "SGApps-$cleanTag.apk"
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

    if (savedTag == updateInfo.tagName && savedId > 0L) {
      val existing = queryDownloadState(context, savedId, updateInfo.apkDownloadUrl)
      if (existing is UpdateDownloadState.Downloading || existing is UpdateDownloadState.Ready) {
        return existing
      }
    }

    return try {
      val fileName = sanitizeApkFileName(updateInfo.tagName)
      val request =
        DownloadManager.Request(Uri.parse(updateInfo.apkDownloadUrl))
          .setTitle("SGApps ${updateInfo.tagName}")
          .setDescription("Mengunduh pembaruan aplikasi di latar belakang…")
          .setMimeType(APK_MIME_TYPE)
          .setAllowedOverMetered(true)
          .setAllowedOverRoaming(false)
          .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
          .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)

      val newId = dm.enqueue(request)
      prefs.edit()
        .putString(KEY_LAST_TAG, updateInfo.tagName)
        .putLong(KEY_LAST_DOWNLOAD_ID, newId)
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
              UpdateDownloadState.Ready(downloadId = downloadId, fileUri = uri)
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
            UpdateDownloadState.Downloading(downloadId = downloadId, progressPercent = pct)
          }
          else -> UpdateDownloadState.Failed(fallbackUrl)
        }
      } ?: UpdateDownloadState.Failed(fallbackUrl)
    } catch (_: Exception) {
      UpdateDownloadState.Failed(fallbackUrl)
    }
  }

  private fun isUriReadable(context: Context, uri: Uri): Boolean {
    return try {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: Exception) {
      false
    }
  }

  /**
   * Membuka file APK hasil unduhan agar Android menampilkan dialog konfirmasi Install/Update manual.
   * Jika gagal, jatuh ke folder Unduhan sistem lalu browser HTTPS sebagai cadangan.
   */
  fun openDownloadedApkOrFallback(
    context: Context,
    fileUri: Uri,
    fallbackUrl: String,
  ): Boolean {
    val installIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(fileUri, APK_MIME_TYPE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    try {
      context.startActivity(installIntent)
      return true
    } catch (_: ActivityNotFoundException) {
      // Lanjut ke cadangan di bawah
    } catch (_: SecurityException) {
      // Lanjut ke cadangan di bawah
    }

    val downloadsIntent =
      Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    try {
      context.startActivity(downloadsIntent)
      return true
    } catch (_: ActivityNotFoundException) {
      // Lanjut ke cadangan browser
    } catch (_: SecurityException) {
      // Lanjut ke cadangan browser
    }

    return GitHubUpdateChecker.openUpdateDownload(context, fallbackUrl)
  }
}
