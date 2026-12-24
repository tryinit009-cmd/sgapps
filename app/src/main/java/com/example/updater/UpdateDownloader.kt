package com.example.updater

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
 * Mengunduh APK pembaruan langsung melalui HTTPS ke cache privat aplikasi tanpa memunculkan
 * notifikasi sistem DownloadManager, serta otomatis membersihkannya setelah instalasi selesai.
 */
object UpdateDownloader {
  private const val PREFS_NAME = "sgapps_updater"
  private const val KEY_LAST_TAG = "last_tag"
  private const val KEY_LAST_DOWNLOAD_ID = "last_download_id"
  private const val KEY_LAST_FILE_NAME = "last_file_name"
  private const val UPDATES_CACHE_DIR = "updates"
  private const val MAX_REDIRECTS = 5
  private const val CONNECT_TIMEOUT_MS = 15_000
  private const val READ_TIMEOUT_MS = 30_000
  private const val MIN_VALID_APK_BYTES = 100 * 1024L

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
   * (termasuk sisa file sementara `.part` dan unduhan DownloadManager versi lama bila ada).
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
    deleteApkFilesInDir(File(context.cacheDir, UPDATES_CACHE_DIR))
    clearSavedDownloadState(context)
  }

  private fun deleteApkFilesInDir(dir: File?) {
    if (dir == null || !dir.exists() || !dir.isDirectory) return
    dir.listFiles()?.forEach { file ->
      if (
        file.isFile &&
          (file.name.endsWith(".apk", ignoreCase = true) ||
            file.name.endsWith(".apk.part", ignoreCase = true))
      ) {
        runCatching { file.delete() }
      }
    }
  }

  /**
   * Mengecek apakah APK untuk [updateInfo.tagName] sudah tersedia utuh di cache lokal
   * agar tidak mengunduh ulang.
   */
  fun findReadyDownload(
    context: Context,
    updateInfo: AppUpdateInfo,
  ): UpdateDownloadState.Ready? {
    val fileName = sanitizeApkFileName(updateInfo.tagName)
    val targetFile = File(File(context.cacheDir, UPDATES_CACHE_DIR), fileName)
    if (targetFile.isFile && targetFile.length() >= MIN_VALID_APK_BYTES) {
      return UpdateDownloadState.Ready(
        downloadId = targetFile.lastModified(),
        fileUri = Uri.fromFile(targetFile),
        fileName = fileName,
        totalBytes = targetFile.length(),
      )
    }
    return null
  }

  /**
   * Mengunduh APK secara senyap lewat koneksi HTTPS langsung dengan progres real-time
   * untuk ditampilkan pada pop up pembaruan tanpa memunculkan notifikasi sistem.
   */
  suspend fun downloadApkDirect(
    context: Context,
    updateInfo: AppUpdateInfo,
    onProgress: suspend (UpdateDownloadState.Downloading) -> Unit,
  ): UpdateDownloadState {
    if (!updateInfo.apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
      return UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)
    }

    findReadyDownload(context, updateInfo)?.let { return it }

    val updatesDir = File(context.cacheDir, UPDATES_CACHE_DIR).apply { mkdirs() }
    deleteApkFilesInDir(updatesDir)
    val fileName = sanitizeApkFileName(updateInfo.tagName)
    val finalFile = File(updatesDir, fileName)
    val partFile = File(updatesDir, "$fileName.part")
    val sessionId = System.currentTimeMillis()

    onProgress(
      UpdateDownloadState.Downloading(
        downloadId = sessionId,
        progressPercent = 0,
        downloadedBytes = 0L,
        totalBytes = -1L,
      )
    )

    var connection: HttpURLConnection? = null
    return try {
      connection = openHttpsConnectionWithRedirects(updateInfo.apkDownloadUrl)
      val responseCode = connection.responseCode
      if (responseCode !in 200..299) {
        return UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)
      }

      val totalBytes =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
          connection.contentLengthLong
        } else {
          connection.contentLength.toLong()
        }

      connection.inputStream.use { input ->
        FileOutputStream(partFile).use { output ->
          val buffer = ByteArray(64 * 1024)
          var downloaded = 0L
          var lastReportedPct = -2
          var lastReportTimeMs = 0L

          while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            downloaded += read

            val pct =
              if (totalBytes > 0L) {
                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
              } else {
                null
              }
            val nowMs = System.currentTimeMillis()
            if (pct != lastReportedPct || nowMs - lastReportTimeMs >= 150L) {
              lastReportedPct = pct ?: -1
              lastReportTimeMs = nowMs
              onProgress(
                UpdateDownloadState.Downloading(
                  downloadId = sessionId,
                  progressPercent = pct,
                  downloadedBytes = downloaded,
                  totalBytes = totalBytes,
                )
              )
            }
          }
          output.fd.sync()
        }
      }

      if (!partFile.exists() || partFile.length() < MIN_VALID_APK_BYTES) {
        runCatching { partFile.delete() }
        return UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)
      }

      if (finalFile.exists()) {
        runCatching { finalFile.delete() }
      }
      if (!partFile.renameTo(finalFile)) {
        partFile.copyTo(finalFile, overwrite = true)
        runCatching { partFile.delete() }
      }

      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      prefs.edit()
        .putString(KEY_LAST_TAG, updateInfo.tagName)
        .putString(KEY_LAST_FILE_NAME, fileName)
        .remove(KEY_LAST_DOWNLOAD_ID)
        .apply()

      UpdateDownloadState.Ready(
        downloadId = sessionId,
        fileUri = Uri.fromFile(finalFile),
        fileName = fileName,
        totalBytes = finalFile.length(),
      )
    } catch (e: CancellationException) {
      runCatching { partFile.delete() }
      throw e
    } catch (_: Exception) {
      runCatching { partFile.delete() }
      UpdateDownloadState.Failed(updateInfo.apkDownloadUrl)
    } finally {
      connection?.disconnect()
    }
  }

  private fun openHttpsConnectionWithRedirects(initialUrl: String): HttpURLConnection {
    var currentUrl = initialUrl
    repeat(MAX_REDIRECTS + 1) {
      if (!currentUrl.startsWith("https://", ignoreCase = true)) {
        throw SecurityException("Non-HTTPS redirect blocked")
      }
      val conn =
        (URL(currentUrl).openConnection() as HttpURLConnection).apply {
          instanceFollowRedirects = false
          connectTimeout = CONNECT_TIMEOUT_MS
          readTimeout = READ_TIMEOUT_MS
          requestMethod = "GET"
          setRequestProperty("Accept", "application/vnd.android.package-archive,*/*")
        }
      val code = conn.responseCode
      if (
        code == HttpURLConnection.HTTP_MOVED_TEMP ||
          code == HttpURLConnection.HTTP_MOVED_PERM ||
          code == HttpURLConnection.HTTP_SEE_OTHER ||
          code == 307 ||
          code == 308
      ) {
        val location = conn.getHeaderField("Location")?.trim()
        conn.disconnect()
        if (location.isNullOrBlank()) {
          throw IllegalStateException("Redirect location missing")
        }
        currentUrl = URL(URL(currentUrl), location).toString()
      } else {
        return conn
      }
    }
    throw IllegalStateException("Too many redirects")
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
}
