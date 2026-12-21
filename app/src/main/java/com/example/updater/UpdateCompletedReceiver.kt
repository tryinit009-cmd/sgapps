package com.example.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Menerima sinyal sistem Android (MY_PACKAGE_REPLACED) tepat setelah versi baru SGApps
 * selesai dipasang, lalu mengirimkan notifikasi keberhasilan update meskipun aplikasi belum dibuka.
 */
class UpdateCompletedReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context?, intent: Intent?) {
    if (context == null || intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
    UpdateInstallNotifier.onPackageReplaced(context.applicationContext)
  }
}
