package com.example.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * Menerima hasil konfirmasi & status proses instalasi dari [PackageInstaller].
 */
class PackageInstallResultReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context?, intent: Intent?) {
    if (context == null || intent == null) return
    val appContext = context.applicationContext
    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)

    when (status) {
      PackageInstaller.STATUS_PENDING_USER_ACTION -> {
        val confirmIntent =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
          } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
          }
        if (confirmIntent != null) {
          confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          UpdateInstaller.onStatusUpdate(appContext, UpdateInstallState.Installing(0))
          try {
            appContext.startActivity(confirmIntent)
          } catch (_: Exception) {
            UpdateInstaller.onStatusUpdate(appContext, UpdateInstallState.Failed(null))
          }
        } else {
          UpdateInstaller.onStatusUpdate(appContext, UpdateInstallState.Failed(null))
        }
      }
      PackageInstaller.STATUS_SUCCESS -> {
        UpdateDownloader.deleteDownloadedApks(appContext)
        UpdateInstaller.onStatusUpdate(appContext, UpdateInstallState.Installing(100))
      }
      PackageInstaller.STATUS_FAILURE_ABORTED -> {
        UpdateInstaller.onStatusUpdate(appContext, UpdateInstallState.Cancelled)
      }
      else -> {
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        UpdateInstaller.onStatusUpdate(appContext, UpdateInstallState.Failed(message))
      }
    }
  }

  companion object {
    const val ACTION_INSTALL_STATUS = "com.example.updater.ACTION_INSTALL_STATUS"
  }
}
