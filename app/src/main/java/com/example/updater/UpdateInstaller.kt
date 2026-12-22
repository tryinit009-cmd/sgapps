package com.example.updater

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class UpdateInstallState {
  data object Idle : UpdateInstallState()

  data object NeedsPermission : UpdateInstallState()

  data class Preparing(val progressPercent: Int) : UpdateInstallState()

  data object WaitingConfirmation : UpdateInstallState()

  data class Installing(val progressPercent: Int) : UpdateInstallState()

  data object Cancelled : UpdateInstallState()

  data class Failed(val reason: String? = null) : UpdateInstallState()
}

/**
 * Mengelola instalasi APK langsung memakai [PackageInstaller.Session] disertai laporan progres
 * real-time di UI dan notifikasi sistem, serta pembersihan APK setelah selesai.
 */
object UpdateInstaller {
  private val _state = MutableStateFlow<UpdateInstallState>(UpdateInstallState.Idle)
  val state: StateFlow<UpdateInstallState> = _state.asStateFlow()

  @Volatile private var activeSessionId: Int = -1
  @Volatile private var activeVersionName: String = ""
  @Volatile private var isCommitted: Boolean = false
  private var activeCallback: PackageInstaller.SessionCallback? = null

  fun resetState() {
    _state.value = UpdateInstallState.Idle
  }

  internal fun onStatusUpdate(
    context: Context,
    newState: UpdateInstallState,
  ) {
    _state.value = newState
    when (newState) {
      is UpdateInstallState.Installing -> {
        if (activeVersionName.isNotBlank()) {
          UpdateInstallNotifier.showInstallProgressNotification(
            context = context,
            versionName = activeVersionName,
            progressPercent = newState.progressPercent,
          )
        }
      }
      is UpdateInstallState.Cancelled,
      is UpdateInstallState.Failed,
      UpdateInstallState.Idle -> {
        UpdateInstallNotifier.cancelInstallProgressNotification(context)
      }
      else -> Unit
    }
  }

  fun installApk(
    context: Context,
    fileUri: Uri,
    versionName: String,
  ) {
    val appContext = context.applicationContext
    if (!UpdateDownloader.hasInstallPermission(appContext)) {
      _state.value = UpdateInstallState.NeedsPermission
      return
    }

    val packageInstaller = appContext.packageManager.packageInstaller
    unregisterCallback(packageInstaller)

    activeVersionName = versionName
    isCommitted = false
    _state.value = UpdateInstallState.Preparing(0)

    var session: PackageInstaller.Session? = null
    var sessionId = -1

    try {
      val fileSize =
        appContext.contentResolver.openAssetFileDescriptor(fileUri, "r")?.use { it.length } ?: -1L

      val params =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
          setAppPackageName(appContext.packageName)
          if (fileSize > 0L) {
            setSize(fileSize)
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setInstallReason(PackageManager.INSTALL_REASON_USER)
          }
        }

      sessionId = packageInstaller.createSession(params)
      activeSessionId = sessionId

      val callback =
        object : PackageInstaller.SessionCallback() {
          override fun onCreated(id: Int) = Unit

          override fun onBadgingChanged(id: Int) = Unit

          override fun onActiveChanged(id: Int, active: Boolean) = Unit

          override fun onProgressChanged(id: Int, progress: Float) {
            if (id != activeSessionId) return
            val pct = (progress * 100f).toInt().coerceIn(0, 100)
            if (isCommitted) {
              onStatusUpdate(appContext, UpdateInstallState.Installing(pct))
            }
          }

          override fun onFinished(id: Int, success: Boolean) {
            if (id != activeSessionId) return
            unregisterCallback(packageInstaller)
            if (success) {
              UpdateDownloader.deleteDownloadedApks(appContext)
              UpdateInstallNotifier.cancelInstallProgressNotification(appContext)
            } else if (
              _state.value !is UpdateInstallState.Cancelled &&
                _state.value !is UpdateInstallState.Failed
            ) {
              onStatusUpdate(appContext, UpdateInstallState.Failed(null))
            }
          }
        }

      activeCallback = callback
      packageInstaller.registerSessionCallback(callback, Handler(Looper.getMainLooper()))

      session = packageInstaller.openSession(sessionId)

      appContext.contentResolver.openInputStream(fileUri)?.use { input ->
        session.openWrite("SGApps.apk", 0L, if (fileSize > 0L) fileSize else -1L).use { output ->
          val buffer = ByteArray(64 * 1024)
          var totalWritten = 0L
          var lastReportedPct = -1
          while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            totalWritten += read
            if (fileSize > 0L) {
              val fraction = (totalWritten.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)
              val pct = (fraction * 100f).toInt().coerceIn(0, 99)
              if (pct != lastReportedPct) {
                lastReportedPct = pct
                session.setStagingProgress(fraction * 0.8f)
                _state.value = UpdateInstallState.Preparing(pct)
              }
            }
          }
          session.fsync(output)
        }
      } ?: throw IllegalStateException("File APK tidak dapat dibaca")

      val statusIntent =
        Intent(appContext, PackageInstallResultReceiver::class.java).apply {
          action = PackageInstallResultReceiver.ACTION_INSTALL_STATUS
        }
      val flags =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
          PendingIntent.FLAG_UPDATE_CURRENT
        }
      val pendingIntent = PendingIntent.getBroadcast(appContext, sessionId, statusIntent, flags)

      isCommitted = true
      _state.value = UpdateInstallState.WaitingConfirmation
      session.commit(pendingIntent.intentSender)
      session.close()
    } catch (e: Exception) {
      runCatching { session?.abandon() }
      if (sessionId > 0) {
        runCatching { packageInstaller.abandonSession(sessionId) }
      }
      unregisterCallback(packageInstaller)
      onStatusUpdate(appContext, UpdateInstallState.Failed(e.localizedMessage))
    }
  }

  private fun unregisterCallback(packageInstaller: PackageInstaller) {
    val cb = activeCallback
    activeCallback = null
    if (cb != null) {
      Handler(Looper.getMainLooper()).post {
        runCatching { packageInstaller.unregisterSessionCallback(cb) }
      }
    }
  }
}
