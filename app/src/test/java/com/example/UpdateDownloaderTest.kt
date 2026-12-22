package com.example

import com.example.updater.UpdateDownloader
import com.example.updater.UpdateInstallNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDownloaderTest {

  @Test
  fun sanitizesReleaseTagIntoSafeApkFileName() {
    assertEquals("SGApps-v1.0.12.apk", UpdateDownloader.sanitizeApkFileName("v1.0.12"))
    assertEquals("SGApps-v1.0_beta.apk", UpdateDownloader.sanitizeApkFileName("v1.0/beta"))
    assertEquals("SGApps-latest.apk", UpdateDownloader.sanitizeApkFileName("   "))
  }

  @Test
  fun checksDirectInstallerAvailabilityCorrectlyByApiAndPermission() {
    // Android 7.1 (API 25) dan di bawahnya dapat memanggil installer tanpa REQUEST_INSTALL_PACKAGES
    assertTrue(UpdateDownloader.canLaunchDirectInstaller(sdkInt = 24, canRequestPackageInstalls = false))
    assertTrue(UpdateDownloader.canLaunchDirectInstaller(sdkInt = 25, canRequestPackageInstalls = false))
    // Android 8.0+ (API 26+) wajib memiliki izin instalasi langsung agar tidak gagal diam-diam
    assertFalse(UpdateDownloader.canLaunchDirectInstaller(sdkInt = 26, canRequestPackageInstalls = false))
    assertFalse(UpdateDownloader.canLaunchDirectInstaller(sdkInt = 35, canRequestPackageInstalls = false))
    assertTrue(UpdateDownloader.canLaunchDirectInstaller(sdkInt = 35, canRequestPackageInstalls = true))
  }

  @Test
  fun detectsUpgradeVersionOnlyWhenPreviousValidVersionIsOlder() {
    assertFalse(UpdateInstallNotifier.shouldShowUpdateSuccess(savedVersionCode = -1, currentVersionCode = 5))
    assertFalse(UpdateInstallNotifier.shouldShowUpdateSuccess(savedVersionCode = 0, currentVersionCode = 5))
    assertFalse(UpdateInstallNotifier.shouldShowUpdateSuccess(savedVersionCode = 5, currentVersionCode = 5))
    assertFalse(UpdateInstallNotifier.shouldShowUpdateSuccess(savedVersionCode = 6, currentVersionCode = 5))
    assertTrue(UpdateInstallNotifier.shouldShowUpdateSuccess(savedVersionCode = 4, currentVersionCode = 5))
    assertTrue(UpdateInstallNotifier.shouldShowUpdateSuccess(savedVersionCode = 1, currentVersionCode = 12))
  }

  @Test
  fun formatsDownloadSizesCleanly() {
    assertEquals(null, UpdateDownloader.formatBytesShort(-1L))
    assertEquals(null, UpdateDownloader.formatBytesShort(0L))
    assertEquals("512 KB", UpdateDownloader.formatBytesShort(512L * 1024L))
    assertEquals("11.5 MB", UpdateDownloader.formatBytesShort((11.5 * 1024.0 * 1024.0).toLong()))
  }
}
