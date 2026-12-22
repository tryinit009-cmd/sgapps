package com.example.webview

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.updater.UpdateDownloader
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class WebDownloadStatus {
  PREPARING,
  DOWNLOADING,
  COMPLETED,
  FAILED,
}

data class WebDownloadItem(
  val id: String,
  val fileName: String,
  val mimeType: String?,
  val status: WebDownloadStatus,
  val downloadId: Long? = null,
  val progressPercent: Int? = null,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = -1L,
  val fileUri: Uri? = null,
  val finishedAtMs: Long? = null,
)

/**
 * Melacak progres unduhan file dari halaman web (HTTPS via DownloadManager, blob:https://,
 * dan data: URI) untuk ditampilkan secara real-time di dalam aplikasi maupun notifikasi sistem.
 */
object WebDownloadTracker {
  private const val CHANNEL_ID = "sgapps_web_downloads"
  private const val MAX_VISIBLE_ITEMS = 3
  const val AUTO_DISMISS_MS = 8_000L

  private val _items = MutableStateFlow<List<WebDownloadItem>>(emptyList())
  val items: StateFlow<List<WebDownloadItem>> = _items.asStateFlow()

  fun computeProgressPercent(downloadedBytes: Long, totalBytes: Long): Int? {
    if (totalBytes <= 0L) return null
    val clampedDownloaded = downloadedBytes.coerceAtLeast(0L)
    return ((clampedDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
  }

  fun formatProgressSummary(
    downloadedBytes: Long,
    totalBytes: Long,
    progressPercent: Int?,
  ): String? {
    val downStr = UpdateDownloader.formatBytesShort(downloadedBytes)
    val totalStr = UpdateDownloader.formatBytesShort(totalBytes)
    val sizePart =
      when {
        downStr != null && totalStr != null -> "$downStr / $totalStr"
        totalStr != null -> totalStr
        downStr != null -> downStr
        else -> null
      }
    return when {
      progressPercent != null && sizePart != null -> "$progressPercent% • $sizePart"
      progressPercent != null -> "$progressPercent%"
      else -> sizePart
    }
  }

  fun registerHttpsDownload(
    downloadId: Long,
    fileName: String,
    mimeType: String?,
  ): String {
    val id = "dm_$downloadId"
    val item =
      WebDownloadItem(
        id = id,
        fileName = fileName,
        mimeType = mimeType,
        status = WebDownloadStatus.DOWNLOADING,
        downloadId = downloadId,
        progressPercent = 0,
      )
    upsertItem(item)
    return id
  }

  fun registerPreparingDownload(
    fileName: String,
    mimeType: String?,
  ): String {
    val id = "local_${UUID.randomUUID()}"
    val item =
      WebDownloadItem(
        id = id,
        fileName = fileName,
        mimeType = mimeType,
        status = WebDownloadStatus.PREPARING,
      )
    upsertItem(item)
    return id
  }

  fun completeLocalDownload(
    context: Context,
    trackingId: String?,
    fileName: String,
    mimeType: String?,
    fileUri: Uri?,
    totalBytes: Long,
    nowMs: Long = System.currentTimeMillis(),
  ) {
    val resolvedId =
      trackingId
        ?: _items.value
          .firstOrNull { it.status == WebDownloadStatus.PREPARING && it.fileName == fileName }
          ?.id
        ?: _items.value.firstOrNull { it.status == WebDownloadStatus.PREPARING }?.id
        ?: "local_${UUID.randomUUID()}"

    val completedItem =
      WebDownloadItem(
        id = resolvedId,
        fileName = fileName,
        mimeType = mimeType,
        status = WebDownloadStatus.COMPLETED,
        progressPercent = 100,
        downloadedBytes = totalBytes.coerceAtLeast(0L),
        totalBytes = totalBytes,
        fileUri = fileUri,
        finishedAtMs = nowMs,
      )
    upsertItem(completedItem)
    showCompletionNotification(context, completedItem)
  }

  fun failLocalDownload(
    trackingId: String?,
    fileName: String? = null,
    nowMs: Long = System.currentTimeMillis(),
  ) {
    _items.update { current ->
      val targetId =
        trackingId
          ?: current.firstOrNull { it.status == WebDownloadStatus.PREPARING }?.id
      if (targetId != null) {
        current.map { item ->
          if (item.id == targetId) {
            item.copy(status = WebDownloadStatus.FAILED, finishedAtMs = nowMs)
          } else {
            item
          }
        }
      } else {
        val fallback =
          WebDownloadItem(
            id = "fail_${UUID.randomUUID()}",
            fileName = fileName ?: "file",
            mimeType = null,
            status = WebDownloadStatus.FAILED,
            finishedAtMs = nowMs,
          )
        (current + fallback).takeLast(MAX_VISIBLE_ITEMS)
      }
    }
  }

  fun pollActiveDownloads(
    context: Context,
    nowMs: Long = System.currentTimeMillis(),
  ) {
    val active = _items.value.filter { it.downloadId != null && it.status == WebDownloadStatus.DOWNLOADING }
    if (active.isEmpty()) return
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return

    val updatedMap = mutableMapOf<String, WebDownloadItem>()
    for (item in active) {
      val dmId = item.downloadId ?: continue
      val query = DownloadManager.Query().setFilterById(dmId)
      try {
        dm.query(query)?.use { cursor ->
          if (!cursor.moveToFirst()) {
            updatedMap[item.id] = item.copy(status = WebDownloadStatus.FAILED, finishedAtMs = nowMs)
            return@use
          }
          val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
          val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
          val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
          val mimeIdx = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)

          val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
          val downloaded = if (bytesIdx >= 0) cursor.getLong(bytesIdx).coerceAtLeast(0L) else 0L
          val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
          val mime =
            if (mimeIdx >= 0) cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() } else item.mimeType

          updatedMap[item.id] =
            when (status) {
              DownloadManager.STATUS_SUCCESSFUL -> {
                val uri = dm.getUriForDownloadedFile(dmId)
                item.copy(
                  status = WebDownloadStatus.COMPLETED,
                  progressPercent = 100,
                  downloadedBytes = if (total > 0L) total else downloaded,
                  totalBytes = if (total > 0L) total else downloaded,
                  mimeType = mime ?: item.mimeType,
                  fileUri = uri,
                  finishedAtMs = nowMs,
                )
              }
              DownloadManager.STATUS_PENDING,
              DownloadManager.STATUS_PAUSED,
              DownloadManager.STATUS_RUNNING -> {
                val pct = computeProgressPercent(downloaded, total)?.coerceAtMost(99)
                item.copy(
                  status = WebDownloadStatus.DOWNLOADING,
                  progressPercent = pct,
                  downloadedBytes = downloaded,
                  totalBytes = total,
                  mimeType = mime ?: item.mimeType,
                )
              }
              else -> {
                item.copy(status = WebDownloadStatus.FAILED, finishedAtMs = nowMs)
              }
            }
        }
      } catch (_: Exception) {
        updatedMap[item.id] = item.copy(status = WebDownloadStatus.FAILED, finishedAtMs = nowMs)
      }
    }

    if (updatedMap.isNotEmpty()) {
      _items.update { current ->
        current.map { updatedMap[it.id] ?: it }
      }
    }
  }

  fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
    _items.update { current ->
      current.filter { item ->
        val finishedAt = item.finishedAtMs
        finishedAt == null || (nowMs - finishedAt) < AUTO_DISMISS_MS
      }
    }
  }

  fun dismiss(id: String) {
    _items.update { current -> current.filterNot { it.id == id } }
  }

  fun openDownloadedItem(context: Context, item: WebDownloadItem): Boolean {
    val uri = item.fileUri
    if (uri != null && uri.scheme == "content") {
      val openIntent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, item.mimeType ?: "*/*")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      try {
        context.startActivity(openIntent)
        return true
      } catch (_: ActivityNotFoundException) {
        // Lanjut ke folder Unduhan sistem
      } catch (_: SecurityException) {
        // Lanjut ke folder Unduhan sistem
      }
    }

    val downloadsIntent =
      Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return try {
      context.startActivity(downloadsIntent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: SecurityException) {
      false
    }
  }

  private fun upsertItem(item: WebDownloadItem) {
    _items.update { current ->
      val index = current.indexOfFirst { it.id == item.id }
      val next =
        if (index >= 0) {
          current.toMutableList().apply { this[index] = item }
        } else {
          current + item
        }
      if (next.size > MAX_VISIBLE_ITEMS) {
        val activeFirst =
          next.filter {
            it.status == WebDownloadStatus.DOWNLOADING || it.status == WebDownloadStatus.PREPARING
          }
        val finished =
          next.filter {
            it.status == WebDownloadStatus.COMPLETED || it.status == WebDownloadStatus.FAILED
          }
        (activeFirst + finished.takeLast((MAX_VISIBLE_ITEMS - activeFirst.size).coerceAtLeast(0)))
          .takeLast(MAX_VISIBLE_ITEMS)
      } else {
        next
      }
    }
  }

  private fun showCompletionNotification(context: Context, item: WebDownloadItem) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) return
    }

    ensureNotificationChannel(context)
    val intent =
      if (item.fileUri != null && item.fileUri.scheme == "content") {
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(item.fileUri, item.mimeType ?: "*/*")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      } else {
        Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
    val notificationId = item.id.hashCode()
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        notificationId,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_update)
        .setContentTitle(context.getString(R.string.web_download_notif_done_title))
        .setContentText(context.getString(R.string.web_download_notif_done_body, item.fileName))
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .build()

    try {
      NotificationManagerCompat.from(context).notify(notificationId, notification)
    } catch (_: SecurityException) {
    }
  }

  private fun ensureNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ?: return
      if (manager.getNotificationChannel(CHANNEL_ID) != null) return
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          context.getString(R.string.web_download_notif_channel_name),
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = context.getString(R.string.web_download_notif_channel_desc)
        }
      manager.createNotificationChannel(channel)
    }
  }
}
